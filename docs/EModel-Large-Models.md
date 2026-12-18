# Large models — memory model, limits, cancellation

How the migration engine behaves as instances grow, what guard rails it gives you, and where the ceiling
is. This is the honest picture: the engine is **full-DOM and in-memory by design**, so it is safe and
predictable at scale but not out-of-core. To migrate a model an order of magnitude larger than a heap-full
DOM, partition it with Tessera and migrate it one partition at a time:
[Migrating partitioned models](EModel-Partitioned-Migration.md).

## The memory model

A migration loads the whole instance into memory and walks the migrator chain one version at a time:

- **Load** is full-DOM: `resource.load` builds the complete `EObject` tree.
- Each single-version **step** copies the whole tree (the name-matching copier resolves references across
  the entire graph), so a step holds the **source and target trees at once** — roughly **2× the model's
  resident size**. The previous tree is GC-able once a step completes, so a chained N-version upgrade is N
  sequential ~2× peaks, not N× resident at once.
- The resident size of a parsed model is itself a **multiple of its serialized bytes** (object headers,
  references, feature maps) — commonly several times — and varies by model.

So plan for **several times the serialized size** in heap headroom. Measure it on a representative instance
rather than guessing:

```
SingleUpgradeCli --configurer <fqcn> --input big.library --measure-heap
```

prints the run's approximate peak heap. `batch-upgrade` can also record peak heap (`BatchUpgrader` built
with `measurePeakHeap`), reported as `Peak heap: … (approximate)`.

## Guard rail: a pre-flight size limit

Rather than discover the ceiling as an `OutOfMemoryError` mid-run, set a **size guard**. It checks the
serialized input size *before* the load and either refuses or warns:

```
batch-upgrade … --max-bytes 50m --on-oversize refuse   # refuse instances over 50 MiB (default when a cap is set)
batch-upgrade … --max-bytes 50m --on-oversize warn     # log a warning and proceed
SingleUpgradeCli … --max-bytes 50m --on-oversize refuse
```

`--max-bytes` accepts a plain byte count or a `k`/`m`/`g` (power-of-1024) suffix. With **refuse**, an
oversized instance is recorded as a batch failure (so the exit code reflects it) and — if a dead-letter
directory is set — copied aside with its diagnosis; the original is never loaded. With **warn**, the run
proceeds but flags the instance. No cap is set by default, so existing behaviour is unchanged. In code this
is `BatchUpgrader.Options.budget` / `ResourceBudget`.

The limit is an **operational guard rail**, sized from measurement — not an exact OOM boundary (the
in-memory multiple varies by model).

## Cancellation

A chained upgrade of a large instance can run for a long time. The engine honours its
`org.eclipse.emf.common.util.Monitor`: call `monitor.setCanceled(true)` and it stops at its next
**checkpoint** — between single-version steps, and before load and re-serialization — throwing
`MigrationCancelledException` rather than running the rest of the chain. A batch run stops between files
when its `Options.monitor` is cancelled, and mid-file too (the monitor is threaded into the upgrade); a
cancellation is not recorded as a per-file failure. This makes an interactive or server-driven run
**promptly interruptible**.

## Does it fit? Full-DOM or out-of-core

Since 1.1.0 there are two engines: the full-DOM engine in `emodel`, and out-of-core migration of a model
partitioned by Tessera, in `emodel-partitioning` ([Migrating partitioned models](EModel-Partitioned-Migration.md);
[design](EModel-Out-of-Core-Migration-Design.md)). This guide is for deciding which one a model needs.

1. **Measure the full-DOM peak.** Run `--measure-heap` (above) on a representative instance. As a rough guide,
   the out-of-core spike's two-step migration of a generated model needed **five to six times the size of its
   XMI**: 320 to 384 MB of heap for about 60 MB of XMI, 356,000 objects. If that fits, with headroom, in the heap you can give
   a migration, use the full-DOM engine. It is built, supported and, at that size, faster (16 s against 19 s).
