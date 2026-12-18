# test — the acceptance harness

`com.humanfactor.emf.emodel.test` — the end-to-end harness that exercises the whole stack against the
[Library corpus](../test.model/README.md). Not shipped; it is the framework's executable spec.

Notable tests (JUnit, run under Surefire — `mvn -pl test test`):

- `ModelVersionUpgradeTest` — the core suite: every single-step upgrade across the Library lineage,
  content-verified against known-good instances; both the registry-based and directly-set migrator
  wiring styles; scan-mode and scan-free (`.evolution`) resolution.
- `ClasspathScanBenchmarkTest` — classpath-scan vs `.evolution`-read cost on a padded classpath.
- `ScanDerivedEvolutionTest`, `GeneratedVersusDynamicResolutionTest` — builder/descriptor behavior.
- `ScanningLibraryEvolutionBuilder` — the reference `IEvolutionBuilder` a real model would mirror.
- `outofcore.*` — the end-to-end tests of out-of-core migration, the
  [emodel-partitioning](../emodel-partitioning) module
  ([design](../docs/EModel-Out-of-Core-Migration-Design.md#102-testing-and-documenting-beyond-the-spike)). An
  ExtLibrary model partitioned by [Tessera](https://github.com/sdybiec/Tessera) is migrated
  1.0.0 → 1.1.0 → 2.0.0 (→ 2.1.0, a second pass; → 2.2.0, an L2 pass that moves loans between branches) one
  partition at a time. The test classpath's `extlibrary.ecore`
  is ExtLibrary 1.0.0 and shadows the copy in Tessera's jar, so Tessera's workload generator builds instances of
  Cambium's schema.
  - `OutOfCoreMigrationTest` checks the result against the full-DOM engine on the same files.
  - `OutOfCoreHeapTest` checks, in forked JVMs, that the migration completes in a heap the full-DOM migration
    does not fit.
  - `OutOfCoreMovesTest` runs the L2 step: moves between partitions, within one, and of partitions' roots, each
    against the full-DOM engine and read back through Tessera; resume, and crashes in the swap.
  - `OutOfCoreDriverTest` covers what the driver refuses (L3 and undeclared steps, mixed versions, missing
    or lost IDs, downgrades) and its options (budget, cancellation and resume, dry run, verification).
  - `PartitionVerifierTest` shows the module's `PartitionVerifier` fails on each kind of damage.
  - `OutOfCoreShapeTest` runs the two-pass chain to 2.1.0 over seven generated shapes (no cross-partition
    references, all of them, a hub root, a hot head, one branch, many tiny ones).
  - `OutOfCoreMetamorphicTest` partitions one model three ways and expects the same migrated model.
  - `OutOfCoreFailureTest` kills and halts forked migrations, corrupts a partition, and publishes to Tessera's
    in-memory S3 store, including against a concurrent commit.
- `outofcore.OutOfCoreHeapSweep` — not in the default build: the scheduled *Large models* workflow's search for
  the smallest heap at thousands of branches. By hand:
  `mvn -pl test test -Dtest=OutOfCoreHeapSweep -Dsurefire.failIfNoSpecifiedTests=false -Dcambium.outofcore.sweep.scales=4000`
  (results in `test/target/outofcore-sweep/`).

Depends on `emodel`, `evolutionbuilder`, `evolutionbuilder.projectmap`, `emodel-tools-core`, and the
corpus modules. Surefire points `emodel.test.model.dir` at the corpus resources. See
[Library-Evolution-Test-Cases](../docs/Library-Evolution-Test-Cases.md) and the
[Architecture map](../docs/EModel-Architecture.md).
