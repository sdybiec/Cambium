# Running a partitioned migration: a runbook

> **For whoever runs the driver on a real model.** The steps below, in order, take a partitioned model from one
> version to the next with `PartitionedMigrationDriver`, from the command line, Maven or Java. Every option and
> report field is described in the reference, [Migrating partitioned models](EModel-Partitioned-Migration.md); this
> page says when to use which. Upgrading as the application loads the model instead is in the
> [upgrade-on-load walkthrough](EModel-On-Load-Example-Walkthrough.md); choosing between them, in
> [Choosing a strategy](EModel-Large-Model-Strategy.md).

The commands use the CLI. Each flag has a Maven property (`-Demf.…`, see
[From the command line, or Maven](EModel-Partitioned-Migration.md#from-the-command-line-or-maven)) and a field of
`PartitionedMigrationDriver.Options`.

## Before the day

1. **The model is ready, in every version:** partitioned on a marked fragmenting containment, containment proxies on,
   stable IDs ([What the model needs](EModel-Partitioned-Migration.md#what-the-model-needs)).
2. **Every step declares its locality**, and none is L3. A step without `@MigrationLocality` is refused; the
   driver names it. `--undeclared-steps L1` runs such steps when you cannot annotate them, with a warning in the
   report.
3. **The steps are tested out-of-core.** On a generated or copied model: the out-of-core result equals the
   full-DOM one, object by object, and the verifier, with a join for each value an L1 step copies across
   partitions, finds nothing ([Verification](EModel-Partitioned-Migration.md#verification)). The partitioned
   example's test does exactly this.

## 1. Rehearse on a copy

Copy the model, the whole base directory, and run the migration on the copy without publishing:

```
java …PartitionedUpgradeCli --configurer com.acme.AcmeBatchUpgradeConfigurer \
    --model /scratch/library-copy --dry-run --measure-heap
```

A dry run migrates, stages and verifies every partition, then deletes the staged work. Its report gives what the
real run will need:

| Report | Tells you |
|---|---|
| `passes` | How the chain runs: each L1 step starts a pass, each L2 step is one. |
| `peakHeapBytes` (with `--measure-heap`) | The heap the run needed. |
| `largestPartition`, `largestPartitionBytes` | The partition that sets the heap. A partition far larger than the rest is a hub: see [Sizing](EModel-Partitioned-Migration.md#sizing-and-troubleshooting). |
| `neighbourReads`, `neighbourLoads`, `maxNeighboursResident` | What the L1 steps cost: each load is a partition read from disk. |
| `movesPlanned`, `objectsMoved` | What an L2 step moves. |
| `verification` | The check's result: zero problems, and the joins checked. |
| `millis` | How long it took: the real run takes about as long. |
| `warnings` | Steps run at a locality they did not declare, and anything else to look at. |

## 2. Size the run

- **Heap.** Give the run the rehearsal's peak heap, with headroom (half as much again). Memory follows the largest
  partition, not the model: a source partition and its copy, plus up to `--neighbour-budget` partitions an L1 step
  reads (4 by default), plus, in an L2 pass, the partitions a batch of moves holds. The verifier reads each partition
  alone, twice, and needs about the same.
- **Disk.** The work directory holds a staged copy of the model, as large again as the model, and the verifier
  spills a little beside it. Put the work directory (`--work`, by default `<model>.work`) **on the same file system as
  the model**: publishing by directory swap renames, and a rename across file systems is not atomic.
- **Time.** The rehearsal's `millis`. Many `neighbourLoads` mean an L1 step spends its time loading partitions:
  raise `--neighbour-budget` if memory allows, or try `--lru-reader`, which in the measurements so far is faster than
  the Tessera-backed reader.
- **A size limit.** `--max-bytes 50m --on-oversize refuse` stops the run before it loads a partition larger than
  that, instead of running out of memory part way.

## 3. Back up, and stop writers

- **Back up the base directory as a whole:** `partitions/` and Tessera's sidecars beside it
  (`xref-index-*.sxmi`, `partition-catalog-*.sxmi`, `location-index-*.sxmi`, `sidecar-format.properties`). A
  migration with an L2 step rewrites the sidecars too.
- **Stop every writer.** The driver does not lock the model. Readers of the old version may go on until the
  publish, since nothing is touched before it; a write made during the run is lost when the migrated model is
  published. With `manifestCommit` publishing on an object store, a concurrent writer makes the publish fail rather
  than lose the write.
- **One run per model.** Two runs on the same model would share its staging and its publish.

## 4. Run it

```
java -Xmx2g …PartitionedUpgradeCli --configurer com.acme.AcmeBatchUpgradeConfigurer \
    --model /data/library --work /data/library.work
```

From Java, the same, with progress and a way to stop:

```java
PartitionedMigrationDriver.Options options = new PartitionedMigrationDriver.Options();
options.verifier = driver.newVerifier().join(new PartitionVerifier.Join("Loan", "item", "bookTitle", "title"));
options.progress = (pass, partition, migrated) -> log.info("pass {}: {} partitions staged", pass + 1, migrated);
options.monitor = monitor;                     // monitor.setCanceled(true) stops it between partitions
Report report = driver.migrate(base, work, PartitionedMigrationDriver.directorySwap(base), options);
```

The driver logs each pass as it starts. The model under `--model` is not touched until the publish, the last thing
the run does.

## 5. Read the report

The CLI prints the report and exits 0 when it published. Keep the report with the release: it says what ran
(`passes`, source and target versions), how much (`partitionsMigrated`, `objectsCopied`, `objectsMoved`), what
it checked (`verification`), and that it published (`published`).

## 6. When it fails

The CLI exits 1, and the model is as it was. Every error names the partition, the object where it can, and, for a
failure within a step, the step: its versions and class.

| What happened | What to do |
|---|---|
| A step failed on a partition | Fix the step, or the data, then run again with `--resume`: the partitions already staged are kept. |
| The verifier found problems | Nothing was published. The staged model is in the work directory: look at the partitions the problems name. Fix the step, then `--resume`, or discard the work and run again. |
| Out of memory | Find the largest partition (the report, or the verifier's `Result.largestPartition`). Raise the heap, lower `--neighbour-budget`, or partition more finely. Then `--resume`. |
| Cancelled through the monitor | Run again with `--resume` when you are ready. |
| The process died mid-run | Run again with `--resume`. A pass with an L2 step that died while moving runs again from its input: partitions saved with some moves and not others cannot be resumed. |
| The process died while publishing | The next run repairs it first: before the swap's renames it puts the old model back, after them it finishes the swap. `PartitionedMigrationDriver.recover(base)` does the same without a run. |
| You want to start over | `PartitionedMigrationDriver.abort(work)` deletes the staged work; the model is untouched. |
| "at 2 versions" | The model is mixed, usually by an unfinished upgrade on load: drain it first ([Limits](EModel-Partitioned-Migration.md#every-partition-at-one-version-for-the-driver)). |

## 7. Afterwards

- The work directory is deleted after a successful publish; keep the report.
- Start the application on the new version.
- To check the published model again at any time, run the verifier on it
  (`driver.newVerifier().check(base, spill)`): it works on any model in Tessera's layout.

## In a pipeline

The Maven goal runs the same migration in a build:

```
mvn com.humanfactor.emf:emodel-maven-plugin:partitioned-upgrade \
    -Demf.configurer=com.acme.AcmeBatchUpgradeConfigurer -Demf.model=/data/library -Demf.dryRun=true
```

A pipeline can rehearse every release on a copy of production with `-Demf.dryRun=true`, and fail the release if
the migration fails or the verifier finds a problem. Cambium's own
[Large models workflow](https://github.com/sdybiec/Cambium/actions/workflows/large-models.yml) runs
generated models of 4,000 and 10,000 branches every week, measuring the smallest heap each engine needs.