2. **Out-of-core needs the model partitioned**, by [Tessera](https://sdybiec.github.io/EMF-Model-Partitioning/),
   on a containment reference that splits the model into many similar pieces. Every version of the metamodel must
   keep stable IDs, containment proxies and Tessera's fragmenting annotation on that reference
   ([§7 of the design](EModel-Out-of-Core-Migration-Design.md#7-requirements-on-models-and-tooling)). To partition
   a model that is one large XMI file today, load it with `XMLResource.OPTION_DEFER_IDREF_RESOLUTION`: without
   it, EMF resolves each reference to an object defined later in the file by scanning the resource, which is
   quadratic: loading and partitioning an 89,000-object file took 94 s, and 2 s with the option.
3. **Its memory follows the largest partition, not the model.** The spike migrated the 356,000-object model in
   28 MB. **Look for hubs:** an object that many partitions refer to through a reference with an `eOpposite` (a
   shared catalogue entry, a system-wide author) holds a link back to every referrer, so its partition grows with
   the model. In the spike's models the root partition is such a hub, which is why the heap needed grew from
   12 MB at 1,000 branches to 28 MB at 4,000.
4. **Classify each migration step** by what it reads and writes
   ([§4](EModel-Out-of-Core-Migration-Design.md#4-classifying-migrations-by-locality)). A step that touches only
   its own partition (L0) costs nothing extra. A step that reads other partitions (L1) costs **time, not memory**:
   at 4,000 branches, with four partitions resident, the spike's one L1 step loaded a partition 19,601 times,
   which is most of why out-of-core was slower. A step that moves objects between partitions (L2) runs
   out-of-core since 1.3.0, in a pass of its own; one that works on the whole model (L3) cannot.

| The model… | Use |
|---|---|
| fits the heap, with headroom | the full-DOM engine |
| does not fit, is (or can be) partitioned, and every step is L0, L1 or L2 | [out-of-core](EModel-Partitioned-Migration.md) |
| does not fit, and a step is L3 | a larger heap, or rewrite the step to be local |
| has one partition that alone is too large | a finer partitioning, or one that splits the hub |

Out-of-core, choose next between the driver, run offline, and upgrade on load, as the application runs:
[Choosing a strategy](EModel-Large-Model-Strategy.md).

**Current figures.** The numbers above are from the design's
[spike results](EModel-Out-of-Core-Migration-Design.md#101-the-p0-spike). The weekly
[Large models workflow](https://github.com/sdybiec/Cambium/actions/workflows/large-models.yml)
measures them again on Linux, Windows and macOS, at 4,000 and 10,000 branches: the smallest heap for each engine,
and for the partition-by-partition check of the out-of-core result. Each run's summary has the table.

## The ceiling — and out-of-core

Because the copier needs the whole graph resident, **bounded-memory migration of an arbitrarily large
single instance is not achievable with the full-DOM engine** — the guard rail and cancellation make it
*safe and predictable*, not *out-of-core*. Migrating a model an order of magnitude larger than a heap-full
DOM needs a different migration model (roadmap PR-6 cut B/C):

- **Partitioned / fragmented resources** — a model split across many resources (EMF cross-resource
  containment), migrated fragment-by-fragment so only a bounded working set is resident at a time. Requires
  fragmented input and careful cross-fragment reference handling. **Built, since 1.1.0:**
  [Migrating partitioned models](EModel-Partitioned-Migration.md) does this on models partitioned by
  [Tessera](https://sdybiec.github.io/EMF-Model-Partitioning/), so that peak memory follows the largest
  partition rather than the whole model: a 356,000-object model migrates in a 28 MB heap, where the full-DOM
  migration needs 320 MB ([design and measurements](EModel-Out-of-Core-Migration-Design.md)).
- **A lazy-loading store** (CDO or a binary/DB-backed resource) — migrate object-by-object while the store
  pages the graph in and out.

For a model that is not partitioned: keep instances within the measured heap budget, use the size guard to
refuse what won't fit, and split very large corpora at the source where you can.
