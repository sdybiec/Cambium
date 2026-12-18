# Partitioning a large model

> **From a model that is one large XMI file to one Cambium can migrate a partition at a time.** Out-of-core
> migration, with the driver or on load, works on a model split by
> [Tessera](https://sdybiec.github.io/Tessera/) into partitions. This page is about the choices that
> make a partitioning work well, and how to check them. The mechanics are in
> [Partition a model that is one file](EModel-Partitioned-Migration.md#partition-a-model-that-is-one-file); a run
> through them, in the [partitioned example walkthrough](EModel-Partitioned-Example-Walkthrough.md#4-partition-it).

## 1. Choose where partitions start

A partition starts at each child of a **fragmenting** containment reference: with `Library.branches` fragmenting,
each branch library, and everything it contains, is a partition, and the library holding them another. Choose the
reference, or references, so that:

- **There are many pieces, of similar size.** Memory follows the largest partition: a model of ten thousand branches
  of a hundred objects each migrates in a small heap; one with a single branch of a million objects does not.
- **Each piece is a unit of work.** What a migration step, or the application, reads together should be in one
  partition. A step that reads across a boundary is L1, and each read into a partition not already resident is a
  load ([How each locality runs](EModel-Partitioned-Migration.md#how-each-locality-runs)). The application, on
  Tessera, loads whole partitions too.
- **It is stable across versions.** Every version of the metamodel must mark the same reference, or its renamed
  successor. Moving the boundary later is an L2 step, or a repartition.
- **It is a containment.** Only a containment reference can fragment. A cross-reference crosses partitions as a
  link, and costs nothing to split.

You can mark more than one: `Library.branches` and `Library.writers`, say, if writers are both numerous and read on
their own.

## 2. Watch for hubs

A **hub** is an object many partitions link to through a reference with an `eOpposite`: a shared catalogue entry,
a system-wide author, the root itself. Each link has an opposite, which the hub holds, so the hub's partition grows
with the model, and every partition that links to it is a neighbour of it. In Cambium's measurements the root
partition was such a hub: its heap grew from 12 MB at 1,000 branches to 28 MB at 4,000.

To find one, check a partitioned copy (section 5): the verifier reports the `largestPartition`, by objects, and the
`busiestPartition`, by links to other partitions. To remove it:

- **Drop the `eOpposite`**, if nothing needs to navigate back: a one-way link costs the target nothing.
- **Move what the hub holds into partitions of its own**, by fragmenting on the containment that holds the shared
  objects, so the back-links spread over many partitions.
- **Partition more finely** under the hub, if it is large because of what it contains rather than what links to it.

## 3. Prepare the metamodel, in every version

What each version needs ([What the model needs](EModel-Partitioned-Migration.md#what-the-model-needs)):

- **The fragmenting annotation** on each chosen reference, in every version's `.ecore`:

  ```xml
  <eStructuralFeatures xsi:type="ecore:EReference" name="branches" upperBound="-1"
      eType="#//Library" containment="true">
    <eAnnotations source="http://humanfactor.com/emf/partitioning">
      <details key="fragments" value="true"/>
    </eAnnotations>
  </eStructuralFeatures>
  ```

- **`containmentProxies="true"`** in every version's `.genmodel`, for generated code, then regenerate: a generated
  containment list must hold a child stored in another file. Without it, Tessera cannot partition on that reference.
- **Stable IDs:** every object gets one when it is partitioned, and every migration step must keep them
  (`VersionCopier.copyXMIIDs` does). Links between partitions name objects by ID.

Older versions only need the annotation and the genmodel flag if a model at that version will be partitioned before
it is migrated. Mark every version anyway: it costs nothing, and the driver checks that steps keep the boundaries.

## 4. Partition it

`ModelPartitioner` reads the one-file model and writes Tessera's layout, `<base>/partitions/<id>.xmi` and its
sidecars:

```java
ModelPartitioner.Result result = ModelPartitioner.partition(
        Paths.get("/data/library.xmi"), Paths.get("/data/library"), driver.newResourceSet());   // the marked references
// or name them:  …, driver.newResourceSet(), libraryPackage.getLibrary_Branches(), libraryPackage.getLibrary_Writers());
System.out.println(result);   // the root partition's ID, how many partitions, how many IDs it gave
```

From the command line, `--partition` partitions first, and `--partition-only` stops there:

```
java …PartitionedUpgradeCli --configurer com.acme.AcmeBatchUpgradeConfigurer \
    --model /data/library --partition /data/library.xmi [--fragment-on Library.branches] --partition-only
```

- **It holds the whole model while it works,** so it needs the heap a full-DOM load does, once. Run it where the
  model fits; everything after it runs in a partition's worth.
- **It loads with IDREF resolution deferred**, which keeps loading a large file linear; without it, EMF resolves
  each forward reference by scanning the resource, and an 89,000-object file took 94 s instead of 2 s.
- **It gives every object without an ID a UUID;** objects with an ID keep it.
- `base` must not hold partitions yet.

Keep the one-file model until the partitioned one is checked.

## 5. Check the partitioning

Run the verifier on the result, before migrating anything:

```java
PartitionVerifier.Result check = driver.newVerifier().check(base, Paths.get("/tmp/spill"));
System.out.println(check);
```

| Field | Look for |
|---|---|
| `problemCount` | 0: every link has a target, every opposite points back. |
| `partitions`, `objects` | As many partitions as you meant; the same objects as the one-file model. |
| `largestPartition`, `largestPartitionObjects` | Small enough for the heap you will give the migration. One far larger than the rest is a hub, or a piece to split. |
| `busiestPartition`, `busiestPartitionLinks` | The hub, if there is one: section 2. |
| `crossPartitionLinks` against `localLinks` | How much crosses a boundary. Many crossings make L1 steps, and the application, load more partitions. |

Then a dry run of the migration on it ([runbook](EModel-Partitioned-Migration-Runbook.md#1-rehearse-on-a-copy))
gives the heap and time the real run needs.

## 6. Change your mind

If the check shows a hub, pieces of very different sizes, or too many crossings, partition the one-file model again
with another reference: delete the base directory and run `ModelPartitioner` again. Once the model is only
partitioned, changing its boundaries is a migration step that moves objects between partitions (L2), or a
repartition with Tessera.

## After partitioning

The application loads the model through Tessera's `DefaultPartitionManager` from now on, and back up the base
directory as a whole, partitions and sidecars together. Then choose how to migrate it:
[Choosing a strategy](EModel-Large-Model-Strategy.md).
