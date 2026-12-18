# Upgrading to Cambium 2.0

Cambium 2.0 is a major release: a few changes are not compatible with 1.x. This page says, for each, whether it
affects you and what to change. Everything else in 2.0 is new, and changes nothing until you use it. The full list
is in the [changelog](https://github.com/sdybiec/Cambium/blob/main/CHANGELOG.md).

## In short

| If you… | Then |
|---|---|
| have an evolution with **one lineage** (one root package), as recommended | nothing changes in what the upgrader answers |
| have an evolution with **several lineages** | the upgrader answers per lineage now: read [The upgrader answers per lineage](#the-upgrader-answers-per-lineage) |
| extend **`CopierMigratorOrig`** | extend `CopierMigrator` instead: [Removed: `CopierMigratorOrig`](#removed-copiermigratororig) |
| call **`LoggingUtils`**, or `StandaloneProjectMapPlugin.getPlugin()` | log through SLF4J: [Removed: `LoggingUtils`](#removed-loggingutils) |
| use **`emodel-partitioning`** | it needs Tessera 2.1, and upgrade on load runs more steps: [Out-of-core](#out-of-core-emodel-partitioning) |
| consume Cambium as **OSGi bundles** | widen your imports of three packages: [OSGi package versions](#osgi-package-versions) |

Then update the version: `com.humanfactor.emf` artifacts at **2.0.0**, from Maven Central, or the 2.0 p2 update
site. Tessera, `com.humanfactor.emf:partitioning`, at **2.1.0** or later.

## The upgrader answers per lineage

An evolution can hold the versions of more than one root package: several **lineages**. In 1.x, an upgrader on
such an evolution logged a warning and answered as if there were one lineage: "the newest version" was the newest
of any of them, so a model of one lineage could be offered an upgrade to another's version.

In 2.0, `new EModelEvolutionModelUpgrader(evolution)` answers **per lineage** (`Lineages.PER_LINEAGE`):

- `needsUpgrade`, `classify`, the number of upgrades, and the default target of an upgrade, or of
  `UpgradingURIConverter`, use the newest version of the model's **own** lineage;
- an upgrade to a version of another lineage is refused;
- the questions about no model in particular, `getMostRecentContentType()`, `getMostRecentEModel()` and
  `getMostRecentVersionId()`, have no single answer, and throw `IllegalStateException`. Ask about a model instead:
  `getMostRecentContentType(String)`.

**Does it affect you?** Only with several lineages in one evolution. With one, every answer is as before.

**What to do:** nothing, if per-lineage answers are what you want; they usually are. Replace calls to the
model-less `getMostRecent…()` methods with the per-model ones. To keep 1.x's answers while you migrate, construct the
upgrader with `Lineages.WARN`:

```java
new EModelEvolutionModelUpgrader(evolution, EModelEvolutionModelUpgrader.Lineages.WARN);
```

`Lineages.REFUSE` refuses an evolution of several lineages outright, if you want to be sure you have one.

## Removed: `CopierMigratorOrig`

Deprecated in 1.3.0. It extended `MigratorImpl`, from the internal `impl` package, so code using it depended on
Cambium's internals. Extend `CopierMigrator` instead, and register it in `IMigrator.Registry`, as generated and
scanned migrators already are:

```java
public class LibraryMigratorV1_0_0 extends CopierMigrator {          // was: extends CopierMigratorOrig
    public LibraryMigratorV1_0_0() {
        super("http://www.example.com/Library/1.0.0", "http://www.example.com/Library/1.1.0");
    }

    @Override
    public VersionCopier createCopier(EModel targetEModel) {
        return new LibraryCopierV1_0_0(targetEModel);               // unchanged
    }
}
```

The copier is unchanged. A migrator wired by an evolution builder's `autoWireScannedMigrators`, or by an
`.evolution` file's `migratorClassName`, is registered for you.

## Removed: `LoggingUtils`

`com.humanfactor.emf.common.LoggingUtils`, and so its package, is gone: its methods took an Eclipse `Plugin`, which
tied every caller to `org.eclipse.core.runtime`. Cambium logs through SLF4J; log through it, or your own logging,
instead.

With it, `StandaloneProjectMapPlugin` lost its Eclipse `Implementation` and `getPlugin()`: `projectmap.standalone`
has no activator now, so it resolves and starts in any OSGi framework, not only Eclipse.

## Out-of-core (`emodel-partitioning`)

- **Tessera 2.1.** The module uses Tessera's `storedPartitions()`, new in 2.1.0; its bundle imports Tessera's
  packages at `[2.1,3)`. Maven brings 2.1.0 with the module; pin it at 2.1.0 or later if you pin Tessera yourself.
- **Upgrade on load runs L1 and L2 steps.** In 1.3.0, `OnLoadUpgrade.install` refused a chain with any step that was
  not L0. In 2.0:
  - an L1 step runs as each partition loads, reading the partitions it looks into as they were before the upgrade.
    While the chain holds one, the upgrade keeps a copy of each partition in `.cambium/originals/` until the drain
    completes: beside the model on disk; for a model in a store, on the local disk in 2.0.0, and in the store
    from 2.1.0;
  - for an L2 step, `install` runs the driver over the whole model, up to the last such step, **before the
    application loads anything**: install the upgrade before the manager loads a partition, and expect the first
    start of such a release to wait. It refuses a model in a store, or at two versions before the step.

  If you relied on `install` refusing these chains, check its new behaviour against your startup:
  [How each locality runs](EModel-Partitioned-Migration.md#how-each-locality-runs).
- **Upgrade on load lists partitions through the store**, with Tessera's `storedPartitions()`, so `status()`,
  `drain()` and `install`'s checks see a model kept in an object store. For a model in a store, `base` is a local
  directory for the upgrade's own state.

## OSGi package versions

Three packages had incompatible changes, and are at 2.0.0:

| Package | Why |
|---|---|
| `com.humanfactor.emf.emodel.upgrade` | the per-lineage default |
| `com.humanfactor.emf.emodel.upgrade.copier` | `CopierMigratorOrig` removed |
| `com.humanfactor.emf.util.projectmap.standalone.plugin` | `StandaloneProjectMapPlugin` changed |

A bundle importing them at `[1.x,2)` must widen its range to `[2.0,3)`. `com.humanfactor.emf.common` is gone. Every
other package stays within 1.x, at a minor version if it gained API.

## New in 2.0, nothing to change

These need nothing from you, but are worth knowing:

- **A run-time value-carry check:** `ValueCarryPolicy` (off by default) reports or refuses a value a step leaves
  behind without saying so ([On-Ramp](EModel-Developer-On-Ramp.md)).
- **Out-of-core in the Eclipse features and the p2 site**, with Tessera.
- **An L2 driver run rewrites links Tessera's index does not know of**, where it failed before.
- **Documentation for large models:** [Choosing a strategy](EModel-Large-Model-Strategy.md), the
  [runbook](EModel-Partitioned-Migration-Runbook.md), the [locality cookbook](EModel-Locality-Cookbook.md),
  [Testing a partitioned migration](EModel-Partitioned-Migration-Testing.md), and the
  [upgrade-on-load walkthrough](EModel-On-Load-Example-Walkthrough.md).
