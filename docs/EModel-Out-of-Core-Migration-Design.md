# EModel Design: Out-of-Core Migration with Tessera

> **Migrate a large model one partition at a time.** [Tessera](https://sdybiec.github.io/EMF-Model-Partitioning/)
> stores an EMF model as many XMI files, one per partition, each a complete piece of the containment tree, with
> references between partitions written as URIs built from stable IDs. A partition therefore carries its own
> version (its nsURI) and can be upgraded on its own while the rest of the model stays on disk. Peak memory
> becomes about twice the **largest partition**, not twice the whole model. This page designs that path: what
> stays partition-local, what does not, how the engine and the batch runner change, and how the result is
> committed atomically.

**Status: P1 built, in 1.1.0.** The offline path for L0 and L1 steps (§11, P1 and P4) is the `emodel-partitioning`
module, with its extension points in `emodel`; the user guide is
[Migrating partitioned models](EModel-Partitioned-Migration.md). It grew out of a prototype in the test module
(§10.1), which migrated Tessera-partitioned models one partition at a time and measured them, and the testing
around it (§10.2) now runs against the module. Upgrade on load for L0 steps (P3) and L2 steps (P2) followed in
1.3.0. It is the
design for roadmap
[PR-6](EModel-Production-Readiness-Roadmap.md#pr-6--large-model--streaming--out-of-core-support--p1--done-cut-a-safety--predictability-cut-b-out-of-core-for-partitioned-models-110)
cut B, the "partitioned / fragmented resources" option that [Large models](EModel-Large-Models.md#the-ceiling--and-out-of-core)
names as the way past the current ceiling. Where it depends on Tessera, it cites
[Tessera's specification](https://sdybiec.github.io/EMF-Model-Partitioning/emf-model-partitioning-spec/) by
section (§n). §10.1 reports what the spike measured, and the sections it changed say so.

## 1. Problem: why the current engine has a ceiling

A migration step is a copy. `CopierMigrator.upgrade` runs the step's `VersionCopier`, which is an
`EcoreUtil.Copier`: it copies every object of the source tree into the next version's classes, then
`copyReferences` resolves each reference through the copier's map from source object to copy, then
`copyXMIIDs` carries the XMI IDs over. The map, the source tree and the target tree are all resident at once,
so each step peaks at roughly **2× the model's resident size**, itself several times the serialized size
([Large models](EModel-Large-Models.md#the-memory-model)).

Cut A made that safe: a pre-flight size guard (`ResourceBudget`, `--max-bytes`), heap measurement and
cancellation. It did not raise the ceiling. PR-6's acceptance, *"a model an order of magnitude larger than a
heap-full DOM upgrades within a bounded heap"*, needs a migration that never holds the whole model, and the
whole-graph copier cannot do that.

## 2. What Tessera provides

Tessera is a separate EPL-2.0 framework for partitioning EMF models
([repository](https://github.com/sdybiec/EMF-Model-Partitioning)). This design relies on these parts of it:

| Tessera | What it gives a migration |
|---|---|
| **File per partition** (§9.1). A *fragmenting* containment reference, designated by the annotation `http://humanfactor.com/emf/partitioning` (`fragments=true`) in the `.ecore` or through `PartitioningStrategy` (§4), starts a new partition at each child. Each partition is an ordinary `XMIResource`: `partitions/{fragmentRootId}.xmi`, plus `model.root.xmi`. | A partition is a resource Cambium can load, version-detect (its root carries the package nsURI) and save on its own. |
| **Stable IDs and self-describing proxy URIs** (§9.2, §9.3). Every object referenced across a boundary has a stable, globally unique ID; a reference into another partition is the proxy `<base>/partitions/<targetFragmentRootId>.xmi#<targetObjectId>`. | A reference into another partition is a URI, not an object. It stays valid as long as the target keeps its ID and its partition, whatever happens to the target's class. |
| **Lazy loading and eviction** (§7). Partitions load on demand through EMF proxy resolution; an `EvictionManager` unloads the least recently used under a count or byte budget, installed with `PartitionManager.installEviction`; a whole-model traversal respects the budget (§8.2). | Reading beyond one partition stays bounded. |
| **Reverse-reference index** (§9.4). A sharded sidecar (`xref-index-*.properties`) records which partitions reference which objects. | When a migration moves an object to another partition, the partitions that point at it can be found without loading the model. |
| **Atomic multi-partition commit** ([ADR 0007](https://github.com/sdybiec/EMF-Model-Partitioning/blob/main/docs/adr/0007-manifest-single-cas-commit.md)). `ManifestCommit` stages new partition versions, then publishes them with a single compare-and-set of one manifest; `LocalManifestCommit` does the same on a local file system. | A migrated model becomes visible all at once, or not at all. A reader never sees half the partitions at the new version. |
| **Store backends** (§13). Partitions go through the `ResourceSet`'s URI handling, so they can live on an object store as well as on disk. | The same migration works for remote models. |

Two Tessera requirements become requirements on migrated models (§7 below): **stable IDs** on every object
referenced across a boundary, and, for generated models, **`containmentProxies="true"`** in the genmodel, so the
fragmenting lists can hold a child in another resource. Without it Tessera fails fast rather than dropping the
link (§5.2).

Tessera builds on the same EMF train as Cambium (`common` 2.43.0, `ecore` 2.40.0, `ecore.xmi` 2.39.0).

## 3. The key observation: a partition is a migratable unit

Put §2's facts together:

- A partition's root carries the package nsURI, so Cambium's content handlers can tell its version exactly as
  they do for a whole instance.
- `VersionCopier` already preserves XMI IDs, so a migrated object keeps the ID that Tessera's proxy URIs name.
- A reference out of the partition is a URI made of the target partition's root ID and the target's ID. If the
  migration keeps both, the URI written before the migration is still right after it.

So for a migration that does not move objects between partitions, each partition can be migrated **without
loading any other partition**: load it, run the version chain on it, write it, drop it.

```mermaid
flowchart LR
    M[("model, version n<br/>partitions/*.xmi")] --> E["enumerate partitions<br/>(manifest or directory)"]
    E --> P1["partition A<br/>load · migrate n→n+k · write"]
    E --> P2["partition B<br/>load · migrate · write"]
    E --> P3["… one at a time,<br/>or several in parallel"]
    P1 --> S[("staged partitions,<br/>version n+k")]
    P2 --> S
    P3 --> S
    S --> C{"all migrated<br/>and valid?"}
    C -- yes --> F["manifest compare-and-set:<br/>the new version becomes visible"]
    C -- no --> X["abort: drop the staged files;<br/>version n is untouched"]
```

Peak memory is about 2× the largest partition, plus the engine's fixed overhead. The spike confirmed that it
follows the largest partition (§10.1): on 356,000 objects, 28 MB against full-DOM's 384 MB. Tessera's adaptive granularity
(§14) can bound partition size, which turns that into a configurable cap. Partitions are independent, so they can
also run in parallel, trading memory for time.

## 4. Classifying migrations by locality

Whether a step can run partition by partition depends on what the migrator does, so the design classifies
migrators. A migrator **declares** its class; one that does not is treated as the most demanding (L3), which the
out-of-core path refuses (§5.4), so an undeclared migrator can never silently produce a wrong model.

| Class | The step… | Examples | How it runs |
|---|---|---|---|
| **L0 · local** | reads and writes only the partition it is given | renamed class or feature, changed attribute type, added or removed feature, enum literal mapping, default values | one partition at a time (§5.1) |
| **L1 · reads beyond** | writes only its own partition, but reads objects in others | a new attribute computed from a referenced object's values; a check against a referenced object | one partition at a time, in a pass of its own, reading other partitions at the step's source version through a bounded neighbour reader, Tessera-backed or LRU (§5.4); on load, from the partitions' originals (§6.2) |
| **L2 · re-partitions** | changes which partition an object belongs to | a fragmenting reference renamed, added or removed; an object moved under a different parent; containment restructured | a pass of its own: plan the moves, copy every partition, then re-home through Tessera (§5.3); on load, run by the driver at install (§6.2) |
| **L3 · global** | creates, merges or splits objects across partitions, or derives values from the whole model | merging duplicate objects from different partitions; a value aggregated over the whole model | not out-of-core in this design, by the driver or on load; runs full-DOM within the heap, or is redesigned as L1/L2 steps (§5.4) |

Each step of a chain runs at its own class: the driver groups the chain into passes (§5.2), each L1 step starting
one and each L2 step being one, so a single L1 step does not make the whole chain L1. A chain of L0 steps is the
common case: one pass, and the bounded-memory guarantee outright. The partitioned migration guide shows a chain of
every class run both ways
([How each locality runs](EModel-Partitioned-Migration.md#how-each-locality-runs)).

A migrator declares its class with an annotation on its class, `@MigrationLocality` (in
`com.humanfactor.emf.emodel.upgrade.copier`, since 1.1.0), which the driver reads; `IMigrator` is unchanged (§12).
The `new-migrator` scaffolding writes the declaration: L0 when every scenario's generated copier is local (the
plain name-matching skeleton is), otherwise none, with a note asking the developer to declare it.

## 5. Engine design

### 5.1 A partition-scoped copier

The copier's map is the reason memory grows with the model, so the out-of-core path gives each partition its own
copier, discarded when the partition is written. Within the partition everything works as today: `copy`,
`copyReferences` and `copyXMIIDs` see a complete tree, and the step's `finalize` hook runs per partition.

Everything that leaves the partition needs new handling, and the first requirement is that the copier **never
resolves a proxy**. `VersionCopier` builds on `EcoreUtil.Copier`, which by default resolves proxies as it reads
features. In a partitioned model that is exactly the wrong behaviour, in two places:

- **Containment.** A fragmenting containment list holds its children as proxies to their own partitions.
  `Copier.copy` walks containment through `eGet`, which resolves, so copying a partition would load every partition
  beneath it, and theirs, until the whole subtree was resident. The out-of-core copier reads fragmenting
  containment **without resolving** (`eGet(reference, false)`, or the list's basic view), and gives the copy a
  proxy child in place of each proxy child it finds.
- **Cross-references.** `Copier.copyReference` reads through `eGet(reference, resolveProxies)`, and
  `resolveProxies` is `true` unless the copier is constructed otherwise. The out-of-core copier is constructed with
  `resolveProxies = false`, so a reference into another partition is read as the proxy it is.

Then each proxy must be **translated**. In the source partition a proxy is an object of the *old* version's class
with an `eProxyURI`. Left to itself, `copyReference` finds no copy for it in the map and, with
`useOriginalReferences` on, keeps the old proxy object. Saved, that writes the right URI, but the reference now
holds an object of the old version's class, and XMI may record that class's type, and with it the old nsURI, in the
`href`. The out-of-core copier instead creates a proxy of the *corresponding* class in the next version, found by
the same name matching the copier uses for real objects (`getMatchingTargetEClass`), with the same `eProxyURI`.
Translation needs only the proxy's class and URI, never the target partition.

This is engine work, not configuration: a variant of `VersionCopier` (or a mode of it) that keeps a per-partition
map, never resolves, and translates proxies, used only by the out-of-core path, so the full-DOM path is unchanged.
A test that fails if copying a partition loads any other partition (counting the `ResourceSet`'s resources) guards
the first requirement.

### 5.2 The partitioned driver

A driver alongside `BatchUpgrader` runs a partitioned model:

1. **Enumerate** the partitions from Tessera's manifest, or the partition directory for a local model.
2. **Detect** each partition's version with the evolution's content handlers. A model whose partitions disagree
   is mixed-version (§6.2); the driver migrates each from its own version.
3. **Guard** each partition with `ResourceBudget` (per partition, not per model), refusing or warning as today.
4. **Migrate** each partition through the version chain with the partition-scoped copier, in its own
   `ResourceSet`, and **write** it to a staging base, then drop it.
5. **Commit** with `ManifestCommit` (§6.1), or abort and drop the staged files.

The chain runs in **passes**. A pass takes every partition through a run of consecutive steps, so a partition is
read and written once per pass, not once per step. An L1 step starts a new pass: it reads other partitions at its
own source version, and only a finished previous pass leaves them there. A chain of L0 steps is one pass, and so is
an L1 step followed by L0 steps (the spike's chain, §10.1).

It reuses `BatchUpgrader`'s operational options per partition: `dryRun`, `resume` (skip partitions already
staged), `deadLetterDir`, `abortOnFailure`, the audit and manifest files, and the `Monitor` for cancellation
between partitions. The `MigrationMetrics` and `--measure-heap` reporting extend to a per-partition peak and the
run's overall peak, which is the number the acceptance test checks.

### 5.3 Steps that move objects between partitions (L2)

When a step changes partition membership, the URIs of the moved objects change, and every reference to them must
be rewritten. Two designs:

- **Plan, then migrate (recommended).** A planning pass streams the partitions' containment structure, without
  copying anything, and computes, for each object whose partition changes, its new fragment root. The result is a
  map from object ID to new partition ID, small compared with the model. The migration pass then writes each
  object into its new partition and writes every outgoing proxy with the target's *new* partition. Partitions that
  point at a moved object are found through Tessera's reverse-reference index (§9.4), so only they need
  rewriting.
- **Migrate, then let Tessera re-home.** Migrate partition by partition as if nothing moved, then open the result
  with Tessera and let its maintenance and move semantics (§6, §9.4) re-home objects and rewrite proxies. This
  reuses Tessera's code, but its maintenance is driven by change notifications on a loaded model, and a
  restructure that touches many partitions loads many of them.

**Built (1.3.0): the second design, bounded.** A step says which objects move where (`MovePlanner`) at its source
version, partition by partition; the pass copies every partition in place; then the driver opens the staged model
with a Tessera `DefaultPartitionManager` and moves each object under its new parent, in operations that close, and
saves, before the partitions they changed fill the resident budget. Tessera's save does the rest: it writes the
changed partitions, finds the referrers of every moved object through the reverse-reference index and rewrites
their links, and keeps its catalog and indexes in step, which are then published with the partitions. The index
names only the links on disk at Tessera's last save, not those an earlier step of the run made, so the copy phase
also notes, in each staged partition, the links into what the moves take, and the move phase holds those
partitions resident until the save, which rewrites them as well (2.0). This takes
the second design's reuse of Tessera's move semantics without its cost: only the partitions a move touches, and
their referrers, are loaded, a few at a time. The first design would have meant reimplementing what Tessera's
save already does. What the planning pass needs from the plan phase, beyond the moves, is small: the model's root
partitions, to attach, and, for a moved object that roots a partition, what holds it, since a partition loaded
before its parent does not know its container. Guide:
[An L2 step says what it moves](EModel-Partitioned-Migration.md#an-l2-step-says-what-it-moves-moveplanner).

A renamed fragmenting reference is the simplest L2 case: membership is unchanged, only the annotation moves to the
new feature, and the step is effectively L0 provided the new version's `.ecore` carries the annotation (§7).

### 5.4 Steps that read beyond their partition (L1) or are global (L3)

An L1 step runs the partition-scoped copier as usual, and reads other partitions through a separate, read-only
reader that holds a bounded number of them, least recently used first out. The step must only *read* other
partitions; writing them would need the L2 machinery. The cost is time: with a small budget, nearly every read into
another partition is a load (§10.1).

The reader is Tessera's `PartitionManager` with LRU eviction installed, as this design proposed, and since
Tessera 1.1.2 that is what the spike's driver uses. Before that it could not be. The spike found that in Tessera
1.1.0 its memory grew over a pass: eviction unloads a partition, which turns its objects into proxies without
emptying their containment lists, and the manager's registry, and the loaded parent's containment list, kept the
root of every partition it had loaded. A pass that read into every partition ended up holding the model as proxies.
Tessera 1.1.1 fixed it (an evicted root is replaced by an empty proxy in both places), and with 1.1.2 the manager
needs no more memory than a plain LRU resource set that drops evicted partitions, the spike's earlier workaround
(§10.1).

L3 steps are out of scope for the out-of-core path. The driver refuses a chain that contains one, naming the step,
and the model can still be migrated full-DOM if it fits the heap. A step that is L3 only because it aggregates
over the model can often be split: an index-building pass, then an L1 step that reads the index.

## 6. Two execution modes

### 6.1 Offline bulk migration

The driver (§5.2) writes every migrated partition to a staging location beside the model, then makes the whole
new version visible with one manifest compare-and-set (`ManifestCommit`, or `LocalManifestCommit` on a local file
system). Until the commit, readers see version *n*; after it, version *n+k*; never a mixture.

- **Rollback** is free before the commit (drop the staged files) and, after it, a commit of the previous manifest,
  as long as the old partitions are kept.
- **Resume** after a crash skips partitions already staged, since each partition's migration is idempotent.
- **Validation** runs on the staged model before the commit, through Tessera's budget-aware traversal.

This is the mode to build first: it needs no change to how applications load models.

### 6.2 Upgrade on load, partition by partition

Cambium already upgrades on load at the level of a single resource: `UpgradingResourceSet` installs an
`UpgradingURIConverter`, which hands the loader an upgraded stream from
`EModelEvolutionModelUpgrader.upgradeModel(InputStream, …)`. Tessera loads each partition as its own resource, so
composing the two (Tessera's URI handling and store, with Cambium's upgrading converter in front of it) upgrades
each partition as it is first touched. There is no big-bang migration; a model converges as it is used, and a
background job can drain the rest.

This mode has costs the offline mode does not:

- **Mixed versions at rest.** Until drained, the model on disk holds partitions at several versions. In memory
  everything is the latest version; the proxies between them are fine, because their URIs do not depend on the
  version.
- **L0 only, as built (1.3.0).** A step that moves objects between partitions cannot run while partitions load
  one at a time. Nor, safely, can one that reads them (L1): it needs the partitions it reads at its own source
  version, and once the application has saved one past it, that version is gone. Keeping the old copies aside
  would make L1 possible, at the price of a second store to keep consistent. 1.3.0 runs L0 steps on load and
  refuses a chain that still holds an L1 step, naming it; the driver migrates the model past it first.
- **L1 and L2 on load, as built (2.0).** The second store is the originals: before a partition is first
  overwritten or deleted while the chain holds an L1 step, the URI handler in front of Tessera's copies it to
  `.cambium/originals/` beside `partitions/`, through the same handlers, so into the model's store if it has one
  (2.1.0; 2.0.0 kept them on the local disk), unless it is at the target already. An L1 step's `neighbour` then reads, through
  an LRU reader per source version, each partition's original, migrated in partition scope to the step's source
  version if it is older; an L1 step on that way reads through the reader of its own source version, so the
  recursion ends at the oldest version. The originals are a snapshot of the model before the upgrade, which is
  what the driver reads too. The drain that completes the model deletes them. L2 steps still can't run one
  partition at a time; `install` runs the driver to the target of the last one, before the manager loads
  anything, and leaves the steps after it to on load.
- **Write-back.** An upgraded partition is saved at the new version the next time it is saved, or by the drain job;
  reads alone do not rewrite it. Progress must be reportable: how many partitions remain at which versions.

| | Offline bulk | On load |
|---|---|---|
| When the model is at the new version | at the commit | gradually, then after the drain job |
| Downtime or exclusive access | yes, or a frozen snapshot | no |
| Step classes | L0, L1, L2 | L0, L1 |
| Rollback | drop the staging files, or commit the old manifest | per partition, from backups |
| Build first | **yes** | after offline bulk works |

## 7. Requirements on models and tooling

- **Stable IDs.** Every object referenced across a partition boundary carries a stable, unique ID, preserved by
  every migration step. `copyXMIIDs` already preserves XMI IDs; the out-of-core path must also check that each
  partition root and each cross-referenced object *has* one, and fail naming the object if not.
- **`containmentProxies="true"`** in the genmodel of **every** version that is partitioned, old and new. Without
  it, generated fragmenting lists cannot hold a child stored in another partition. `add-version --generated` and
  `freeze-and-bump` should write it when the source genmodel has it, and ModelForge generates the resolving list
  variant from it.
- **The fragmenting annotation survives versioning.** Each version's `.ecore` must carry
  `http://humanfactor.com/emf/partitioning` on the same features (or on their renamed successors).
  Cambium's version snapshots copy the `.ecore`, annotations included; a check should confirm that consecutive
  versions agree on which features fragment, or that the step between them is declared L2.
- **One nsURI per version**, as today, so each partition's version is detectable.

## 8. Consistency, failure and concurrency

- **Atomicity** comes from Tessera's manifest commit (§6.1): no reader sees a partial migration. In Tessera 1.1.0,
  though, `ManifestCommit` (`LocalManifestCommit`, `S3ManifestCommit`) is a store of its own, content-addressed
  objects plus a manifest, and the `PartitionManager`'s default layout (`partitions/<id>.xmi`) does not read
  through it. A model in that layout is published by swapping the staged `partitions/` directory in: two renames,
  with a window between them that a crash-recovery step must close. The spike does both (§10.1), and its driver
  closes the window: a run that died between the renames is rolled back, one that died after them is completed,
  and every run recovers first (§10.2, tested by halting a forked process at each point).
- **Crash safety**: staged partitions are never visible; a resumed run skips completed partitions; a run that
  cannot finish aborts without touching version *n*.
- **Live models**: Tessera offers per-partition locking and optimistic compare-and-set (§10). An offline migration
  needs the model frozen, or migrates a snapshot and commits only if the manifest has not moved since (the
  compare-and-set fails, and the run is redone on the newer manifest). §10.2 tests the losing commit: it publishes
  nothing and keeps its staged work. Publishing that work again on top of the newer manifest is right only if the
  other writer changed none of the partitions the run migrated; otherwise the run must be redone. On-load upgrade
  (§6.2) works on live models by construction.
- **Cross-partition invariants**: references with an `eOpposite` that cross partitions, and model-wide
  validation constraints, are checked after migration with a budget-aware traversal. The spike's
  partition-by-partition oracle (§10.2) is a first one: it checks opposites, dangling links and values copied
  across partitions, holding one partition at a time. Both ends of a
  cross-partition opposite are stored, each in its own partition's file (EMF writes both, as `href`s), so each
  partition's migration carries its own end. They stay consistent as long as a step changes each end from that
  end's own data; a step that changes one end from the other's is L1 at least.

## 9. Packaging and dependencies

- **An optional module.** The out-of-core path lives in its own module, `emodel-partitioning`, that depends on
  Tessera and on `emodel`. The core engine gained only the extension points it needs, and no dependency on
  Tessera: the copier's partition-scoped mode (`VersionCopier.enterPartitionScope`), the locality declaration
  (`@MigrationLocality`) and the `NeighbourReader` an L1 step reads through.
- **Licensing**: both projects are EPL-2.0.
- **Where Tessera is published.** Since 1.1.0 Tessera is on Maven Central, as `com.humanfactor.emf:partitioning`,
  so the module resolves it like every other Cambium dependency, with no registry or token. (1.0.0 was only in the
  repository's GitHub Packages registry, which needs a `read:packages` token even to read.) The module depends on
  `partitioning:1.1.2` (the root POM's `tessera.version`), the first release with the eviction and file-naming
  fixes the spike led to (§12).
- **Store backends**: by loading and saving through Tessera's `ResourceSet` and URI handling, the driver works for
  any store Tessera supports (§13), not only local files.

## 10. Verification

1. **Spike, before anything is built.** *Done*: §10.1. Partition a model with Tessera, migrate it partition by
   partition with a prototype of §5.1, and measure peak heap against the full-DOM migration of the same model.
   This tests §3's claim that peak memory follows the largest partition, and shows whether proxy translation
   (§5.1) is enough to keep old nsURIs out of the result.
2. **The PR-6 acceptance test**: a generated model an order of magnitude larger than fits in the test heap
   upgrades within a fixed `-Xmx`, with the peak reported.
3. **Corpus harness**: partitioned variants of the existing fixtures, migrated out-of-core and compared with the
   full-DOM result, partition by partition after re-assembly. The two must be equal.
4. **Negative tests**: an undeclared or L3 step is refused; a step that moves objects without being declared L2 is
   detected (an object whose computed partition changed); a missing ID or a non-resolving fragmenting list fails
   with a message naming the object or feature.

### 10.1 The P0 spike

The spike is test code in the `test` module (package `com.humanfactor.emf.emodel.outofcore`, run by
`mvn -pl test test`); `emodel` is unchanged. It runs on Tessera's own workload model rather than the Library
corpus. Tessera's generator builds models of any size, and the corpus has no fragmenting reference.

**The model and the chain.** Three versions of ExtLibrary, Tessera's workload metamodel, with Cambium nsURIs
(`http://www.humanfactor.com/ExtLibrary/<version>`):

| Step | Change | Locality |
|---|---|---|
| 1.0.0 → 1.1.0 | new `Loan.bookTitle`, the lent book's title; the book is in another partition one time in five | L1 |
| 1.1.0 → 2.0.0 | `Book.pages` renamed `pageCount`; new `Loan.durationDays`, from the loan's own dates | L0 |

Tessera's generator reads its metamodel from `/extlibrary.ecore` on the classpath. The test classpath's copy is
ExtLibrary 1.0.0, which comes first, so Tessera generates instances of Cambium's schema. A model of *n* branch
libraries has about 89 *n* objects in *n* + 1 partitions: the root library and one per branch, fragmenting on
`Library.branches`.

**What was built.**

- A **partition-scoped mode** of a `NameMatchingVersionCopier` subclass (§5.1): overrides of `copy`,
  `copyContainment` and `copyReference`, and a per-object hook for the step's own work. The steps are ordinary
  `CopierMigrator`s, found by the usual classpath scan and run through `CopierMigrator`'s unchanged `prepare`,
  `upgrade` and `finalize`. Only the copier differs.
- A **driver** (§5.2) that runs the chain in passes, migrates each partition in its own `ResourceSet`, stages it in
  a work directory with a journal, and publishes all partitions at once, either by swapping `partitions/` or
  through a Tessera `LocalManifestCommit`.
- A **locality annotation** (§4), read by the driver, which refuses undeclared, L2 and L3 steps.
- Two **neighbour readers** for the L1 step (§5.4): Tessera's `PartitionManager` with LRU eviction, the default,
  and a plain LRU resource set, the baseline (and, before Tessera 1.1.1, the workaround).

**Correctness.** On a 12-branch model (1,089 objects), all checked:

- The out-of-core result equals the stock full-DOM engine's result on the same files, object by object. The
  comparison is a dump of every object's ID, class, attribute values and referenced IDs.
- Every cross-partition `href` is written byte for byte as before, including each branch's `href` to its parent.
- No file names an old nsURI.
- Loaded whole, every proxy resolves, IDs are unique and every `eOpposite` agrees.
- Tessera opens the migrated model with its sidecars unchanged; they hold only IDs.
- Copying a partition never loads another: each partition's `ResourceSet` ends holding one resource.
- A failed run leaves the model byte-identical; a resumed run skips the partitions already staged and gives the
  same model.

A mutation that drops proxies from reference lists fails the checks.

**Memory.** The smallest `-Xmx` (serial GC) at which each run completed, and the time at that heap:

| Branches | Objects | Files | Root partition | Out-of-core, LRU reader | Out-of-core, Tessera 1.1.0 reader | Out-of-core, Tessera 1.1.2 reader | Full-DOM | Root partition alone |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 250 | 22,271 | 5 MB | 163 KB | ≤ 12 MB · 3 s | 14 MB · 8 s | ≤ 12 MB · 5 s | 32 MB · 3 s | ≤ 12 MB |
| 500 | 44,521 | 9 MB | 324 KB | ≤ 12 MB · 5 s | 48 MB · 7 s | ≤ 12 MB · 8 s | 48 MB · 5 s | ≤ 12 MB |
| 1,000 | 89,021 | 17 MB | 647 KB | ≤ 12 MB · 8 s | 40 MB · 15 s | ≤ 12 MB · 18 s | 96 MB · 7 s | ≤ 12 MB |
| 2,000 | 178,021 | 33 MB | 1.3 MB | 16 MB · 12 s | 96 MB · 13 s | 20 MB · 12 s | 192 MB · 10 s | 16 MB |
| 4,000 | 356,021 | 66 MB | 2.6 MB | 28 MB · 19 s | 128 MB · 63 s | 28 MB | 384 MB · 16 s | 24 MB |

(12 MB was the smallest heap tried. Near its threshold a run can fail one step above it, so the two readers were
compared again on 1.1.2 with repeated runs at 2,000 and 4,000 branches: the figures above held in every run. The
Tessera reader, the spike's default since 1.1.2, needs at most one 4 MB step more than the plain LRU reader, for
the manager's per-partition bookkeeping.)

- **§3's claim holds:** out-of-core memory follows the largest partition, not the model. The out-of-core column
  tracks the last one, which migrates only the root partition, and at 4,000 branches it is a fourteenth of
  full-DOM's, with either reader.
- **But the largest partition grew with the model.** Tessera's generator puts 20 system-wide writers in the root
  and gives them a fifth of all books. `Book.author` has the opposite `Writer.books`, and EMF stores both ends, so
  the root holds an `href` to every one of those books. Any object that many partitions reference through an
  `eOpposite` is such a hub (§12).
- **The L1 step costs time, not memory.** With a budget of four partitions, nearly every read into another
  partition was a load: 19,601 loads at 4,000 branches. That is the main reason out-of-core is slower than
  full-DOM. An L1 step that only needs values could instead read a small index built by an earlier pass (§5.4).
- **Tessera 1.1.0's `PartitionManager` was not a bounded reader** (§5.4). Its column grew with the model, and its
  minimum heap was not even monotonic, because what it retained depended on which partitions a run happened to
  touch. Tessera 1.1.1 fixed it: on 1.1.2 the manager needs what the plain LRU reader needs.
- **Tessera's partition file names are case-sensitive, and EMF's UUIDs often differ only in case.** Tessera
  names each partition's file after its root's id, and consecutive time-based UUIDs share all but a digit or two,
  which base64 may spell `A` and `a` (43% of 45,000 UUIDs generated in a row had such a twin). On a
  case-insensitive file system, Windows or macOS by default, two such partitions are one file and the second
  overwrites the first. The spike's Windows CI hit it as a missing object. Tessera 1.1.2 names files case-safely
  (`A` as `~a`; its ADR 0010), so the spike's interim workaround, regenerating until no two ids collided, is gone.
- `OutOfCoreHeapTest` runs in the default build: 500 branches and a 24 MB heap, in forked JVMs. Out-of-core must
  complete and full-DOM must run out of memory: a margin of about two either way.

**Findings that change this design:** §5.2 (passes), §5.4 (the reader), §8 (Tessera's commit and
`eOpposite`s), and the answers recorded in §12.

**Not covered by P0:**

- generated (non-dynamic) models;
- L2 steps;
- mixed-version models, which the driver refuses;
- upgrade on load;
- per-partition `ResourceBudget`, dry run, dead-letter and audit files;
- cancellation;
- crash recovery between the two renames of a directory swap;
- parallel partitions.

Version detection peeks at each file's namespace declarations, where the real driver would use the evolution's
content handlers.

§10.2 has since covered the crash between the two renames, a chain of two passes, and a cross-partition
reference typed by a superclass.

### 10.2 Testing and documenting beyond the spike

The spike (§10.1) settled what it set out to: memory follows the largest partition, and proxy translation keeps
old nsURIs out. It also shows where testing pays: it found three Tessera bugs, all in paths no test had exercised
(eviction under a resident root, an already-unloaded partition, case-insensitive file systems). This section plans
the rest of the testing and the documentation, by what it needs.

**What the spike leaves open.**

- **It is test code.** `emodel` has no partition-scoped copier and no driver; there is nothing for a user to call,
  so nothing yet for user documentation to describe (§11, P1). *Done in 1.1.0*: the `emodel-partitioning`
  module.
- **One metamodel, one shape.** ExtLibrary is dynamic, with one fragmenting reference and a two-step chain
  (L1, then L0). Generated models, several packages, FeatureMaps, references typed by a superclass (the
  `xsi:type`-on-`href` case of §12, so far shown only by a one-off EMF experiment), a chain whose L1 step is not
  first (two passes, which `planPasses` plans but no test executes), mixed versions (refused) and L2 are untested.
- **One store.** Tessera's local directory layout. Its object store (`S3PartitionStore`, testable with Tessera's
  `InMemoryS3Api`) and `ManifestCommit` against a concurrent writer are not exercised.
- **Failure is simulated.** An injected exception stands in for a crash; a killed process, a crash between the two
  renames of a directory swap (§8), a full disk and a corrupt partition are not tested.
- **The oracle needs the whole model.** Equivalence is checked against the full-DOM engine on the same files, so
  only for models that fit the test heap: not for the models out-of-core exists for.

**Tests that need nothing but test code.** *Done*, alongside the spike. The chain gained a version, 2.1.0, whose
step is L1 again (a book's new `authorName` is its author's name, and system-wide authors live in the root
partition), so 1.0.0 → 2.1.0 runs in two passes. And 2.0.0 gained `Book.recommendedBy`, typed by the abstract
`Person`, which tests set to borrowers in other partitions.

1. **A scheduled large-model workflow**: [*Large models*](https://github.com/sdybiec/Cambium/actions/workflows/large-models.yml)
   (`.github/workflows/large-models.yml`), weekly and by hand, on Linux, Windows and macOS. It runs the
   out-of-core tests, then `OutOfCoreHeapSweep` at 4,000 and 10,000 branches: for each of the out-of-core
   migration with either reader, the full-DOM migration and the oracle (item 2) checking the out-of-core result,
   a binary search over a ladder of heap sizes, each step repeated, for the smallest that completes. Each run's
   summary has the table, and the oracle checks the result at a scale where the full-DOM comparison is the thing
   that does not fit. A second job runs the out-of-core tests against Tessera's newest release on Maven Central
   (the `tessera.version` property), not the pinned one. A first sweep, run by hand on Linux (4 processors, one run per step,
   1.0.0 → 2.0.0, 4,000 branches), found the out-of-core migration needed 32 MB with Tessera's reader and 28 MB
   with the LRU one, the full-DOM migration 320 MB (the ladder now has a step between §10.1's 256 and 384 MB), and
   the oracle 24 MB to check the 356,021-object result: no problems, and the fingerprint unchanged but for the
   chain's own changes. The search took about nine minutes.

    The workflow's first run ([46572924310](https://github.com/sdybiec/Cambium/actions/runs/46572924310),
    1.0.0 → 2.0.0, Java 21, two runs per step) gave the smallest `-Xmx` (serial GC) at which each completed, and
    the time of the last run. The oracle found no problems on any of them.

    | Branches | Objects | Files | Largest partition | Runner | Out-of-core, Tessera reader | Out-of-core, LRU reader | Full-DOM | Oracle |
    |---:|---:|---:|---:|---|---:|---:|---:|---:|
    | 4,000 | 356,021 | 58–59 MB | 2.7 MB | Linux, 4 CPUs | 28 MB · 18 s | 28 MB · 15 s | 320 MB · 17 s | 24 MB · 9 s |
    | | | | 2.8 MB | macOS (arm64), 3 CPUs | 28 MB · 26 s | 28 MB · 22 s | 320 MB · 16 s | 20 MB · 12 s |
    | | | | 2.9 MB | Windows, 4 CPUs | 28 MB · 26 s | 28 MB · 24 s | 320 MB · 19 s | 24 MB · 16 s |
    | 10,000 | 890,021 | 144–146 MB | 6.6 MB | Linux | 80 MB · 45 s | 56 MB · 32 s | 896 MB · 55 s | 48 MB · 17 s |
    | | | | 6.9 MB | macOS | 64 MB · 49 s | 56 MB · 43 s | 896 MB · 34 s | 48 MB · 31 s |
    | | | | 6.9 MB | Windows | 80 MB · 60 s | 56 MB · 50 s | 768 MB · 80 s | 48 MB · 36 s |

    Two and a half times the model took the full-DOM migration's heap up about 2.8 times, and the out-of-core
    migration's with the LRU reader 2 times: from about 11 times less than full-DOM to 11 to 16 times less. The
    out-of-core heap still grows, with the largest partition, the root, which holds the system-wide writers (2.7
    to 6.6 MB); a model that keeps its root small would keep it flatter. Tessera's reader needed more than the LRU
    one at 10,000 branches, and was slower everywhere. Out-of-core is not always faster: on macOS's disk the
    full-DOM migration was. The three systems agree to within a step of the ladder (Windows' 768 MB full-DOM,
    macOS's 64 MB Tessera reader), which is run-to-run noise, and the case-insensitive file systems of macOS and
    Windows changed nothing. The whole sweep took 35 minutes on Linux, 40 on macOS and 59 on Windows.

2. **Oracles for models that do not fit.** `PartitionOracle` reads each partition alone, twice. The first pass
   adds each object to a fingerprint (counts per class, and order-independent checksums of every attribute value
   and every link, keyed by object ID), checks the links inside the partition, and spills each link that leaves it
   to a file for its target partition. The second pass reads each partition with the links that arrive there and
   checks them: the target exists, is at the version the `href`'s proxy names, has a conforming class, and points
   back through the `eOpposite` (or, for a partition root, its container); and a value an L1 step copied across
   (a loan's `bookTitle`, a book's `authorName`) equals the one at the other end. Its memory is one partition and
   its links: `OutOfCoreHeapTest` runs it in the 24 MB heap the full-DOM migration fails in. `PartitionOracleTest`
   breaks a migrated model in five ways, one file edited as text, and the oracle names each. The **metamorphic
   check**, `OutOfCoreMetamorphicTest`, partitions one model three ways, whole, per branch, and per branch and per
   loan (157 partitions), migrates each, and gets the same fingerprint every time.
3. **The cases that need no product code.** `OutOfCoreShapeTest` runs the two-pass chain over seven generated
   shapes: the default; no cross-partition references; every reference crossing; one writer in the root writing
   every book (a hub: the oracle finds the root the partition with the most outgoing links); a hot head (skew 4);
   one branch; and 60 tiny branches. Each is compared with the full-DOM engine and checked by the oracle, and its
   fingerprint, less what the chain changes, is the same before and after. A cross-partition reference typed by a
   superclass (`OutOfCoreMigrationTest`) keeps its `href` and `xsi:type` byte for byte, and no file names the
   old version.
4. **Real failure** (`OutOfCoreFailureTest`). A forked migration is stopped after a random partition and killed
   (`destroyForcibly`: no `finally` runs); the model is unchanged, and a resumed run skips exactly the partitions
   already staged and gives the full-DOM engine's model. Killed with no pause, perhaps mid-write, it resumes to the
   same model. Halted (`Runtime.halt`) between the swap's renames, the model is not there to read; recovery puts
   it back byte for byte, and resuming only publishes. Halted after them, recovery finishes the swap. A
   partition truncated half way fails the run with an error naming the file, and changes nothing. Publishing
   through Tessera's `S3ManifestCommit` on its `InMemoryS3Api` gives the same bytes as the directory swap; a
   concurrent commit that wins the manifest's compare-and-set leaves the losing run publishing nothing.

What this found:

- **A driver bug that hid the model.** A run on a model already at its target planned no passes and "published"
  the live `partitions/` directory as its own staging: the swap moved it aside to `partitions.previous`, then
  failed, leaving nothing at `partitions/` and nothing to put it back. Writing the test of a second run after a
  completed swap found it. The driver now does nothing, and clears stale work, when there is nothing to migrate.
- **A torn journal line**, found by reasoning about the kill tests rather than seen in a run. A run killed while
  appending to its journal can leave a partial last line, which the next append would run into. On resume the
  driver now keeps only entries whose staged file exists, and rewrites the journal from them.
- **A partition root under a containment without an `eOpposite` does not know its container.** Its file names
  no parent (Tessera's per-loan partitions under `Library.loans`), so there is nothing for the copier to carry
  (§5.1), and a check can only require the parent's side of the link. The oracle's first version required both.
- **Loading a large single XMI file is quadratic unless IDREF resolution is deferred.** EMF resolves each
  reference to an object the file has not yet defined by scanning the resource: generating the test models
  through one file took 94 s for 1,000 branches, and 2 s with `XMLResource.OPTION_DEFER_IDREF_RESOLUTION`. A
  model partitioned from one existing file needs the option.

Not done here: a full disk, and a store that fails part way through a commit.

**Tests that come with P1** (the real module, §11). The spike's tests moved onto the module in 1.1.0, with the
spike's copies of the copier, driver, readers and oracle deleted, and `OutOfCoreDriverTest` added:

5. **One suite, two engines.** The corpus fixtures and the generated workloads run through the full-DOM engine
   and the partitioned driver, with the results compared (§10, items 2 and 3); the spike's tests become that
   suite's first members. Partitioned variants of the Library corpus need a fragmenting reference in one of its
   versions and the step declared L0, or a new partitioned example (below).
6. **Generated models**: a `containmentProxies` genmodel generated with ModelForge, so fragmenting lists are the
   generated `.Resolving` kind (§12, *Copying without resolving*).
7. **The negative tests of §10, item 4**, against the real locality declaration. *Done* (`OutOfCoreDriverTest`):
   L2, L3 and undeclared steps are refused, naming the step; a model at two versions is refused; a partition root
   without an ID, and a step that drops an object's ID, fail naming the partition and the object; and every
   refusal leaves the model byte for byte as it was. With them, the driver's options: the size budget,
   cancellation and resume, dry run, and a staged model that fails verification, which is not published. A step
   that moves objects without declaring L2 is detected: a partition whose child partitions change (a dropped
   child would be orphaned), a child partition under a reference the metamodel does not mark as fragmenting or a
   real object under one it does, and, in the verifier, an ID in two partitions.

Item 5, partly: *the Library corpus, partitioned* (`LibraryPartitionedUpgradeTest`, in the dynamic example).
Partitioned on `Library.writers`, every corpus step is L0 except 1.0.0 → 1.1.0, whose writer de-duplication is
global (L3) and is refused, so the corpus runs out-of-core over 0.5.0 → 1.0.0 and, from a full-DOM 1.1.0, over the
seven steps to 2.4.0 in one pass, each equal, object by object, to the full-DOM result. Classifying the corpus's
`finalize` hooks (§12) found one that needed changing: 2.3.0 → 2.4.0 resolved each book's author, a writer in
another partition, and copied books after the IDs were carried; it now uses `counterpart()` and carries theirs.
It also found a verifier bug: classes were compared by identity, which fails when a metamodel's referenced
package is loaded twice. The corpus's generated versions cannot be partitioned: their genmodels lack
`containmentProxies`.

Item 6, *generated models*: *done*, in `examples/library-partitioned-example`. ExtLibrary 1.0.0, 1.1.0 and 2.0.0
are generated by ModelForge at build time from genmodels with `containmentProxies="true"`, so `Library.branches`
is a generated `.Resolving` list (§12, *Copying without resolving*). Type-safe copiers migrate the model out-of-core,
equal object for object to full-DOM, with the L1 step reading books in other partitions through `neighbour`.

**Documentation.**

- **Now** (*done*): this page, as design and measured results, and a decision guide in [Large
  models](EModel-Large-Models.md#does-it-fit-full-dom-or-out-of-core): whether a model fits the heap (full-DOM
  needed about six times its XMI size, 384 MB for 66 MB, §10.1), what out-of-core needs instead (the largest
  partition, watching for hubs), and what L1 steps cost in time (19,601 partition loads at 4,000 branches).
  Generated numbers rather than hand-copied ones: the guide links the scheduled workflow, whose runs carry the
  current table.
- **With P1:**
  - *done in 1.1.0*: a user guide, [Migrating partitioned models](EModel-Partitioned-Migration.md): when to use
    it and how to size it; the requirements of §7 (stable IDs, `containmentProxies`, the fragmenting annotation in
    every version); declaring locality; running the driver, its publish modes and resume; troubleshooting (out of
    memory, hubs, slow L1 steps, partitions a Windows or macOS disk merged before Tessera 1.1.2);
  - *done in 1.1.0*: reference: the locality annotation and the driver's options in the Javadoc, and a Large models
    link;
  - *done in 1.1.0*: a worked example module, `examples/library-partitioned-example`, beside the dynamic and
    generated ones: generate, partition with Tessera, migrate, verify, built in CI, with a
    [walkthrough page](EModel-Partitioned-Example-Walkthrough.md);
  - *done in 1.1.0*: ExtLibrary in [Example provenance](EModel-Example-Provenance.md).
- **Provenance:** ExtLibrary comes from EMF's example (EPL-2.0), by way of Tessera; it belongs in
  [Example provenance](EModel-Example-Provenance.md) once it ships in an example rather than only in tests.

**Considerations.**

- **Documentation follows the product.** A user guide for test code would promise an API that P1 may change; until
  P1 the documentation is this design page and the Large models guidance.
- **CI time.** The build already takes about six and a half minutes on each of four jobs; anything at scale is
  scheduled. GitHub's standard hosted runners have at least 7 GB of memory (more for a public repository): enough
  for the full-DOM oracle at 10,000 branches, which by §10.1's figures needs about 1 GB.
- **Determinism.** EMF's UUIDs are time-based, so ids differ between runs; tests compare by id within one run
  (as the spike does) or by content across runs, never by id across runs. Generator seeds fix the content.
- **Tessera's version.** Cambium pins Tessera; a scheduled job against its newest release would catch a change
  before a pin bump does, and Tessera's own CI could build the spike as a consumer.

**Order.** First the test-only work above, items 1 to 4: cheap, and the kind that found the three Tessera bugs.
*Done*, and it found two driver bugs of its own. Then P1 with items 5 to 7, built test-first against the suite. Then the example module, its walkthrough and the
user guide, written against P1 as it ships.

## 11. Phased plan

| Phase | Delivers | Depends on |
|---|---|---|
| **P0 · spike** ✅ | measured peak heap; proxy translation confirmed (§10.1) | Tessera 1.1.2 |
| **P1 · L0 offline** ✅ 1.1.0 | partition-scoped copier, partitioned driver, manifest commit, locality declaration, the acceptance test | P0 |
| **P2 · L2** ✅ 1.3.0 | planning pass (`MovePlanner`), re-homing through Tessera and its reverse-reference index; sidecars published with the partitions (§5.3) | P1 |
| **P3 · on load** ✅ 1.3.0, L0; 2.0, L1 and L2 | `OnLoadUpgrade`: the stream upgrade in front of Tessera's loading; drain and status report. L1 steps read the partitions' originals; L2 steps run through the driver at install (§6.2) | P1 |
| **P4 · L1** ✅ 1.1.0 | read-beyond steps under an eviction budget | P1 |

P1 alone meets PR-6's acceptance for the common case, chains of local steps. P4 shipped with it: the spike had
built and tested L1 steps already, and the test chain has two. §10.2 plans the testing and the documentation
around these phases.

## 12. Open questions and risks

- **Declaring locality.** *Answered by P1*: an annotation, `@MigrationLocality`, read by the driver, so no
  interface migrators implement changed and 1.1.0 stays a minor release. Open: can the scaffolding infer L0
  reliably from a purely name-matching copier?
- **Proxy typing in XMI.** *Answered by P0*, and tested across partitions since (§10.2). EMF writes `xsi:type`
  on an `href` when the proxy's class is not the reference's declared type, naming the proxy's *own* class, and
  so its package. An untranslated proxy would therefore write the old version's nsURI into the new file; a
  translated one cannot. Translating the class is necessary and sufficient.
- **Copying without resolving.** *Answered by P0, for dynamic models, and by the partitioned example for
  generated ones.* Overrides of `copyContainment` (reading the list's `basicList()`) and `copyReference` (with
  `resolveProxies = false`, and only the `basic*` list operations on the copy) are enough: no separate copier, and
  generated `.Resolving` lists take the same calls.
- **References with opposites across partitions.** *Answered by P0* (§8): both ends are stored, one in each
  partition, and each partition's migration carries its own.
- **Partitions much larger than average, and hubs.** Peak memory follows the largest partition. Models with one huge
  partition gain little until Tessera's adaptive granularity (§14) splits it. P0 found a common way to get one: an
  object that many partitions reference through an `eOpposite` (a shared catalogue entry, say) holds an `href`
  back to every referrer, so its partition grows with the model. In Tessera's generated models the root does (§10.1).
- **Migrators' `finalize` hooks** today see the whole model. Each existing hook must be classified: if it only
  touches its own partition it is L0; otherwise it is L1 or L3.
- **Publishing Tessera on Maven Central.** *Done*: from 1.1.0 (§9).
- **Tessera's eviction kept evicted trees reachable** (§5.4). *Fixed* in Tessera 1.1.1, which also stopped
  `SAVE_THEN_EVICT` from saving an already-unloaded partition over its file.
- **Partition files colliding on case-insensitive file systems** (§10.1). Ids that differ only in case named the
  same file on Windows and macOS. *Fixed* in Tessera 1.1.2, with case-safe file names that still find a model's
  older, raw-named files.
- **Mixed versions at rest** (on-load mode) must be visible to operators and tooling, which today assume one version
  per instance.

## 13. Recommendation

Build the **offline bulk path for L0 steps first** (P0, then P1). It needs no change to how applications load
models, it reuses Tessera's atomic commit and Cambium's batch operations, and it meets PR-6's acceptance for the
migrations most lineages consist of. Treat L2, on-load upgrade and L1 as follow-ups, each scheduled when a real
model needs it, and keep L3 on the full-DOM path within its measured ceiling.
