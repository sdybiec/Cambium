# emodel-partitioning — out-of-core migration

Migrates a model partitioned by [Tessera](https://sdybiec.github.io/Tessera/) one partition at a
time, so peak memory follows the largest partition, not the whole model. New in 1.1.0. It is in
`com.humanfactor.emf.emodel.partitioning` and depends on [emodel](../emodel) and on Tessera
(`com.humanfactor.emf:partitioning`) 2.1 or later. Since 1.2.0 it is an OSGi bundle, `com.humanfactor.emf.emodel.partitioning`,
as well as a jar for Java SE. Since 2.0 it is also on the p2 update site, with Tessera, in the feature Cambium (Out-of-Core Migration).

- **`PartitionedMigrationDriver`** runs the version chain over a model in Tessera's directory layout:
  - detects the model's version and plans the chain in passes;
  - migrates each partition alone, with each step's copier in partition scope, and stages the result with a
    journal (resume, dry run, cancellation, a per-partition size budget);
  - for an L2 step (1.3.0), plans its moves partition by partition, then moves the objects through a Tessera
    `DefaultPartitionManager` on the staged model, which rewrites what refers to them;
  - verifies the staged model, then publishes it all at once.
- **`DirectorySwap`** publishes by swapping the staged `partitions/` directory in, with Tessera's sidecars when an
  L2 step changed them, and recovers a swap a dead process interrupted. `PartitionedMigrationDriver.manifestCommit` publishes through a Tessera `ManifestCommit`
  instead.
- **`PartitionVerifier`** checks a partitioned model one partition at a time: dangling links, versions, class
  conformance, opposites, and values copied across partitions (joins). It also computes a fingerprint that doesn't
  depend on where the partition boundaries fall.
- **`OnLoadUpgrade`** (1.3.0) upgrades each partition as Tessera's `DefaultPartitionManager` loads it, with a
  `drain()` that writes the partitions nobody touched and a `status()` of the versions on disk:
  - L0 and, since 2.0, L1 steps run as partitions load, an L1 step reading the others as they were before the
    upgrade, from copies kept with the model (in its store, if it has one);
  - for an L2 step, `install` runs the driver over the whole model, up to the last such step, before anything loads;
  - it finds a model's partitions through Tessera's `storedPartitions()`, so on disk or in an object store.
- **`ModelPartitioner`** partitions a model that is one XMI file into Tessera's layout. It gives every object an ID
  and partitions on the containments you name, or on those the metamodel marks.
- **`PartitionedUpgradeCli`** runs the driver from the command line, taking the evolution from the application's
  `BatchUpgradeConfigurer`. The `emodel:partitioned-upgrade` goal runs it from Maven.
- **`TesseraNeighbourReader`** and **`LruNeighbourReader`** give an L1 step read access to other partitions,
  holding a bounded number of them.

The extension points it uses are in the core, `com.humanfactor.emf.emodel.upgrade.copier`, so the core has no
dependency on Tessera:

- `@MigrationLocality`, a step's declared locality, L0 to L3;
- `VersionCopier.enterPartitionScope`, the copier's partition-scoped mode;
- `NeighbourReader`;
- `MovePlanner` and `MovePlan` (1.3.0), with which an L2 step says which objects move where.

The end-to-end tests are in the [test harness](../test), package `com.humanfactor.emf.emodel.outofcore`.

The terms (locality, pass, partition scope, neighbour reader, originals, drain) are defined in the
[glossary](../docs/EModel-Glossary.md).

**Documentation:**

- the user guide, [Migrating partitioned models](../docs/EModel-Partitioned-Migration.md), and its limits by use
  case;
- [Choosing a strategy](../docs/EModel-Large-Model-Strategy.md): full-DOM, the driver, or upgrade on load;
- [Partitioning a large model](../docs/EModel-Partitioning-A-Large-Model.md);
- the [runbook](../docs/EModel-Partitioned-Migration-Runbook.md) for running the driver on a real model;
- the [locality cookbook](../docs/EModel-Locality-Cookbook.md), for writing steps, and
  [Testing a partitioned migration](../docs/EModel-Partitioned-Migration-Testing.md);
- walkthroughs [with the driver](../docs/EModel-Partitioned-Example-Walkthrough.md) and
  [on load](../docs/EModel-On-Load-Example-Walkthrough.md), on the
  [partitioned example](../examples/library-partitioned-example);
- the [design](../docs/EModel-Out-of-Core-Migration-Design.md);
- the API: [javadoc](https://javadoc.io/doc/com.humanfactor.emf/emodel-partitioning).
