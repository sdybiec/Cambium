# Migrating partitioned models

> **Migrate a model too large for the heap, one partition at a time.** If a model is partitioned by
> [Tessera](https://sdybiec.github.io/Tessera/), the `emodel-partitioning` module migrates it
> partition by partition. The heap it needs follows the **largest partition**, not the whole model. It writes
> nothing to the model until every partition has migrated and the result has been checked, then publishes it all
> at once. New in 1.1.0.

This page is the user guide. To see it end to end first, read the
[partitioned example walkthrough](EModel-Partitioned-Example-Walkthrough.md). The [design](EModel-Out-of-Core-Migration-Design.md) explains why it works and records
what was measured. [Large models](EModel-Large-Models.md#does-it-fit-full-dom-or-out-of-core) helps you decide
whether you need it.

## When to use it

Use the ordinary full-DOM engine while the model fits the heap. It is simpler and, at that size, often as fast.
Use the out-of-core driver when all of these hold:

- the model does not fit, or will not for long. As a guide, full-DOM needs five to six times the XMI's size in heap;
- it is, or can be, partitioned by Tessera on a containment reference that splits it into many similar pieces;
- no step in the chain needs the whole model at once (L3): each reads and writes only its own partition (L0), reads
  other partitions (L1), or moves objects between partitions (L2).

To choose between the driver, run offline, and upgrade on load, as the application runs, see
[Choosing a strategy](EModel-Large-Model-Strategy.md). The walkthroughs take one model both ways:
[with the driver](EModel-Partitioned-Example-Walkthrough.md), and
[on load](EModel-On-Load-Example-Walkthrough.md). Running the driver on a real model step by step is the
[runbook](EModel-Partitioned-Migration-Runbook.md); writing steps that run one partition at a time, the
[locality cookbook](EModel-Locality-Cookbook.md).

The scheduled *Large models* workflow measures both engines. In its first run, a model of 890,000 objects (145 MB of
XMI) needed:

| Engine | Smallest heap |
|---|---|
| Out-of-core | 56–80 MB |
| Full-DOM | 768–896 MB |

The [design doc](EModel-Out-of-Core-Migration-Design.md#102-testing-and-documenting-beyond-the-spike) has the full
table.

## Add the module

```xml
<dependency>
  <groupId>com.humanfactor.emf</groupId>
  <artifactId>emodel-partitioning</artifactId>
  <version>1.2.0</version>
</dependency>
```

The module brings Tessera 2.1, `com.humanfactor.emf:partitioning`, from Maven Central. The core, `emodel`, does not
depend on Tessera.

Since 1.2.0 the module is also an OSGi bundle, `com.humanfactor.emf.emodel.partitioning`, for Eclipse and Equinox
applications. It exports `com.humanfactor.emf.emodel.partitioning` and imports Tessera's packages at `[2.0,3)`, from
Tessera's own bundle, `com.humanfactor.emf.partitioning`. Its other imports are `emodel`'s packages, EMF's and
SLF4J's. Since 2.0, Cambium's p2 update site carries it, with Tessera, in the feature **Cambium (Out-of-Core Migration)**; before, install both from Maven Central.

Cambium 1.1 was built on Tessera 1.1.2. A store that Tessera 2.0 has saved to, for example after `ModelPartitioner`
wrote it, can be read by Tessera 2.0 only: 2.0 stores its catalog and indexes as `.sxmi` files and converts a 1.x
store one way. The driver carries either format through a migration unchanged.

## What the model needs

These are the design's [§7](EModel-Out-of-Core-Migration-Design.md#7-requirements-on-models-and-tooling)
requirements:

- **Tessera's directory layout.** The model lives under a base directory, with one file per partition:
  `<base>/partitions/<fragmentRootId>.xmi`. Tessera's sidecars, its catalog and indexes (`*.sxmi`, and
  `sidecar-format.properties`), sit beside them: carried over unchanged, or, after an L2 step, rewritten and
  published with the partitions.
- **Stable IDs.** Every partition root, and every object referenced from another partition, has an ID, and every
  step keeps it. `VersionCopier.copyXMIIDs` does this already. The driver fails a partition whose root has no ID,
  and fails a step that drops or changes an ID, naming the object. An object a step creates without an ID gets a
  new UUID, as Tessera gives every object one.
- **One namespace per version**, as everywhere in Cambium. The driver reads each partition's version from its root
  element's namespace. It refuses a model whose partitions are at different versions.
- **The fragmenting annotation in every version.** Each version's `.ecore` must mark the same containment
  references with `http://humanfactor.com/emf/partitioning`, or their renamed successors.
- **For generated models, `containmentProxies="true"`** in every version's genmodel, so that a generated
  containment list can hold a child stored in another partition. The
  [partitioned example](EModel-Partitioned-Example-Walkthrough.md) is generated code throughout.
- **A resource factory for each version's content type**, as the full-DOM path needs. `CopierMigrator` creates each
  migrated resource by content type. Standalone, that means registering an XMI factory, for example with
  `Resource.Factory.Registry.INSTANCE.getExtensionToFactoryMap().put("xmi", new XMIResourceFactoryImpl())`.

## Partition a model that is one file

`ModelPartitioner` turns a model that is one XMI file into Tessera's layout:

```java
ModelPartitioner.Result result = ModelPartitioner.partition(
        Paths.get("library.xmi"), Paths.get("/data/library"), driver.newResourceSet(),
        libraryPackage.getLibrary_Writers());   // the containments each of whose children starts a partition
```

- **It defers IDREF resolution while it loads.** Without that, EMF resolves each reference to an object defined
  later in the file by scanning the resource, which is quadratic in the model's size.
- **It gives every object without an ID a new UUID.** Objects that already have an ID keep it.
- **Without references, it partitions on the marked ones.** If you name no containment references, it uses those
  the metamodel marks with `http://humanfactor.com/emf/partitioning`.
- **It holds the whole model while it works,** so it needs the heap a full-DOM load does, once.

Choose a reference that splits the model into many pieces of similar size, and that nothing many partitions refer
to through an `eOpposite` lives beside, because that object's partition becomes a hub
([Sizing](#sizing-and-troubleshooting)). Choosing the references, finding hubs and checking the result are in
[Partitioning a large model](EModel-Partitioning-A-Large-Model.md).

## Declare each step's locality

The driver runs only steps that declare how far they reach. Put `@MigrationLocality` on the migrator class:

```java
import com.humanfactor.emf.emodel.upgrade.copier.MigrationLocality;
import com.humanfactor.emf.emodel.upgrade.copier.MigrationLocality.Locality;

@MigrationLocality(Locality.L0)
public class LibraryMigratorV1_0_0 extends CopierMigrator { … }
```

| Class | The step… | Out-of-core |
|---|---|---|
| **L0** | reads and writes only the partition it is given: renames, type changes, added or removed features, enum mappings, defaults | yes, one partition at a time |
| **L1** | writes only its own partition, but reads objects in others | yes, reading other partitions through a bounded reader; it starts a new pass |
| **L2** | moves objects to new parents, between partitions or within one | yes, since 1.3.0: it says which objects move where (`MovePlanner`), and the driver moves them through Tessera; it is a pass of its own |
| **L3** | creates, merges or splits objects across partitions, or aggregates over the model | never: refused; migrate full-DOM |

A step without the annotation counts as L3, so it is refused rather than allowed to produce a wrong model. Where you
cannot annotate the steps, for example migrators another team or an older release wrote, set `undeclaredSteps` to
L0 or L1 (`--undeclared-steps`, `-Demf.undeclaredSteps`) to run them at that locality. L1 is the safer choice when
unsure, since it lets a step read other partitions. A step that in fact moves objects between partitions is still
caught: a child partition it drops or moves fails its partition, and an object it copies from another fails
verification. A step run as L0 that reads another partition stops at that read, naming it. The report lists each
step run this way in its warnings. Declare
the least demanding class that is true of **everything** the step does, including its copier's overrides and its
`finalize` hook. Out-of-core, `finalize` runs once per partition, with that partition's root. A copier that only
matches names and declared renames is L0.

Your copiers need no other change. A `VersionCopier` copies one partition when the driver puts it in partition
scope. In that mode it never resolves a reference into another partition. Instead it carries the reference across
with the same URI, as a proxy of the next version's class.

### How each locality runs

Each step runs at its own class; a chain is not run at the class of its most demanding step.

| Class | The driver (offline) | Upgrade on load |
|---|---|---|
| **L0** | Joins the current pass: each partition is copied through it in partition scope, alone. | Runs as each partition loads. A chain of L0 steps only is the engine's stream upgrade of the partition. |
| **L1** | Starts a new pass, so the partitions it reads are all at its source version; reads them through a bounded neighbour reader (Tessera-backed, or LRU with `lruReader`). | Runs as each partition loads, reading other partitions at its source version from their originals, migrated there first if they are older. |
| **L2** | A pass of its own, in three phases: plan the moves partition by partition (`MovePlanner`), copy every partition in place, then move the objects through Tessera, which rewrites the links to them. | Cannot run one partition at a time: `install` runs the driver on the whole model, up to the last L2 step, before anything loads; the steps after it run on load. Refused for a model in a store. |
| **L3** | Refused, naming the step. | Refused at `install`, naming the step. |

For example, ExtLibrary, this module's test fixture, has four steps:

| Step | Class |
|---|---|
| 1.0.0 → 1.1.0 | L1: a loan's new `bookTitle` is read from its book, often in another partition |
| 1.1.0 → 2.0.0 | L0 |
| 2.0.0 → 2.1.0 | L1 |
| 2.1.0 → 2.2.0 | L2: each loan moves to its book's branch |

**The driver, from 1.0.0 to 2.2.0,** runs three passes, as its report says:

1. `1.0.0 -> 1.1.0 (L1) -> 2.0.0 (L0)`: every partition through both steps; the L1 step reads the others at 1.0.0,
   which the input is.
2. `2.0.0 -> 2.1.0 (L1)`: a new pass, so that every partition this step reads is at 2.0.0, as the first pass left
   them.
3. `2.1.0 -> 2.2.0 (L2)`: plan the moves, copy every partition, then move the loans through Tessera.

Then it verifies the staged model, and publishes every partition at once.

**Upgrade on load, from 1.0.0 to 2.1.0,** runs no pass: as the application loads a partition, it is migrated
through all three steps, alone. The 1.0.0 step reads other partitions at 1.0.0, from their originals. The 2.0.0
step reads them at 2.0.0: each original is migrated from 1.0.0 to 2.0.0 for that, in partition scope, its own L1
step reading at 1.0.0 in turn. Partitions are read at a version, not loaded in the application's manager, and a
reader per version holds at most `neighbourBudget` of them.

**Upgrade on load to 2.2.0** meets the L2 step: `install` runs the driver over the whole model to 2.2.0 first, so
nothing is left for on load to do. With a later L0 or L1 step, say to 2.3.0, `install` would run the driver to
2.2.0, and the 2.3.0 step would run on load.

### An L1 step reads through `neighbour`

A step that needs a value from an object in another partition reads it through `VersionCopier.neighbour`:

```java
@Override
public void finalize(EObject sourceRoot, EObject copiedRoot) {
    for (Map.Entry<EObject, EObject> entry : entrySet()) {
        EObject loan = entry.getKey();
        if (!loan.eIsProxy() && "Loan".equals(loan.eClass().getName())) {
            EObject item = (EObject) loan.eGet(loan.eClass().getEStructuralFeature("item"), false);
            EObject book = neighbour(item);   // read from its own partition, at this step's source version
            if (book != null) {
                EObject copy = entry.getValue();
                copy.eSet(copy.eClass().getEStructuralFeature("bookTitle"),
                        book.eGet(book.eClass().getEStructuralFeature("title")));
            }
        }
    }
}
```

`neighbour` returns a real object for a proxy, loaded by the driver's reader. The reader holds at most
`Options.neighbourBudget` partitions and evicts the least recently used. Read the object's values, but don't keep
it, change it or copy it. On the full-DOM path, `neighbour` resolves the proxy the way EMF does, so the same step
runs on both engines.

A step that calls `neighbour` on a proxy without being declared L1 fails, and the error says to declare it.

A hook that sets a reference itself, as a `finalize` may, should read the source reference without resolving
(`eGet(feature, false)`) and set the target to `counterpart(value)`. That gives the copy of an object in this
partition or, for a proxy into another, a proxy of the next version's class with the same URI. On the full-DOM path
it is simply the copy.

### An L2 step says what it moves: `MovePlanner`

A step that moves objects to new parents implements `MovePlanner` as well as being declared L2 (since 1.3.0). It
says, before anything is copied, which objects move where. Its copier copies every object where it is, and the
engine moves them afterwards:

```java
@MigrationLocality(Locality.L2)
public class LibraryMigratorV2_1_0 extends CopierMigrator implements MovePlanner {
    …
    @Override
    public void planMoves(EObject root, MovePlan plan) {
        for (Iterator<EObject> it = EcoreUtil.getAllProperContents(Collections.singleton(root), false); it.hasNext();) {
            EObject loan = it.next();
            if (!"Loan".equals(loan.eClass().getName())) continue;
            EObject book = (EObject) loan.eGet(loan.eClass().getEStructuralFeature("item"), false);
            if (book.eIsProxy()) {
                plan.moveToContainerOf(loan, book, "loans"); // in another partition: its branch is there
            } else if (book.eContainer() != loan.eContainer()) {
                plan.move(loan, book.eContainer(), "loans");
            }
        }
    }
}
```

- **`planMoves` runs at the step's source version**, once with the whole model's root on the full-DOM path, or
  once per partition with the partition's root. Objects in other partitions are proxies there: read references
  with `eGet(feature, false)`, never resolve them, and name a new parent you can reach only through a proxy with
  `moveToContainerOf(object, anchor, feature)`, "the container of `anchor`". Both paths must plan the same moves,
  as the example does: a proxy and a different container mean the same thing.
- **A move names the containment in the target version** that holds the object afterwards. The object keeps its ID
  and its contents' IDs.
- **Moves are applied in the order of the moved objects' IDs**, whatever order they were planned in, so both paths
  append them to their new lists in the same order.
- **On the full-DOM path**, `CopierMigrator.migrate` applies the moves to the copy in memory. The stream upgrade of
  one partition (`upgradeModel(InputStream, URI, …)`) cannot apply a move into another document, and fails,
  saying to use the driver.

Out-of-core, an L2 step is a pass of its own, in three phases:

1. **Plan.** Each partition is loaded alone and given to `planMoves`. The plan, a line per move naming the object
   and its new parent (or anchor) by partition file and ID, is kept in the pass's work directory. It also records
   the model's root partitions, the IDs of the moved objects and what they hold in their partitions, and, for a
   moved object that roots a partition of its own, what holds it.
2. **Copy.** Each partition is copied in place, as for an L1 step: it may read other partitions through
   `neighbour`. As each staged partition is written, the driver notes which moves it links into, in the pass's
   `referrers/` directory, which a resumed run reads.
3. **Move.** A Tessera `DefaultPartitionManager` is opened on the staged model, and each object is moved under its
   new parent in memory. The partitions the copy found linking into a move are loaded and held until the move is
   saved. Tessera's save writes the partitions that changed, rewrites the links to a moved object in the partitions
   its reverse-reference index names and in those held, and updates its catalog and indexes. Moves are saved in
   batches, so that the partitions they change, with the partitions that link into them, stay within
   `neighbourBudget` (at least 4); a move that needs more is saved alone.

Tessera's reverse-reference index names the links that were on disk when Tessera last saved the model, so on its
own it misses a link an earlier step of the run made, or one an application wrote without Tessera. The copy
phase finds those links in the staged partitions themselves, so the moves rewrite them too; before 2.0, such a
link was left dangling, verification caught it, and the run published nothing.

The changed catalog and indexes are published with the partitions (see Publishing). The report counts the moves
planned and the objects moved: a move whose object is under its new parent already moves nothing.

An object moved into a containment that holds partitions elsewhere in the model, or that the target version marks
as fragmenting, becomes a partition of its own, as Tessera would make it for an application.

A run that dies before the move phase resumes from the plan and the staged copies. One that dies during it runs
the L2 pass again from its input, since some partitions may have been saved with their moves and some not.

### What the driver catches

A step declared L0 or L1 might still change which partition an object belongs to. The driver and the verifier
catch the ways it can:

- a partition that holds different child partitions after the step than before: a child dropped, or no longer a
  contained proxy;
- if the metamodel marks its fragmenting references, a child partition under an unmarked reference, or a real
  object under a marked one;
- an ID in two partitions, which the verifier finds;
- a step that drops or changes an ID;
- copying a partition that loads another.

## Run it

```java
EModelEvolution evolution = …;   // built and registered, as for the full-DOM engine
PartitionedMigrationDriver driver = new PartitionedMigrationDriver(evolution);

Path base = Paths.get("/data/library");        // holds partitions/
Path work = Paths.get("/data/library.work");   // staging; same file system as base
PartitionedMigrationDriver.Options options = new PartitionedMigrationDriver.Options();

PartitionedMigrationDriver.Report report =
        driver.migrate(base, work, PartitionedMigrationDriver.directorySwap(base), options);
System.out.println(report);
```

`migrate(base, work, publisher, options)` migrates to the evolution's most recent version. To migrate to another
version, pass its namespace or its `EModel` as the second argument.

A run goes like this:

1. It recovers any publish that an earlier run died in.
2. It reads the model's version and finds the chain in the evolution.
3. It groups the chain into **passes**. A pass takes every partition through a run of consecutive steps, and each
   L1 step starts a new pass. That's because an L1 step reads other partitions at its own source version, which
   only a finished pass leaves them at.
4. It migrates each partition alone, in its own `ResourceSet`, and stages the result in `work` with a journal.
5. It checks the staged model ([Verification](#verification)).
6. It publishes.

The model under `base` is not touched before the publish.

### From the command line, or Maven

`PartitionedUpgradeCli` runs the same migration from a shell. It takes the evolution from the
`BatchUpgradeConfigurer` your application already provides for `BatchUpgradeCli`. The converter that configurer
builds holds the `EModelEvolutionModelUpgrader` whose evolution is run.

```
java com.humanfactor.emf.emodel.partitioning.PartitionedUpgradeCli \
    --configurer com.acme.AcmeBatchUpgradeConfigurer \
    --model /data/library [--work /data/library.work] [--target <nsURI>] \
    [--resume] [--dry-run] [--no-verify] [--lru-reader] [--neighbour-budget 4] [--undeclared-steps L0|L1] \
    [--max-bytes 50m --on-oversize refuse|warn] [--measure-heap] \
    [--partition library.xmi [--fragment-on Library.writers] [--partition-only]]
```

- `--target` defaults to the configurer's target content type.
- `--work` defaults to `<model>.work`, beside the model.
- `--partition` first partitions a one-file model into `--model` with `ModelPartitioner`. `--fragment-on` names
  the containments as `Class.feature`.

Exit codes:

| Code | Meaning |
|---|---|
| 0 | The migration finished. |
| 1 | The migration failed. The model is unchanged; run again with `--resume` to continue. |
| 2 | A usage or configuration error. |

The `partitioned-upgrade` goal runs it from Maven. The project running the goal must depend on
`emodel-partitioning`, as `batch-upgrade` needs `emodel`:

```
mvn com.humanfactor.emf:emodel-maven-plugin:partitioned-upgrade \
    -Demf.configurer=com.acme.AcmeBatchUpgradeConfigurer -Demf.model=/data/library \
    [-Demf.resume=true] [-Demf.dryRun=true] [-Demf.verify=false] [-Demf.maxBytes=50m] \
    [-Demf.partition=library.xmi -Demf.fragmentOn=Library.writers]
```

### Options

| Option | Default | What it does |
|---|---|---|
| `verify` | `true` | Check the staged model before publishing, and publish nothing if the check finds a problem. |
| `verifier` | `null` | The check to run. `null` uses `driver.newVerifier()`, which checks links, opposites and versions. Supply one with joins to check copied values. |
| `resume` | `false` | Keep the partitions an earlier, failed run staged, instead of migrating them again. |
| `dryRun` | `false` | Migrate, stage and verify, then delete the staged work without publishing. |
| `budget` | unlimited | A `ResourceBudget` on each partition's file size, checked before it loads: refuse, or warn. |
| `monitor` | `null` | Cancel the run between partitions with `monitor.setCanceled(true)`. The staged work is kept. |
| `neighbourBudget` | `4` | How many other partitions an L1 step may hold resident. |
| `lruReader` | `false` | Read other partitions through a plain LRU resource set (`LruNeighbourReader`), not Tessera's `PartitionManager` (`TesseraNeighbourReader`). |
| `progress` | `null` | Called after each partition is staged. |
| `measurePeakHeap` | `false` | Record the run's peak heap in the report. It resets the JVM-wide peak counters. |
| `undeclaredSteps` | `null` | `L0` or `L1`: run steps that declare no `@MigrationLocality` at that locality. `null` refuses them. Since 1.2.0. |

The `Report` gives:

- the source and target versions, and the passes;
- partitions migrated, and partitions skipped on resume;
- proxies translated;
- reads into other partitions, and the loads they needed;
- the largest partition;
- the verification result, and whether the model was published;
- for an L2 step, the moves planned and the objects moved (since 1.3.0).

### Publishing

- **`directorySwap(base)`** renames the live `partitions/` aside to `partitions.previous`, renames the staged one
  into place, then deletes the old one. A process that dies part way through leaves a state the next run repairs
  first: between the renames it puts the old model back, and after them it finishes the swap. You can also repair
  it directly with `PartitionedMigrationDriver.recover(base)`. Keep `work` on the same file system as `base`, so
  the renames are atomic.
- **`manifestCommit(commit)`** stages every partition into a Tessera `ManifestCommit` and commits it with one
  compare-and-set of the manifest. That works for `LocalManifestCommit` and for `S3ManifestCommit` on an object
  store. A run that loses the compare-and-set to a concurrent writer publishes nothing and fails. Publishing its
  staged work again is right only if the other writer changed none of the same partitions; otherwise run the
  migration again on the newer model.

After a run with an L2 step, Tessera's sidecars (its catalog and indexes, beside `partitions/`) changed too, and
are published with the partitions (since 1.3.0). The staged `partitions/` then holds them in `.sidecars/`
(`PartitionedMigrationDriver.STAGED_SIDECARS`). `directorySwap` moves the live sidecars aside with the old
partitions and the new ones up beside `partitions/`, and repairs a swap that died part way through, sidecars
included. `manifestCommit` stages each sidecar under its file name, with the partitions, in the same commit. A
publisher of your own must do the same.

### When a run fails

A failed run leaves the model as it was and keeps `work`. Fix the cause, then either run again with
`options.resume = true`, which skips the partitions already staged, or discard the work with
`PartitionedMigrationDriver.abort(work)`. Every error names the partition, and the object where it can. A
failure within a step also names the step: `getFromVersion()`, `getToVersion()` and `getMigratorName()` on the
`ModelEvolutionException`, which its message ends with.

## Verification

Before publishing, the driver checks the staged model with a `PartitionVerifier`. The verifier reads each partition
alone, twice, so it needs about the same heap as the migration. It checks that:

- every link between partitions has a target;
- the target is at the version the link names, and its class conforms;
- every `eOpposite` points back, and each partition root's container holds it.

It also builds a fingerprint of the model: counts per class, and checksums of every value and link. The fingerprint
doesn't depend on where the partition boundaries fall.

An L1 step copies values across partitions. Check those values with a **join**:

```java
options.verifier = driver.newVerifier()
        .join(new PartitionVerifier.Join("Loan", "item", "bookTitle", "title"))  // loan.bookTitle == loan.item.title
        .localCheck(object -> …);                                                 // a problem, or null
```

A model that fails the check is not published. The staged model stays in `work` so you can look at it.

You can also run the verifier on its own, on any model in Tessera's layout, for example after migrating:

```java
PartitionVerifier.Result result = driver.newVerifier().check(base, Paths.get("/tmp/spill"));
```

## Sizing and troubleshooting

- **Out of memory.** The heap follows the largest partition, so find it: the report names it, and so does the
  verifier's `Result.largestPartition`. An object that many partitions reference through an `eOpposite` (a hub, such
  as a shared catalogue entry) holds a link back to every referrer, so its partition grows with the model. Split it,
  or partition more finely. In the measured models the root partition is such a hub, which is why 10,000 branches
  needed more heap than 4,000.
- **An L1 step is slow.** Each read into a partition that isn't resident is a load. Raise `neighbourBudget` if
  memory allows. A step that only needs a few values can instead read a small index built by an earlier pass.
- **"is L3, since it declares no @MigrationLocality".** Add the annotation, or migrate full-DOM. For a step that
  really is L3, see [L3 steps](#l3-steps).
- **"loaded N resources, not only the partition".** Something in the step resolved a proxy. That's usually a
  `finalize` hook or copier override calling `eGet` with resolution on. Read references with `eGet(feature, false)`,
  and read other partitions through `neighbour`.
- **"lost its ID" / "has no ID".** A step dropped or changed an object's ID, or a partition's root has none. Tessera
  links partitions by ID, so the result would have dangling links.
- **"at 2 versions".** The partitions disagree on their version. The driver migrates models at a single version
  only; see [Every partition at one version](#every-partition-at-one-version-for-the-driver) for how a model gets
  there and what to do.
- **"changed which partitions it contains".** A step dropped a child partition from its parent, or moved it
  somewhere it is no longer a contained proxy. The child would be orphaned. A step that changes which partition
  an object belongs to is L2: declare it, and say what it moves with `MovePlanner`.
- **"does not mark it as fragmenting" / "needs a partition of its own".** The target metamodel marks some
  containment references as fragmenting (`http://humanfactor.com/emf/partitioning`, `fragments=true`), but a child
  partition is held by an unmarked reference, or a real object by a marked one. Mark the same references, or their
  renamed successors, in every version. Otherwise the step merges or splits partitions, which is L2.
- **"duplicate ID" (verification).** The same ID is in two partitions. A step copied or moved an object into its
  own partition from another, perhaps one it read through `neighbour`. To move it, make the step L2 and plan the
  move; to copy it, the step is L3.
- **"is L2, but does not say which objects it moves".** Implement `MovePlanner`.
- **"loaded N resources" while planning.** `planMoves` resolved a proxy. Read references with
  `eGet(feature, false)`, and use `moveToContainerOf` for a parent in another partition.
- **Partitions missing after copying a model from Windows or macOS.** Tessera before 1.1.2 named partition files by
  ID in a case-sensitive way, and IDs that differ only in case collided on a case-insensitive disk. Tessera 1.1.2
  names files case-safely. Re-partition any model written by an older version on such a disk.

## Upgrade on load

An application that works on the model through Tessera's `DefaultPartitionManager` can upgrade it as it uses it,
instead of migrating it first. `OnLoadUpgrade` (since 1.3.0) upgrades each partition as the manager loads it, so
the application only ever sees the target version, whatever versions the files on disk are at:

```java
DefaultPartitionManager manager = new DefaultPartitionManager(URI.createFileURI(base.toString()));
manager.resourceSet().getPackageRegistry().put(targetNsURI, targetPackage); // the version the app works with
OnLoadUpgrade upgrade = OnLoadUpgrade.install(manager, base, evolution);       // or install(..., targetEModel)

Partition root = manager.attachModel(rootId); // every partition it reaches loads at the target version
```

- **Reading does not rewrite a file.** A partition is written at the target version when the application next
  saves it (Tessera saves the partitions it changed), or by the drain.
- **The drain** upgrades and saves every partition still at an older version, one at a time, each in its own
  operation of the manager, and unloads the ones it loaded only for that. A partition the application has loaded
  and changed is left to the application's own save, and listed in the report:

  ```java
  OnLoadUpgrade.DrainReport report = upgrade.drain((partition, drained) -> log(partition), monitor);
  ```

- **`status()`** says how far the model on disk has converged: how many partitions are at each version, and how
  many are not at the target yet. It reads each file's root element only.
- **L0 and L1 steps run as each partition loads** (L1 since 2.0). An L1 step reads other partitions at its own
  source version, as they were before the upgrade, whatever the application has saved since. While the chain
  holds an L1 step, the upgrade keeps a copy of each partition in `.cambium/originals/` beside the model's
  `partitions/` before it is first overwritten or deleted, and brings the copy, or the file if it is still old, to the version the step reads,
  migrating it there through the same chain if it is older. Each version's reader holds
  `OnLoadUpgrade.Options.neighbourBudget` partitions resident (8 by default). The drain that leaves every
  partition at the target deletes the copies. So the partition reads the model as the driver would have: an
  application's changes to the partitions it reads are not seen, as they would not be offline. A partition that
  was overwritten at the target version without the upgrade installed, so without its copy, can't be read by an
  L1 step, and loading a partition that reads it fails, saying so.

  The copies are kept with the model, through the same URI handlers as its partitions: in `<base>/.cambium/` for
  a model on disk, and in the store for a model in one (since 2.1.0). So every process that opens the model with
  the upgrade installed finds the copies another one kept, and they are as durable as the model.
- **L2 steps run at install** (since 2.0). A step that moves objects between partitions can't run one partition
  at a time, so `install` migrates the whole model with the driver, up to and including the last L2 step on the
  way to the target, before the application loads anything; the steps after it run on load. The run works in
  `<base>/.cambium/work` (or `Options.work`), with `Options.driver` as its options, and publishes by directory
  swap; `getDriverReport()` returns its report. The driver needs every partition at one version, so `install`
  refuses partitions on both sides of the step, or at two versions before it (drain an upgrade on load to the
  step's source version first), and a manager that has loaded partitions already.
- **L3 steps, and steps that declare no locality, are refused**, naming the step.
- **In a store**, call `manager.installStore(...)` before `OnLoadUpgrade.install`, and pass as `base` a local
  directory for the upgrade's own state. The upgrade finds the partitions with Tessera's
  `manager.storedPartitions()` (Tessera 2.1), which lists them through the store. It reads each partition's
  version, upgrades it, and drains it through the same store, so `status()`, `drain()` and `install`'s checks
  see the model the store holds, with nothing of it on the local disk. An L2 step is refused for a model in a
  store: the driver run it needs works on the local file system, so migrate a local copy past it with the driver
  and store that. The copies an L1 step reads are kept in the store too, under
  `.cambium/originals/` beside `partitions/`, so processes on several machines can open and save the model, each
  with its own local `base`, as long as each has the upgrade installed: a partition saved without it has no copy.
  The store needs room for a copy of each partition saved before the drain, up to the whole model. The drain that
  completes the model deletes the copies of the partitions it lists. A copy kept by another process, of a
  partition deleted since, is listed nowhere and stays; it is not read again.
- `uninstall()` takes the upgrade out again.

Each partition is upgraded with the engine's stream upgrade, which an application that loads partitions some
other way can also call itself: `IModelUpgrader.upgradeModel(InputStream, URI, …)`. It keeps each reference to
another partition as it was written, translated to the new version, and each object's ID, and copies no child
partition into its parent: what it writes for a partition is what the driver writes. Before 1.3.0 it dropped the
IDs and, for a partition holding others, copied them in (see the changelog). `IModelUpgrader.classify` tells such
an application whether a partition is current, older, newer than it knows, or not its model at all.

## Limits, and when you meet them

What the partitioned path does not do yet (this section was *Not supported yet* before 2.1.0). Each limit is
described by the situations in which a project meets it, what to do then, and what lifting it would take.

### Every partition at one version, for the driver

**What it is.** The driver migrates a model whose partitions are all at one version, and refuses a mixed model
("at 2 versions"). Upgrade on load handles a mixed model, each partition taking its own way to the target.

**How a model becomes mixed.** The driver never leaves one so: it stages every partition and publishes them all
at once, or nothing. A model becomes mixed when:

- upgrade on load has run and its drain has not finished: a partition is written at the new version only when the
  application saves it (the usual case);
- partitions were restored from an older backup, copied in from another installation, or rewritten at a newer
  version by a tool other than Cambium.

**When you meet it.**

- **Finishing an upgrade on load with the driver.** An application has upgraded on load for a while, and you want
  to finish the model in one batch with the driver, the CLI or the Maven goal, because draining it through the
  application is too slow. The driver refuses until the drain has finished.
- **A release whose chain gains an L2 step before the drain has finished.** An application upgraded on load to
  2.1.0, with half its partitions saved there and half still at 2.0.0, gets a release that targets 2.2.0, whose
  2.1.0 → 2.2.0 step moves objects. `install` runs the driver for that step, so it refuses: the partitions are at
  two versions before it. Chains of L0 and L1 steps do not meet this; upgrade on load takes each partition from
  its own version.
- **Driver-based tooling on a live model.** A pipeline that runs the driver on whatever is in the model's
  directory fails once any application has upgraded part of it on load.
- **Partial restores.** Restoring some partitions from an older backup leaves the model mixed; only upgrade on load
  reads it as it is.

**What to do.**

- Drain it: install an upgrade on load to the version you need (for an L2 step, the step's source version) and
  call `drain`. The drain is itself a full migration, but done one partition at a time through the application's
  manager:
  - it is serial, with no staging, so on a large model left mostly unconverted it takes about as long as a driver
    run, and must run where a manager can open the model;
  - it does not finish while the application is editing: a partition the application has changed is left to the
    application's own save (`DrainReport.leftToTheApplication`);
  - it is not all or nothing: a drain cancelled or failed part way leaves the model mixed, readable on load but
    not by the driver;
  - it does not verify: run the `PartitionVerifier` afterwards for the assurance a driver run gives.
- If a batch operation is coming, run the driver directly instead of upgrading on load: it never leaves a model
  mixed.

**What lifting it would take.** The driver would group the partitions by version and take each group along its
own chain to a common version, L0 and L1 steps alone, since an L1 step can read partitions already past its version
from their originals. Before an L2 step every partition must be at its source version, so the groups would meet
there; `install` enforces the same rule today.

### L3 steps

**What it is.** A step that cannot be written to migrate one partition at a time, because it needs, or changes,
the whole model at once, is L3. The driver refuses a chain that holds one, naming the step, and so does upgrade on
load at `install`. The fallback is a full-DOM migration, which needs the whole model in memory, which a partitioned
model usually does not fit.

**When you meet it.** Steps that are L3 by nature:

- **Merging duplicates across the model**, such as two writers of the same name in different branches merged into
  one, with every link to either redirected: finding them needs every partition, and the merge deletes objects
  and re-points links everywhere.
- **Numbering or uniqueness across the model**, such as a catalogue number for every book, or names made unique:
  each partition's result depends on every other.
- **Totals derived from the whole model**, such as a new `Library.totalLoans` or statistics over every branch.
- **Deletions that cascade across partitions**, such as removing expired loans and every link to them, wherever
  it is.
- **Restructuring decided by analysing the whole model**, such as regrouping objects by clustering, where the place
  an object goes cannot be decided from its own partition.

And steps that are refused by accident:

- **A step that declares no `@MigrationLocality`** is treated as L3, unless the driver's `Options.undeclaredSteps`
  runs such steps as L0 or L1. Migrators written before 1.1 are like this.
- **A step that resolves links freely**, in `finalize` or a copier override, instead of reading through
  `neighbour`, is L3 in effect, even if declared L1; the driver stops it with "loaded N resources".

**What to do.**

- Split it into passes: an earlier L1 pass writes a small index (a writer's name to the ID that stays, say), a later
  L1 step reads it through `neighbour`, and an L2 step makes any moves.
- Recast it as L2, if what is global is only which objects go where: a `MovePlanner` often decides it partition by
  partition, and Tessera rewrites the links.
- Migrate past that one step full-DOM, on a machine that holds the model, then partition the result and let the
  driver or upgrade on load take the steps after it.

**What lifting it would take.** On load, even a driver that ran L3 steps could not run one lazily: a partition's
result would depend on partitions not loaded yet. At best `install` would run it eagerly, as it does an L2 step.

### L2 steps on load

**What it is.** A step that moves objects between partitions cannot run one partition at a time: the moved object,
its old and new parents and everything that links to it change together. So `install` runs the driver on the
whole model, up to and including the last L2 step, before the application loads anything; and refuses for a model
in a store, since the driver works on local files.

**When you meet it.** A release whose chain moves objects between partitions, such as:

- reparenting by an attribute: loans moved under their book's branch (ExtLibrary 2.1.0 → 2.2.0), or employees into
  new department objects;
- adding or removing a level of containment whose parent is in another partition;
- splitting or merging partitions, by changing which containments hold a partition of their own.

Then:

- **A long first start on a large model.** The first start of the new version waits for a full migration up to the
  step, even for the L0 and L1 steps before it: the downtime upgrade on load exists to avoid.
- **Disk.** The run stages a copy of the model in `<base>/.cambium/work`: about twice the model's size, for a while.
- **A server that is already working on the model.** `install` refuses once the manager has loaded partitions, so
  the upgrade must be installed at startup, not added to a running process.
- **A model left mixed** before the step: see *Every partition at one version* above.
- **Several instances starting at once** on the same model would each start a driver run, and nothing locks
  against it: start one first, or migrate offline.
- **A model in an object store.** `install` refuses, naming the step. Someone must download the model, run the
  driver, and upload the partitions and Tessera's sidecars together, in a window with no writers.

**What to do.**

- Make the change L0 or L1 if you can: keep the containment and add a reference, instead of moving objects.
- Plan a window: run the driver (CLI or Maven goal) before deploying the release, and let upgrade on load take the
  steps after it.
- For a model in a store, run the driver on a local copy and upload the result.

**What lifting it would take.** For a store: the driver reading and writing through Tessera's store, finding
partitions with `storedPartitions()`, staging in the store and publishing with an atomic multi-partition commit
(Tessera's `ManifestCommit` provides one for S3). Running L2 steps lazily would be a much larger design.

### One partition at a time

**What it is.** The driver migrates one partition after another, on one thread, through every phase, and so does
the drain. The heap follows the largest partition and the neighbour budget, partly because of this.

**When you meet it.** When the time a migration takes matters more than its memory:

- **A large model and a fixed maintenance window.** Tens of thousands of partitions take that many times the time of
  one, while the machine's other cores are idle. This is the main case: the driver exists for large models.
- **Steps that do real work per object**, such as text processing or derived values, which a many-core machine
  could share out.
- **L1 steps that read much of the model.** Each read into a partition that is not resident is a load, one after
  another (19,601 at 4,000 branches in the measurements, design §10.1); in parallel, many would overlap.
- **Storage with latency**, such as a network file system: per-request latency, not the CPU, sets the pace.
- **Draining a large model** left mostly unconverted after upgrade on load.

It does not affect separate models: models in separate directories can be migrated by parallel processes. Two runs
on the same model must not be, as they would share its staging and publish.

**What to do.** Raise `neighbourBudget` if memory allows, so fewer L1 reads load a partition; give the run a fast
local disk; migrate separate models in parallel.

**What lifting it would take.** A bounded pool of workers for the copy phase, with a `parallelism` option beside
`neighbourBudget`: each partition already has its own resource set and copier, so L0 steps parallelise readily, with
a thread-safe journal and report; L1 steps need a reader per worker (more memory) or a shared, thread-safe one. An
L2 pass's moves go through one Tessera manager, which must not be used concurrently, so they stay serial; its plan
and copy phases need not.

### Originals of deleted partitions, after the drain

**What it is.** The drain that completes a model deletes the originals kept for L1 steps on load: those of the
partitions it lists, and those its own process kept. An original another process kept, of a partition deleted
since (by a Tessera merge, say), is listed nowhere, and stays in `.cambium/originals/`.

**When you meet it.** With a chain that holds an L1 step, several processes upgrading the model on load, and an
application that deletes or merges partitions before the drain completes. The original left is not read again; it
only takes space.

**What to do.** Delete `.cambium/originals/` once the model is complete (`status().isComplete()`) and no process
upgrades it on load any more.

**What lifting it would take.** Listing the originals' directory through the store, which needs Tessera's
`PartitionStore.list` to be reachable from the manager for directories other than the partitions'.

The design's [§11](EModel-Out-of-Core-Migration-Design.md#11-phased-plan) lists what comes next.
