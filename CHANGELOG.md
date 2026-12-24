# Changelog

All notable changes to Cambium (the EMF Model Evolution framework) are recorded here. The format
follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and the project follows
[Semantic Versioning](https://semver.org) for its public API — see
[`docs/EModel-Versioning-and-API-Policy.md`](docs/EModel-Versioning-and-API-Policy.md) for what
"public API" means and the compatibility contract.

Cambium's first public release is **1.0.0**, the first on Maven Central. Before it, Cambium was released
privately, as 4.2.0 to 4.2.3, to this repository's GitHub Packages registry; the 1.x series restarts the
numbering. Those releases are kept below, under *Before 1.0.0*, as history. For anything earlier, see the git log.

## [Unreleased]

## [2.3.2] — 2026-12-24

### Fixed

- **Feature maps with attribute values migrate.** A step failed with an `IndexOutOfBoundsException` if a
  feature map held anything but references: `VersionCopier` read those entries from the new map instead of
  the old one. It now copies them in their order, turns an enumeration's value into the target version's
  literal, and keeps the text, CDATA and comments of mixed content.
- **A step can drop a feature map or some of its entries.** Without a feature for them in the target version,
  they are left out instead of failing the step.
- **The check for lost values covers feature maps** (`checkValuesCarried`, `ValueCarryPolicy`). It reports a map
  that was left out, or that has fewer entries than before. Call `declareHandled` for the entries' features, or
  for the map, if a step drops them on purpose. A strict check can now fail for a map whose loss it didn't
  notice before.

## [2.3.1] — 2026-12-21

### Fixed

- **A new project's Maven goals find its model.** `emodel:freeze-and-bump`, `emodel:check-copier-targets`
  and `emodel:generate-runtime` no longer need `-Demf.livingEcore`: when it is not given they use
  `<base>.ecore` at the top of the model directory, or else the newest
  `<host>/<Model>/<version>/<base>.ecore`, the layout a new project keeps. They read `nsUriBase` and
  `modelFileBaseName` from the plugin's configuration, as the starter's `pom.xml` sets them.
- **`emodel:freeze-and-bump` registers the new version.** Without `-Demf.pluginXml` it now updates the
  project's own `plugin.xml` (`src/main/resources/plugin.xml`, else one at the project's root), as the
  Eclipse wizard does; before, a project built with Maven alone kept only its first version registered.
  Pass `-Demf.pluginXml=none` to leave it alone.
- **`emodel:batch-upgrade`, `emodel:downgrade` and `emodel:partitioned-upgrade` find the project's
  versions.** They run their command inside Maven, where the model's `plugin.xml` contributions, found by
  scanning `java.class.path`, were invisible, so a project registered by `plugin.xml` failed with "The
  evolution has no versions". The project's runtime classpath is now in `java.class.path` while the
  command runs.
- **A migration step runs outside Eclipse with no resource factories registered.** `CopierMigrator`
  failed with a `NullPointerException` when no factory was registered for the target version's content
  type, as in a plain JVM test; it now writes the migrated model as XMI.
- **Generated migration tests check that the instance was upgraded.** `emodel:new-migration-test` (and
  Generate Migration Tests) now asserts the loaded root is at the newest version, so a test whose
  versions are not registered fails instead of passing on the unmigrated instance.

## [2.3.0] — 2026-12-19

### Added
- **Downgrade: roll models back, or export them to an older version.** Opt-in *inverse steps*, each an ordinary
  `CopierMigrator` from a version's package back to the one before, take a model back; a version with none cannot be
  gone back past. The new `com.humanfactor.emf.emodel.downgrade` package holds them (`InverseSteps`) and runs them
  (`ModelDowngrader`), **measuring** what each loses on the model's data with the value-carry check: every set value
  the older version cannot hold, and the step does not declare handled, is reported with its object's ID. A
  **rollback** that would lose a value is refused unless the loss is accepted; an **export** drops and reports it.
  `InverseSteps.addReversed` generates the inverse of a step that only renames, and `ModelDowngrader.plan` lists
  what each step can lose before any model is read. `DowngradeCli` and the `emodel:downgrade` Maven goal take a
  directory back with a `DowngradeConfigurer`: an export writes copies; a rollback is all or nothing, writing
  nothing if any file fails or would lose a value, and backs each original up, checked, with the manifest
  `RestoreCli` reads. Partitioned models and the IDE come later. See
  [Rolling back and exporting](docs/EModel-Downgrade.md) and the [design](docs/EModel-Downgrade-Design.md).
- **`NameMatchingVersionCopier.reversed`** makes a copier that copies the other way to a given one, with its
  declared renames turned round, and **`VersionCopier.isDeclaredHandled`** says whether a step declared a feature
  handled without needing an object (package `com.humanfactor.emf.emodel.upgrade.copier` 2.2.0).

## [2.2.0] — 2026-12-19

### Added
- **`emodel:write-manifest` writes the evolution manifest for Sapwood.** Bound to `process-classes`, it writes
  `<model>.evolution.json` into the build output on every build, so it ships in the model's jar and is never older
  than the lineage it comes from. The manifest lists the model versions in order, each with its file extension and
  content type and its packages, by `.ecore` or `.genmodel` path and content hash; Sapwood's TypeScript code
  generator builds one npm package from it. Package files read from other jars or bundles are copied beside it,
  keeping their `model/<host>/<Model>/<version>/` paths. Sapwood for Java writes the manifest, so the project
  depends on `com.humanfactor.sapwood:sapwood-java`; the plugin loads it from the project's classpath and has no dependency of
  its own on Sapwood. The goal forks a JVM over the project's runtime and compile classpaths, so the standalone
  project scan sees the model's bundles and `provided` jars such as the Eclipse runtime are available.

### Changed
- **The repository is now `sdybiec/Cambium`**, renamed from `sdybiec/EMF-Model-Evolution` to match the product. The
  docs site moves to <https://sdybiec.github.io/Cambium/>; the old site address is not redirected. Maven coordinates and
  Java packages are unchanged, and GitHub redirects old repository, clone and issue links. If you resolve Cambium from
  GitHub Packages, change the repository URL in your `settings.xml` or POM to `https://maven.pkg.github.com/sdybiec/Cambium`.

## [2.1.1] — 2026-12-11

### Fixed
- **A model adopted into an ordinary Maven project runs its own upgrades.** Adopt writes no `plugin.xml`, so the
  first Freeze and Bump started from an empty one and registered only the new version: Batch Upgrade failed with
  "Unable to find an EModel for content type" for the baseline. Freeze and Bump now also declares the outgoing
  version, which is in the corpus at its versioned path, so the baseline stays registered (this also repairs a
  `plugin.xml` that lacks it at the next freeze). The builder's drift check no longer asks such a project, a jar
  rather than an OSGi bundle, for a `META-INF/MANIFEST.MF`. And the runtime finds the model without Eclipse: the
  standalone project scan names a plain jar, or a classes folder, that carries a `plugin.xml` but no bundle name by
  its Maven artifactId, read from the `META-INF/maven/…/pom.properties` that maven-jar-plugin packs or from the
  project's `pom.xml`. So a project adopted with `emodel:adopt` and never imported into Eclipse batch-upgrades, and
  so does an application that depends on its jar.
- **The Lineage view's authoring actions have their own icons.** Add Version, New Migrator, Freeze-and-Bump and
  Adopt all showed the same green "+"; each now shows a small version of its wizard's banner.
- **The "Register the migrator in plugin.xml" checkbox says what it does:** it moves the terminal evolution uri up
  only if the file has one, which a project that keeps every version at its versioned path does not.

## [2.1.0] — 2026-12-10

### Added
- **A tour of the Eclipse tooling, with clips and screenshots.** A new page shows the tooling in use in four
  workflows: starting a new model, evolving it, running upgrades, and adopting an existing model. The captures are
  of the real tooling in Eclipse 2025-09, driven by SWTBot (`releng/com.humanfactor.emf.emodel.ui.docshots`), and
  the manually run *Doc captures* workflow regenerates them from the current code and opens a pull request with
  them.

### Fixed
- **New EModel Project works without m2e.** The wizard added the m2e nature whether or not m2e was installed, and
  Eclipse refused it ("Unknown referenced nature"), so the wizard failed. It now adds it only when m2e is there.
- **A project made by a development build of the tooling resolves.** New EModel Project wrote the tooling's version
  without its `-SNAPSHOT`, a release that does not exist, so the new project had five build errors. It now writes
  the exact version, as Split Project already did.
- **The Lineage view shows the selected project when it opens,** instead of its empty page until the selection
  changed, and **refreshes itself** when the project's files change (after Freeze and Bump, say), instead of only
  on Refresh. Its Status column is wide enough for "integrity: N violation(s)".
- **The Cambium project properties page shows from the Package Explorer.** It was registered for projects
  without accepting what adapts to one, so it appeared only from the Project Explorer, not for the Java project the
  Package Explorer selects.
- **Adopt shows what to do after a re-version.** With Strategy B, the wizard put its next steps (regenerate the
  model, then generate the runtime adapter) on its page as it closed, so they were never seen. They are now in a
  dialog.
- **A new single-project model runs its own upgrades.** New EModel Project (and the archetype) made a plain jar
  project with no `plugin.xml` on its classpath, so its generated evolution builder, which scans `plugin.xml`,
  found none of its versions: Batch Upgrade and Write Evolution from the IDE, `emodel:batch-upgrade` and a
  consumer of its jar all failed. A new project is now an OSGi bundle (`Bundle-SymbolicName` = the artifactId)
  with a `src/main/resources/plugin.xml` registering its first version, which Freeze and Bump extends, and the
  wizards wire that file by default. The standalone scan also registers a classpath folder holding a
  `plugin.xml`, such as `target/classes`, under its manifest's or its project's name, so the IDE's launches and
  the Maven goals find the model before it is packaged. *To fix a project made by 2.0.0 or earlier:* give its pom
  `<packaging>bundle</packaging>` and the `maven-bundle-plugin` with `<Bundle-SymbolicName>` set to the
  artifactId, and move its `plugin.xml` to `src/main/resources/`, with a `dynamic_package` for every version
  (`model/<host>/<Model>/<version>/<file>.ecore`); see a newly generated project.
- **No false "artifacts have drifted" warning on Maven bundle projects.** The builder's reconcile check expected
  a `META-INF/MANIFEST.MF` in a `maven-bundle-plugin` project, whose manifest the build generates, and it read a
  `plugin.xml` that registers every version at its versioned path (a new project's, or the runnable example's)
  as a flat tip with a terminal. Both now reconcile clean. And New Migrator no longer seeds an `emodel_evolution`
  terminal into such a `plugin.xml`: its runtime scans the versions, and the terminal named a `.evolution` file
  that does not exist.
- **Batch Upgrade's output shows in the workspace.** The launch asked the debug platform to refresh its output
  folder when it ended, but on a first run that folder did not exist yet and the refresh was dropped. It now
  refreshes the output itself when the launch ends, as Write Evolution does, through the nearest existing folder.
- **An evolution with no versions fails with a message, not a `NullPointerException`.** Batch Upgrade and Write
  Evolution on an evolution whose scan found none of the model's versions now say so, and what to check.

### Changed
- **`com.humanfactor.emf.util.projectmap.standalone` 1.1.0:** `StandaloneProjectScanner.registerExplodedBundle`
  registers a classpath folder that holds a bundle's `plugin.xml`.
- **Upgrade on load keeps the originals L1 steps read with the model, in its store if it has one.** 2.0.0 kept
  them on the local disk, under `<base>/.cambium/originals/`, even for a model in an object store. So only
  processes sharing that directory could save the model safely until the drain completed, and losing it failed
  the L1 reads of partitions already saved. They are now read and written through the manager's URI handlers, at
  `.cambium/originals/` beside the model's `partitions/`. For a model on disk that is the same place as before. For
  a model in a store it is the store, where every process that opens the model with the upgrade installed finds
  them. The drain that completes the model deletes them through the store.
- **The partitioned migration guide explains each limit by its use cases.** *Not supported yet* is now *Limits,
  and when you meet them*: for every partition at one version, L3 steps, L2 steps on load, one partition at a
  time, and originals left by deleted partitions, it says when a project meets the limit, what to do then, and what
  lifting it would take.
- **Documentation and examples for upgrading large models.**
  - The partitioned example gains ExtLibrary 2.1.0, with an L2 step (`MovePlanner`) that moves each loan to its
    book's branch; the driver migrates to it, and its test compares the result with full-DOM, containers included.
  - `OnLoadLibraryExample` upgrades the model as an application loads it, on disk and in an object store: the
    application sees 2.0.0 at once, a drain stopped part way finishes after a restart, and an install for 2.1.0 runs
    the driver for its L2 step. A new upgrade-on-load walkthrough follows it.
  - New pages: *Choosing a strategy for a large model* (full-DOM, the driver, or upgrade on load, with a flowchart and
    a comparison), *Running a partitioned migration: a runbook* (rehearse, size, back up, run, read the report,
    recover), and *Writing steps for partitioned models: a cookbook* (recipes for L0, L1 and L2 steps, and for
    avoiding L3).
  - The example finds its own models on the classpath, not the first `model/` folder, which a codegen jar also has.
- **More documentation for large models, and for 2.0.**
  - *Testing a partitioned migration*: the full-DOM comparison, through the verifier's fingerprint or a dump,
    verifier joins, the strict value-carry check, upgrade on load, and property tests of single steps. The example's
    new test compares fingerprints, as the page shows.
  - *Partitioning a large model*: choosing fragmenting references, finding and removing hubs, preparing every
    version of the metamodel, `ModelPartitioner`, and checking the result with the verifier.
  - *Upgrading from 1.x to 2.0*: each incompatible change, whether it affects you, and what to change.
  - The site's navigation links the API reference on javadoc.io and Tessera's documentation; the
    `emodel-partitioning` page describes upgrade on load as 2.0 has it, and links every guide.
- **The localities, and how each runs, are described in one place.** The glossary defines locality (L0–L3), pass,
  partition scope, neighbour reader, `MovePlanner`, upgrade on load, originals and drain. The guide's new *How each
  locality runs* compares the driver and upgrade on load class by class, and follows ExtLibrary's chain, with a
  step of each class, both ways. The design's §4 no longer says L1 reads go through Tessera's lazy loading, that a
  chain runs at its most demanding step's class, or that the scaffolding does not yet declare a locality.

### Added
- **A copier can say what it maps a class or feature to, without migrating anything.**
  `NameMatchingVersionCopier.resolveTargetEClass(targetEPackage, sourceEClass)` and
  `resolveTargetFeature(targetEPackage, sourceFeature)` follow the same order as a migration (by name, then a
  declared rename, then the `mapToDifferent*` hook) but log nothing and record no `UpgradeProblem`. Tools that keep
  other files in step with a model's names, such as a presentation file that names a model's classes and
  features, can map those names through the same steps as the data. A copier comes from
  `CopierMigrator.createCopier(targetEModel)`. The `com.humanfactor.emf.emodel.upgrade.copier` package is 2.1.0.

## [2.0.0] — 2026-12-09

Cambium 2.0 is a major release: the changes below are not compatible with 1.x.

### Changed
- **An upgrader answers per lineage by default.** `new EModelEvolutionModelUpgrader(evolution)` now has the
  `Lineages.PER_LINEAGE` policy, not 1.x's `WARN`. With an evolution of one lineage, as recommended, nothing
  changes. With several, `needsUpgrade`, `classify`, the number of upgrades and the default target of an upgrade,
  or of `UpgradingURIConverter`, are the newest version of the document's own lineage rather than the newest of
  any; an upgrade across lineages is refused; and `getMostRecentContentType()`, `getMostRecentEModel()` and
  `getMostRecentVersionId()`, about no model, throw `IllegalStateException`. Pass `Lineages.WARN` to keep 1.x's
  answers. The `com.humanfactor.emf.emodel.upgrade` package is 2.0.0.
- **`RELEASING.md` describes releases as they are made, and guards the step that went wrong in 1.2.0.** The
  release commit is merged through a pull request first; then the GitHub release, which creates the tag, is
  created targeting the release commit's SHA, not `main`, which moves. A new section, *A tag on the wrong
  commit*, says how to undo a release created too early. When the release gate runs on a pushed tag whose
  commit has no section for its version in `CHANGELOG.md`, it now says that the tag is on the wrong commit,
  that nothing was published, and how to recreate the release, instead of only listing the disagreement.

### Added
- **Out-of-core migration in the Eclipse features and the p2 update site.** A new feature, **Cambium
  (Out-of-Core Migration)** (`com.humanfactor.emf.emodel.partitioning.feature`), holds `emodel-partitioning`
  and Tessera 2.1, which the site now carries, as it is on Maven Central only; with its source feature. The
  self-hosting Maven target pins both. The version bump and the release gate leave Tessera's coordinate
  (`com.humanfactor.emf:partitioning`), which shares Cambium's groupId, at its own version.

- **L1 and L2 steps on load.** `OnLoadUpgrade` ran L0 steps only, so a chain with an L1 or L2 step had to go
  through the driver first. An L1 step now runs as each partition loads, reading the partitions it looks into at
  its source version, as they were before the upgrade: while the chain holds one, the upgrade keeps a copy of each
  partition in `<base>/.cambium/originals/` before it is first overwritten or deleted, and migrates a copy that is
  older to the version the step reads. The drain that completes the model deletes the copies. For an L2 step,
  `install` runs the driver on the whole model up to the last one, before the application loads anything; the
  steps after it run on load. New: `OnLoadUpgrade.Options` (neighbour budget, the driver run's work directory and
  options, the value-carry check), `install(..., Options)`, `getDriverReport()`, `OnLoadUpgrade.STATE`.
  The copies are kept on the local file system, even for a model in a store. Until the drain completes, every
  process that saves the model must share that directory; a partition saved without its copy can't be read by
  an L1 step. See the guide's *Not supported yet*.

- **Upgrade on load lists a model's partitions through its store.** `status()`, `drain()` and `install`'s checks
  listed `<base>/partitions` on the local disk, so for a model in an object store they saw nothing. They now use
  Tessera 2.1's `DefaultPartitionManager.storedPartitions()`, which lists through the installed store, and read
  each partition's version through it. For a model in a store, `base` is a local directory for the upgrade's
  state. An L2 step is refused for such a model, naming the step: the driver run it needs works on local files.
  Cambium now requires Tessera 2.1.0.

- **`projectmap.standalone` runs in plain OSGi.** Its bundle had an Eclipse `Plugin` as its activator, so it
  needed `org.eclipse.core.runtime` to resolve. It has no activator now, and logs through SLF4J, so it resolves
  and starts in any framework; the OSGi check covers it in its plain setup.

- **A run-time check that each step carried every value across.** `ValueCarryPolicy` (`OFF`, the default; `WARN`;
  `STRICT`), on `EModelEvolutionModelUpgrader.setValueCarryPolicy` and on the partitioned driver's
  `Options.valueCarry`: after each copier step, every feature that held a value in the source must hold one in the
  copy, as many values for a many-valued one, so a value, child or link the step left out is reported, or fails
  the step. A step that carries a feature's values elsewhere, or drops them on purpose, says so with
  `declareHandled(class, feature)` in its copier. `VersionCopier.checkValuesCarried()` returns the losses
  (`ValueLoss`); `CopierMigrator.migrate(EObject, Monitor, boolean, ValueCarryPolicy)` runs a step with the check.
- **Property tests of single steps.** The acceptance harness runs every step of both its lineages on random
  instances of the source version, from a seed (`RandomInstances`, for any metamodel), with the check strict: no
  failure, no value lost, every copied object's ID kept, and the same result twice. It found, in the Library
  corpus's 1.0.0 step, a crash on a writer without a name and another in its duplicate-writer merge, and in the
  0.6.0 step three attributes dropped without saying so; all fixed or declared.

### Fixed
- **An L2 pass rewrites links Tessera's reverse-reference index does not know of.** The index names the links that
  were on disk when Tessera last saved the model, so a link an earlier step of the run made to an object the L2
  step then moves, or one an application wrote without Tessera, was left dangling; verification caught it and
  the run published nothing. The pass's copy phase now notes, in each staged partition, the links into what the
  moves take, and the move phase holds those partitions until the moves are saved, so Tessera rewrites them.

### Removed
- **`com.humanfactor.emf.common.LoggingUtils`**, and so the package. Its methods took an Eclipse `Plugin`, which
  tied every caller to `org.eclipse.core.runtime`; Cambium logs through SLF4J. The
  `com.humanfactor.emf.util.projectmap.standalone.plugin` package is 2.0.0: `StandaloneProjectMapPlugin`
  lost its Eclipse `Implementation` and `getPlugin()`.
- **`CopierMigratorOrig`**, deprecated in 1.3.0. It extended `MigratorImpl`, of the internal `impl` package. Use
  `CopierMigrator`, registered in `IMigrator.Registry`. No public signature outside `impl` now names a class in
  it, as `ApiImplBoundaryTest` checks. The `com.humanfactor.emf.emodel.upgrade.copier` package is 2.0.0.

## [1.3.0] — 2026-12-07

### Added
- **Upgrade on load for partitioned models** (`OnLoadUpgrade`, in `emodel-partitioning`): the design's phase P3,
  for L0 steps. An application working through Tessera's `DefaultPartitionManager` installs it, and each
  partition is upgraded to the target version as the manager loads it, whatever versions the files are at.
  - Reading rewrites nothing. A partition is written at the target version when the application next saves it,
    or by `drain()`, which upgrades and saves the remaining partitions one at a time, each in an operation of the
    manager, and leaves any the application has changed to its own save.
  - `status()` reports how many partitions are at each version on disk.
  - Only L0 steps run on load: `install` refuses a model whose chain still holds an L1 (or L2, L3, undeclared)
    step, naming it, so that the driver migrates the model past it first. A step that reads other partitions
    needs them at its own source version, which an application that has saved them since no longer has.
  - See [Migrating partitioned models](docs/EModel-Partitioned-Migration.md#upgrade-on-load).
- **Steps that move objects between partitions (L2) run out-of-core**: the design's phase P2. Before, the driver
  refused them.
  - A step declared `@MigrationLocality(Locality.L2)` also implements the new `MovePlanner` (in `emodel`'s
    copier package): before anything is copied, it records in a `MovePlan` which objects move under which new
    parent, at its source version. Its copier copies every object where it is, and the engine moves them
    afterwards, in the order of their IDs, keeping every ID.
  - Full-DOM, `CopierMigrator.migrate` applies the moves to the copy in memory.
  - Out-of-core, an L2 step is a pass of its own: it plans the moves partition by partition, copies each
    partition in place, then moves each object through a Tessera `DefaultPartitionManager` opened on the staged
    model, whose save rewrites the partitions that refer to a moved object, found through its reverse-reference
    index, and updates its catalog and indexes. Moves are saved in batches that keep the partitions they change
    within `neighbourBudget`.
  - Tessera's changed sidecars are published with the partitions: the staged `partitions/` holds them in
    `.sidecars/` (`STAGED_SIDECARS`). `directorySwap` swaps them with the partitions and recovers a swap that died
    part way, sidecars included; `manifestCommit` stages them in the same commit.
  - A resumed run reuses the plan and the staged copies; one that died while moving runs the L2 pass again.
  - The report counts the moves planned and the objects moved.
  - An L2 step that does not implement `MovePlanner` is refused, naming it. On load still runs L0 steps only.
  - The test evolution gains ExtLibrary 2.2.0, whose step moves each loan of a book in another branch to that
    branch; the result is checked against the full-DOM engine, read back through Tessera, and its publish crashed
    at both points of the swap.
  - See [An L2 step says what it moves](docs/EModel-Partitioned-Migration.md#an-l2-step-says-what-it-moves-moveplanner).
- **Cambium's bundles are resolved in Equinox in every build.** A new, unpublished module, `osgi-it`, starts
  Equinox with the runtime bundles and fails the build if one does not resolve, does not start, or holds a class
  its imports cannot load. It checks two setups: with Eclipse's runtime and EMF's code generator, where every class
  must load, and as a plain OSGi application has it, without them. This was a check run by hand.
- **A directory-scanning evolution builder reads a folder that only a bundle URL reaches**, in any OSGi framework,
  with or without Eclipse: `bundleentry:` (what `Bundle.getEntry` returns), `bundleresource:` (a bundle class
  loader's), and Felix's `bundle:`. It finds the model files through the bundle and its fragments. Before, such a
  folder was reported as not on the file system and gave no files. `URIUtil.isBundleURL` and
  `URIUtil.findURIs(URI, String[])` are new; the `com.humanfactor.emf.emodel.util` package is now 1.1.0.
- **A stricter one-lineage rule for an upgrader, as an option.** `EModelEvolutionModelUpgrader` takes a
  `Lineages` policy for an evolution that holds the versions of more than one root package:
  - `WARN`, the default and the behaviour until now, logs a warning;
  - `REFUSE` throws from the constructor, naming the lineages;
  - `PER_LINEAGE` answers within the lineage of the model a question is about: `needsUpgrade`, `classify`, the
    number of upgrades and the default target of an upgrade, or of `UpgradingURIConverter`, are the newest version
    of the document's own lineage. An upgrade across lineages is refused, and `getMostRecentContentType()`, about no
    model, throws.
  - `IModelUpgrader.getMostRecentContentType(String)`, a default method, is the newest version for a given
    document; `UpgradingURIConverter` uses it. The `com.humanfactor.emf.upgrade` and
    `com.humanfactor.emf.emodel.upgrade` packages are now 1.2.0.
  - 2.0 is to make `PER_LINEAGE` the default.

### Deprecated
- **`CopierMigratorOrig`, for removal in 2.0.** It extends `MigratorImpl`, of the internal `impl` package: the one
  public type of Cambium's API that names a class in it, so a client using it depended on the internals. Use
  `CopierMigrator`, registered in `IMigrator.Registry`. A new test, `ApiImplBoundaryTest`, fails the build if any
  other public or protected signature outside `impl` names a class in it, and the OSGi check fails if another
  Cambium bundle imports it.

### Fixed
- **The stream upgrade dropped every object's ID.** `EModelEvolutionModelUpgrader.upgradeModel(InputStream, …)`,
  which `UpgradingURIConverter` and the batch upgrade use, moved the migrated model into a new resource to save it,
  and XMI IDs belong to a resource, so it wrote the document without them. Links inside the document fell back to
  positions, and links into it from other documents, which name objects by ID, broke. IDs are now kept.
- **The stream and in-memory upgrades copied child partitions into their parent.** Counting the source's objects
  for the metrics walked `eAllContents()`, which resolves a containment into another document, so upgrading a
  partition that holds others loaded them and copied them in. It now counts the document's own objects, following
  no reference. Together with the IDs, the stream upgrade of a partition is now exactly what the driver writes, as
  a new test checks for every partition of a model.

## [1.2.1] — 2026-12-07

### Fixed
- **Inside Eclipse, a directory-scanning evolution builder read `platform:/plugin` folders only.** With Eclipse
  running, `DynamicEPackageEvolutionBuilder` and `GeneratedEPackageEvolutionBuilder` logged "Only support
  platform:/plugin at this time" for a `file:`, relative or `platform:/resource` directory and found no models,
  so an OSGi application had to list its `.ecore` files itself. Any directory on the file system is now scanned
  with or without Eclipse; a `platform:/plugin` folder is still read through its bundle. A directory that is
  missing, or that a `platform:` URI does not resolve to, is reported instead of failing with a
  `NullPointerException`.

### Added
- **A warning when an upgrader is given more than one lineage.** `EModelEvolutionModelUpgrader` handles the
  versions of one root package. Given an evolution with two independent packages, its newest version was the
  newest of either, with no sign why. It now logs a warning naming the packages. The SE and Eclipse integration
  tutorials and the glossary now say to build one evolution, and one upgrader, per root package.

## [1.2.0] — 2026-12-07

### Changed
- **`emodel-partitioning` is an OSGi bundle on Tessera 2.0**, so Eclipse and Equinox applications on Tessera 2.0 can
  migrate partitioned models out-of-core.
  - The bundle is `com.humanfactor.emf.emodel.partitioning`. It exports `com.humanfactor.emf.emodel.partitioning` at
    1.2.0 and imports Tessera's packages at `[2.0,3)`, from Tessera's own bundle. Its other imports are `emodel`'s,
    EMF's and SLF4J's. It resolves in Equinox with those bundles.
  - The module depends on `com.humanfactor.emf:partitioning:2.0.0` (the root POM's `tessera.version`), no longer
    1.1.2. A store Tessera 2.0 has saved to, for example after `ModelPartitioner` wrote it, is for Tessera 2.0 and
    later only: 2.0 stores its catalog and indexes as `.sxmi` files and converts a 1.x store one way.
  - It is still not in the Eclipse features or the p2 site.
  - Its sources jar is now its source bundle.

### Added
- **Steps that declare no locality can run out-of-core, if you say how.** `PartitionedMigrationDriver.Options
  .undeclaredSteps` (`--undeclared-steps L0|L1`, `-Demf.undeclaredSteps`) runs each step without
  `@MigrationLocality` at L0 or L1, for migrators that cannot be annotated. The default still refuses them. A step
  that in fact moves objects between partitions is still caught, by the structure checks and verification, and
  each step run this way is listed in the report's warnings. `planPasses(List, Locality)` is the planning overload.

### Fixed
- **A migration over Tessera 2.0 dropped the catalog and indexes from each pass's staging.** The driver copied
  only `*.properties` sidecars into a pass's directory. Tessera 2.0 keeps them in `*.sxmi` files beside a
  `sidecar-format.properties` marker, so a later pass's L1 step read the store through Tessera with the marker but
  no shards, as an empty catalog. Both formats are now copied. The published model was not affected: the swap
  replaces `partitions/` only.

## [1.1.0] — 2026-12-07

### Added
- **Out-of-core migration of partitioned models**, in a new module, **`emodel-partitioning`**
  (`com.humanfactor.emf:emodel-partitioning`). It migrates a model partitioned by
  [Tessera](https://sdybiec.github.io/Tessera/) one partition at a time, so peak memory follows the
  largest partition, not the whole model. In the scheduled *Large models* run, 890,000 objects migrate in 56–80 MB,
  against 768–896 MB full-DOM. This is the design's phase P1, with L1 steps (P4) too; the user guide is
  [Migrating partitioned models](docs/EModel-Partitioned-Migration.md). The module provides:
  - `PartitionedMigrationDriver`:
    - detects the model's version, takes the chain from the `EModelEvolution` and runs it in passes;
    - stages every partition with a journal;
    - offers resume, dry run, cancellation and a per-partition `ResourceBudget`;
    - refuses L2, L3 and undeclared steps and mixed-version models;
    - fails a partition whose root has no ID, or a step that drops an object's ID, naming the object;
    - catches a step that changes which partition an object belongs to without declaring L2: a child partition
      dropped or moved, or, where the metamodel marks its fragmenting references
      (`http://humanfactor.com/emf/partitioning`), a child partition under an unmarked reference or a real object
      under a marked one;
    - gives a new UUID to each object a step creates without an ID.
  - `PartitionVerifier`, which checks the staged model one partition at a time before anything is published:
    dangling links, versions, opposites, values copied across partitions, and IDs in two partitions (an object
    copied or moved across). It compares classes by namespace and name, so a package a metamodel loads twice, once
    through a reference to its `.ecore` and once registered, is one package.
  - Publishing all at once, by `DirectorySwap`, which recovers a swap a dead process interrupted, or through a
    Tessera `ManifestCommit`.
  - `TesseraNeighbourReader` and `LruNeighbourReader`, through which an L1 step reads other partitions, holding a
    bounded number of them.
  - `ModelPartitioner`, which partitions a model that is one XMI file into Tessera's layout:
    - it loads with IDREF resolution deferred;
    - it gives objects without an ID a UUID;
    - it partitions on the containments you name, or on those the metamodel marks.
  - `PartitionedUpgradeCli`, the driver from the command line:
    - it takes the evolution from the application's existing `BatchUpgradeConfigurer`;
    - it offers resume, dry run, verification, the budget and the reader;
    - it can partition a one-file model first;
    - its exit codes are 0, 1 and 2.
- **`emodel:partitioned-upgrade`,** a Maven goal that runs `PartitionedUpgradeCli` from the project's runtime
  classpath, as `batch-upgrade` runs `BatchUpgradeCli`. The two goals now share that class-loading code.
  
  The module depends on `com.humanfactor.emf:partitioning:1.1.2` from Maven Central. It is a plain jar, not an OSGi
  bundle, and is not in the Eclipse features. Maven Central and GitHub Packages publish it with the other nine
  artifacts.
- **The extension points for it, in `emodel`.** These are additive; `IMigrator` and existing copiers are unchanged:
  - `@MigrationLocality` (`com.humanfactor.emf.emodel.upgrade.copier`), a step's declared locality, L0 to L3;
  - `VersionCopier.enterPartitionScope`, in which a copier copies one partition: it never resolves a proxy, and
    carries each reference into another partition across to the next version's class with the same URI;
  - `VersionCopier.neighbour` and the `NeighbourReader` it reads through, for a step that reads other partitions;
  - `VersionCopier.counterpart`, for a hook that sets a reference itself: the copy, or, for a reference into
    another partition, the translated proxy.
  
  Outside partition scope the copier behaves as before.

- **`new-migrator` writes `@MigrationLocality`.**
  - It declares L0 when every scenario's copier, as generated, is local to the objects it copies. That covers the
    plain skeleton, attribute and enum changes, multiplicity changes, type relocation, superclass extraction and
    deletions.
  - It declares nothing for scenarios that can reach further, and the migrator's Javadoc says what to declare.
  - `-Demf.locality=L0..L3` (`MigratorSpec.setLocality`) sets it explicitly. `MigrationScenario.isLocal()` gives
    each scenario's default.

- **A partitioned example, on generated code** (`examples/library-partitioned-example`, with a
  [walkthrough](docs/EModel-Partitioned-Example-Walkthrough.md)):
  - ExtLibrary 1.0.0, 1.1.0 and 2.0.0 are generated by ModelForge at build time, from genmodels with
    `containmentProxies="true"`, and `Library.branches` is marked as fragmenting.
  - A model is generated through the generated API, partitioned per branch with `ModelPartitioner`, and migrated
    out-of-core by type-safe copiers: an L1 step reads books in other partitions through `neighbour`, then an L0
    step follows.
  - It is verified with a join and compared, object by object, with full-DOM.
  - ExtLibrary is now in the example provenance page.
- **The Library corpus, partitioned** (`LibraryPartitionedUpgradeTest`, in `library-dynamic-example`):
  - Gutenberg, split into one partition per writer, migrates out-of-core and matches full-DOM object for object,
    over 0.5.0 → 1.0.0 and, in one pass, 1.1.0 → 2.4.0.
  - The global writer de-duplication of 1.0.0 → 1.1.0 is refused.
  - The example's migrators declare their locality.
  - Its 2.3.0 → 2.4.0 copier now sets a book's author through `counterpart()` and carries the IDs of the books it
    copies in `finalize`. The full-DOM result is unchanged.
- **What applications that upgrade one document of several need from the engine** (`emodel`, all additive):
  - `IModelUpgrader.upgradeModel(InputStream, URI, String, String, Monitor)`. The stream upgrade loads and saves
    under the caller's URI, so a reference to another document is read and written relative to the right place.
    `UpgradingURIConverter` passes the URI it opens.
  - `IModelUpgrader.classify(contentType)`, which returns a `ContentTypeStatus`: `CURRENT`, `OLDER`, `NEWER` or
    `UNKNOWN`. A content type with the evolution's prefix and a version above the newest is `NEWER`, and
    `needsUpgrade`, `upgradeModel` and `getEPackages` throw `NewerVersionException` for it, which names the newest
    version this application knows. An application can tell "written by a newer release" from "not ours" without
    reading nsURIs itself.
  - `IModelUpgrader.getEPackages(contentType)`, the old version's packages, and
    `IModelUpgrader.upgrade(EObject, String, String, Monitor)`, the in-memory upgrade by content type. With
    `EModelEvolutionResourceSet`, now stable API, an application loads an old version, then upgrades it, without
    casting to `EModelEvolutionModelUpgrader`. The interface's default methods keep other implementations compiling.
  - A failing step is named. `ModelEvolutionException` carries the step's from and to versions and its migrator's
    class (`getFromVersion`, `getToVersion`, `getMigratorName`, `isStepFailure`), and its message ends with them.
    `MigrationMetrics` records the failure (`isFailed`, `getFailure`), and `getLastRunMetrics()` returns the failed
    run's metrics, no longer the previous run's. `PartitionedMigrationDriver` names the step the same way in every
    failure within one: an exception the step throws, the copier's errors, a lost ID, a change to the partitions it
    contains, a step that loads other partitions, and the refusal of an L2, L3 or undeclared step. A failure that
    is not a `ModelEvolutionException` becomes the cause of one. The partition is named in the message, as before.

### Changed
- **The upgrade keeps references to other documents.** The stream upgrade used to remove every reference that
  did not resolve inside the document (`EMFUtil.removeDanglingReferences`), so a partition, or any document that
  refers to another, lost its links. It now writes each such reference back as it read it, translated to the next
  version, and the in-memory upgrade does the same. Post-migration validation no longer reports, or loads, what
  it cannot check without the other document. For the 1.0 behaviour, call
  `EModelEvolutionModelUpgrader.setUnresolvedReferences(UnresolvedReferences.REMOVE)`.
- **A step's exception reaches the caller as the step threw it.** `MigratorImpl.migrate` no longer wraps every
  exception in a new `ModelEvolutionException`: a `ModelEvolutionException` or one of its subclasses, such as
  `MigrationCancelledException`, keeps its type, and any other exception is wrapped once, as the cause, with the
  step named.
- **OSGi: each package has its own version**, in every released bundle: `emodel`, `emodel-tools-core`,
  `…evolutionbuilder`, `…evolutionbuilder.projectmap`, `…util.projectmap` and `…util.projectmap.standalone`.
  - Before, every package was exported at one version.
  - Packages whose API grew in 1.1 are now 1.1.0: in `emodel`, `com.humanfactor.emf.upgrade`, `…emodel.upgrade`,
    `…upgrade.copier` and `…epackage.util`; in `emodel-tools-core`, `com.humanfactor.emf.tools.spec`. The rest stay
    1.0.0.
  - `…emodel.impl` is exported `x-internal:=true`.
  - Each released bundle's build runs a bnd baseline against the last release, and fails if a package's API
    changed without its version moving. The root POM holds the check; a module turns it on with
    `<baseline.skip>false</baseline.skip>`, and `-Dbaseline.skip=true` skips it.
- **OSGi: the GenModel and OSGi framework imports are optional** (`emodel`).
  `org.eclipse.emf.codegen.ecore.genmodel` is needed only to read a `.genmodel`, and `org.osgi.framework` only to
  find model files in an installed bundle. Each path checks first and says what is missing. A test proves that an
  evolution, a stream upgrade and an out-of-core migration run with no codegen jar. SLF4J stays required.
- **The out-of-core tests run against the module.** The spike's prototype copier, driver, readers and oracle are
  deleted from the `test` module, which now depends on `emodel-partitioning`. Its tests use the module's classes;
  `PartitionOracleTest` is now `PartitionVerifierTest`. `OutOfCoreDriverTest` adds the refusals (L2, L3,
  undeclared, mixed versions, missing or lost IDs, downgrade) and the driver's options. Tessera's version is now
  the root POM's `tessera.version`.

### Fixed
- **Publish to Maven Central sent GitHub's credentials instead of the Portal token**, so Central answered 401.
  `.github/workflows/central.yml` passed `actions/setup-java@v5` the input names of its v6
  (`server-username-env-var` and the like), which v5 ignores with only a warning, falling back to `GITHUB_ACTOR`
  and `GITHUB_TOKEN`. It now uses v5's `server-username`, `server-password` and `gpg-passphrase`, which take the
  variables' names. 1.0.0 is
  published by running the fixed workflow from `main`; its tag keeps the old one.

## [1.0.0] — 2026-11-30

The first public release, and the first on Maven Central.

### Changed
- **The version is reset to 1.0.0** for the first public release: `release.version`, the Eclipse features and the
  self-hosting target say `1.0.0`. A project upgrading from a
  private 4.2.x release moves *down* in number to 1.0.0, so a version range or a "newest wins" resolution will
  prefer 4.2.3: pin `1.0.0` explicitly. The 4.2.x artifacts in GitHub Packages and the `v4.2.x` tags stay as they
  were.

### Added
- **Publishing to Maven Central.** The root POM's new `central` profile publishes through the Central Portal
  (`central-publishing-maven-plugin`), with javadoc jars and GPG signatures, and the **Publish to Maven Central**
  workflow (`.github/workflows/central.yml`) runs it on a release tag, after the release gate. It publishes the
  same nine `com.humanfactor.emf` artifacts as GitHub Packages. The POMs now carry what Central requires: the
  project URL, license (EPL-2.0), developer, SCM and issue tracker. `emodel-maven-plugin` and `emodel-archetype`
  now attach `-sources.jar`s, and the archetype a javadoc jar holding a README, since it has no Java API.
  [RELEASING.md](RELEASING.md#publish-to-maven-central) has the one-time setup (namespace, Portal token, GPG key,
  four repository secrets) and the steps for each release.
- **A design for out-of-core migration** (`docs/EModel-Out-of-Core-Migration-Design.md`, roadmap PR-6 cut B):
  migrating models partitioned by [Tessera](https://github.com/sdybiec/Tessera) one partition at a
  time, so peak memory follows the largest partition. It classifies migration steps by locality, designs a
  partition-scoped copier that never resolves proxies, an offline driver committed atomically through Tessera's
  manifest, and upgrade on load per partition, with a phased plan starting from a measuring spike. A proposal;
  the engine is not built yet, but its spike (below) has measured it. *Large models* and the roadmap link to it.
- **The out-of-core design's P0 spike** (`test` module, `com.humanfactor.emf.emodel.outofcore`; results in the
  design's §10.1). A Tessera-partitioned ExtLibrary model is migrated 1.0.0 → 1.1.0 → 2.0.0 one partition at a
  time, through ordinary scanned `CopierMigrator`s, by a prototype partition-scoped copier (never resolves, translates
  proxies into the next version) and driver (passes, staging, resume, all-or-nothing publish). The result is checked
  against the stock full-DOM engine on the same files, object by object, and in forked JVMs it completes in a heap
  the full-DOM migration does not fit. Test code only: `emodel` is unchanged. The `test` module gains a test-scope
  dependency on Tessera, `com.humanfactor.emf:partitioning:1.1.2` from Maven Central: the spike found two Tessera
  bugs, and 1.1.2 is the first release with both fixed. Its `PartitionManager` now frees evicted partitions, so the
  spike reads neighbouring partitions through it (it had used its own LRU reader); and it names partition files
  case-safely, so ids that differ only in case no longer share a file on Windows or macOS (the spike had
  regenerated models until none did).
- **Testing the out-of-core path beyond the spike** (the design's §10.2, items 1 to 4; test code only). The
  ExtLibrary chain gains a 2.1.0, whose step reads the root partition from every other, so 1.0.0 → 2.1.0 runs in
  two passes, and a reference typed by a superclass. A **partition-by-partition oracle** (`PartitionOracle`)
  checks a migrated model holding one partition at a time: dangling links, unmirrored opposites, values copied
  across partitions, and a fingerprint that does not depend on where partition boundaries fall. New tests run the
  chain over seven model shapes and three partitionings of one model; kill and halt forked migrations, including
  between the directory swap's two renames, and resume or recover them; corrupt a partition; and publish to
  Tessera's in-memory S3 store, against a concurrent commit too. The spike's driver gains crash recovery for the
  swap, and no longer moves a model aside when it is already at its target. A scheduled **Large models**
  workflow (`.github/workflows/large-models.yml`) runs the tests on Linux, Windows and macOS, measures the
  smallest heap for each engine at 4,000 and 10,000 branches, and runs the tests against Tessera's newest
  release. [Large models](docs/EModel-Large-Models.md#does-it-fit-full-dom-or-out-of-core) gains a guide to
  choosing between full-DOM and out-of-core migration.
- **A docs site, [sdybiec.github.io/Cambium](https://sdybiec.github.io/Cambium/), built
  from `docs/` with MkDocs Material** (`mkdocs.yml`; `pip install -r tools/docs/requirements.txt`, then
  `mkdocs serve`). The pages are the same files that read on GitHub: `tools/docs/hooks.py` adds `README.md` as the
  home page, the top-level CHANGELOG/CONTRIBUTING/RELEASING under Project and every module `README.md` under
  Modules, and turns links to anything else in the repository into GitHub links. Heading anchors are made the way
  GitHub makes them, so `#links` work in both places. The build is strict, so a broken link, a missing `#anchor`
  or a page left out of the nav fails it; the `Docs` workflow runs it on every pull request and publishes the
  site to GitHub Pages from `main`. The site serves its third-party assets itself, so a
  page loads nothing from unpkg.com or Google Fonts: Mermaid 11.17.2, and Roboto and Roboto Mono (Fontsource
  5.3.0, latin and latin-ext). `tools/docs/vendor.py` puts them in `docs/assets/vendor/` from the npm packages
  pinned in `tools/docs/vendor.json`, checking each download against its integrity hash. The header's link to the
  repository does not fetch the repository's facts from api.github.com either (`tools/docs/overrides/`), so a page
  makes no request to another host.

### Removed
- **`emf-codegen-maven-plugin` moved out of Cambium, to [ModelForge](https://github.com/sdybiec/ModelForge).**
  The headless EMF code generator is now its own project,
  `com.humanfactor.modelforge:modelforge-maven-plugin` (goal prefix `modelforge:`), released from its own
  repository to Maven Central (from 1.0.4), so projects that are not Cambium can share and version it on their
  own. Cambium no longer builds or publishes `com.humanfactor.emf:emf-codegen-maven-plugin`;
  the 4.2.x releases already published stay available. Migrating is a change of coordinates: goals, parameters
  and the `emf.*` properties are unchanged.
  - `emodel`'s opt-in `generate-model` profile now generates with ModelForge 1.0.5 (`modelforge.version`), whose
    generator runtime is pinned in full, Eclipse platform included. It resolves from Maven Central like the rest
    of the build: no registry to declare and no token. (1.0.5 generates the metamodel code byte for byte as
    1.0.3 did.)
  - The four code-generation journey tests (`CodegenIsolationJourneyTest`, `CodegenForceOverwriteJourneyTest`,
    `CodegenAdapterFactoryJourneyTest`, `CodegenDynamicTemplatesJourneyTest`) moved with the generator and run in
    ModelForge's CI on Linux and Windows. The `test` module now depends on `org.eclipse.emf.codegen.ecore`
    directly, for the one remaining test that uses it.
  - The release workflow loses its `codegen-plugin` scope; a release publishes the framework modules only.
  - The generator changes made here after 4.2.3 — generating through other generator adapter factories,
    `forceOverwrite` taking effect, compiling a genmodel's dynamic templates, and `uriMappings` as `Properties` —
    ship in ModelForge 1.0.0; see its CHANGELOG.

### Fixed
- **Two flaws in the published POMs**, found while checking the first Central bundle. `emodel-archetype`'s
  dependency on `emodel-tools-core` was `${revision}`, which outside the reactor resolves through the parent to
  the `-SNAPSHOT`, not the released version; it is `${project.version}` now. And `emodel` declared a
  `local-cache` plugin repository at `file://${user.home}/.m2/repository`, which every consumer's build saw; it
  is gone (it predates ModelForge on Central, and Maven reads the local repository first anyway).
- **Regenerating the metamodel in place would have deleted a hand-written fix.**
  `EModelFactoryImpl.createResourceFactoryDescriptorFromString` maps an empty literal to `null` (EMF rejects `""`,
  which broke `ResourceDescriptorImpl` initialization), but the method was still marked `@generated`, so JMerge
  replaced it with the generated body on any in-place regeneration (`-Pgenerate-model
  -Demf.gen.outputDir=src/main/java`). It is now `@generated NOT`, like the class's other hand edits, and survives.
- **The release workflow's idempotency guard let a 409 through.** GitHub Packages answers a GET for a published
  file with a 302 redirect to its storage, not a 200, and the guard only skipped on 200, so a run for an
  already-published version (such as the tag push after a `workflow_dispatch` release) deployed and failed with
  409 Conflict. A 2xx or 3xx now skips, a 404 deploys, and any other answer fails the run rather than deploying on
  an unknown state.
- Two broken docs links, found by the strict docs build: the Library evolution test cases pointed at a gitignored
  test output, and Contributor self-hosting at `Cambium Tooling.launch`, since renamed `Cambium-Tooling.launch`.

## Before 1.0.0: the private 4.2.x releases

These were published only to this repository's GitHub Packages registry, which needs a token to read. 1.0.0
follows 4.2.3 in the git history; the reset renumbers it, nothing more.

## [4.2.3] — 2026-10-06

### Fixed
- **`VersionCopier.copyXMIIDs` threw instead of reporting when a graph is in no resource.** The
  method falls into an `else` branch whenever either side is not an `XMIResource`, and that branch
  exists to log why the XMI ids could not be carried over. It built its message with
  `original.eResource().getURI()`, which is a `NullPointerException` whenever the source is in no
  resource at all — and that is the ordinary case for an in-memory upgrade, since
  `IMigrator.migrate(EObject, Monitor)` takes an object rather than a resource. The effect was a
  migration failing in its *reporting* path after `copy()` and `copyReferences()` had both
  succeeded. The branch now names the side and says either which resource is not an `XMIResource` or
  that the object is in no resource, and copies no ids either way.

### Changed
- **EMF Edit layer aligned to the 2.43.0 train.** `org.eclipse.emf.edit` (2.23.0) and
  `org.eclipse.emf.ecore.edit` (2.15.0) are now managed in `emodel-parent` alongside the core and
  codegen artifacts, so generated `*.edit`/`*.editor` code compiles against a coherent,
  Central-resolvable set. The niche `org.eclipse.emf.ecore.change.edit` (2.10.0) is not published to
  Maven Central, so it stays a p2-mirror-only satellite and is intentionally left unmanaged — the
  default build remains Central-only.

## [4.2.1] — 2026-09-19

The first **published** release (to this repository's GitHub Packages Maven registry). It bundles the
4.2.0 baseline described below with the production-readiness work (PR-1 … PR-11 and large-model safety).

### Added
- **Large-model safety: cancellation + pre-flight size guard** — a chained upgrade now honours its
  `Monitor`: `setCanceled(true)` stops it at the next checkpoint (between version steps, before load/save)
  with a `MigrationCancelledException` instead of running the whole chain; `BatchUpgrader` stops between (and
  during) files on a cancelled `Options.monitor`. A `ResourceBudget` size guard refuses or warns on an
  instance larger than a configurable limit *before* the full-DOM load — `batch-upgrade`/`SingleUpgradeCli`
  gain `--max-bytes <n>` and `--on-oversize refuse|warn`, and `SingleUpgradeCli --measure-heap` reports the
  run's approximate peak heap so a limit can be sized from measurement. The engine remains full-DOM/in-memory
  (not out-of-core); see `docs/EModel-Large-Models.md` for the memory model, limits, and the partitioned/
  out-of-core follow-up.
- **Non-XMI instance formats** — a format-agnostic migration entry point,
  `EModelEvolutionModelUpgrader.upgrade(EObject, EModel, EModel, Monitor)`, upgrades an already-loaded object
  and returns the upgraded object, leaving load/save to the caller's `Resource.Factory`. The same migration
  therefore runs over any EMF-supported serialization — XMI, EMF **binary** (`BinaryResourceImpl`), JSON (with
  an EMF-JSON factory), or a custom factory — because the copier chain operates purely on `EObject`s.
  `findEModelForInstance(EObject)` resolves the source version from a loaded object's nsURI (the byte-peeking
  version detection is XML-only). Demonstrated by `MultiFormatUpgradeTest` (a binary instance upgrades
  data-equivalently to the in-memory path). See `docs/EModel-Instance-Formats.md`.
- **Example content provenance** — `docs/EModel-Example-Provenance.md` records that the worked examples and
  test corpus use the in-house `http://www.humanfactor.com/Library` model (no third-party license), while the
  brown-field *Extended Library* on-ramp is derived from Eclipse EMF's `org.eclipse.emf.examples.library`
  sample and carries EPL-2.0 provenance (now attributed at the source).
- **Migration scenario breadth + per-step test scaffolding** — the `MigrationScenario` taxonomy gains three
  first-class kinds: `feature-deletion` (name-matching drops an unmatched feature *silently* — the stub is
  where you make the loss intentional or salvage the value), `split-one-to-many` (one source object fans out
  into several target objects, stubbing `copyContainment`), and `cross-model-reference-rewrite` (re-point a
  non-containment reference across models, stubbing `copyReference`). `new-migrator` now also scaffolds a
  runnable, isolated JUnit test per migrator (`-Demf.generateTest`, on by default; `-Demf.testOutputDirectory`)
  that asserts the step declares the exact source/target nsURIs — catching a transposed/wrong-version wiring
  bug that would otherwise silently skip the step. The schema-level `check-coverage`
  (`MigrationCoverageEngine`) already flags a changed feature the copier never mentions.
- **Observability: run ids, machine-readable metrics, audit trail** — every batch run is stamped with a
  correlation id (`run-<UTC instant>-<hex>`, echoed in the log, the manifest, and the report) and writes a
  machine-readable JSON audit record (`run-audit.json`: run id, start/finish, counts, per-file outcome;
  `--audit <file>` / `--no-audit`). A new `MetricsExporter` renders `MigrationMetrics` and
  `BatchUpgradeReport` as JSON or CSV for a dashboard/pipeline; `SingleUpgradeCli --metrics <file>` exports
  a run's per-step timing. Handled, recovered conditions on the migration path now log at WARN rather than
  ERROR. See [`docs/EModel-Observability.md`](docs/EModel-Observability.md).
- **Verified backup + restore** — `batch-upgrade --backup` now records each backed-up file's SHA-256 in
  a `backup-manifest.tsv` and verifies the copy before overwriting the original (a source whose backup
  can't be verified is failed, never overwritten). The new `RestoreCli` restores the exact pre-upgrade
  bytes from a backup directory and verifies them against the manifest — a one-command rollback.
- **Structured batch failures + dead-letter sink** — a batch failure is now a `BatchFailure` record
  (category: LOAD/MIGRATION/VALIDATION/IO, exception type, message, and the validation `Diagnostic`
  when applicable) rather than a bare string. `BatchUpgrader` gains `--dead-letter <dir>` (each failed
  input is copied aside with a `.error.txt` diagnosis) and `--abort-on-failure` (stop instead of
  isolating). `BatchUpgradeReport.getFailures()` exposes the structured records; `getFailed()` is
  retained.
- **Instance-level migration verification** — a `MigrationInvariant` SPI plus a built-in
  `ReferentialIntegrityInvariant` (no dangling references left behind), run by `MigrationValidator`
  under the existing `ValidationPolicy` (a violation is an error `STRICT` isolates and `WARN` logs).
  The examples' data-equivalence check is promoted into a reusable `InstanceComparison` API
  (structural equality up to set-order, plus data-equivalence).
- **Two worked example projects** (`examples/library-dynamic-example`,
  `examples/library-generated-example`): the same Library model evolved `0.5.0 → 2.4.0` two ways —
  reflective/`.ecore`-only vs. type-safe/generated — sharing one corpus and one companion tutorial
  (`docs/EModel-Example-Walkthrough-Tutorial.md`). Each has a golden-verified acceptance test.
- **`SingleUpgradeCli`** — a single-instance command-line entry point (sibling to `BatchUpgradeCli`)
  that upgrades one instance to the tip and prints the per-instance `MigrationMetrics` (versions
  traversed, object count, per-step timing) and validation summary, with a live progress monitor.
- **Recoverable batch upgrades** — `BatchUpgrader` now writes every output atomically (temp file +
  atomic rename) and adds `--dry-run`, `--resume`, `--backup <dir>`, and a machine-readable run
  manifest (`upgrade-manifest.tsv`) recording each file's outcome.
- **`SecureXml`** hardening utility, wired into every place the framework parses an instance
  (version detection, EMF load, classpath scanning): DOCTYPE declarations disallowed, external
  entities and external-DTD loading off, secure processing on — closing XXE and entity-expansion
  (billion-laughs) vectors for untrusted instances.
- **Production-readiness roadmap** (`docs/EModel-Production-Readiness-Roadmap.md`) tracking the
  remaining work to make the framework adoptable (PR-1 … PR-11).

### Changed
- The global discovery registries (`EModelEvolutionRegistry`, `IMigratorRegistry`) are now backed by
  `ConcurrentHashMap`, so concurrent bootstrap/discovery of several evolutions in one JVM cannot
  corrupt the shared maps. The upgrade hot path was already context-scoped (each upgrade resolves off
  its own `EModelEvolution` + `ResourceSet`); see the isolation contract in the versioning policy.
- `UpgradingURIConverter` exposes `getModelUpgrader()` so a caller can read back a run's metrics /
  validator after `createInputStream`.

### Security
- Untrusted-instance XML parsing is hardened against XXE and entity-expansion DoS (see `SecureXml`).

## [4.2.0] — baseline (folded into 4.2.1)

The first version tracked in this changelog; it was never published on its own — its capabilities ship
as part of the first published release, 4.2.1. Established capabilities (not exhaustively re-listed
above): the chained-migration runtime (version detection → per-step copier → validation policy →
metrics), dynamic and generated model support, brown-field adoption and freeze-and-bump, the
authoring tooling (`adopt`, `add-version`, `diff-versions`, `check-coverage`, `new-migrator` with
rename detection, `reconcile-migrator`, `generate-runtime`, `doctor`, `lineage-doc`), the Eclipse
tooling (wizards, Lineage view, marker quick-fixes, batch-upgrade launch), the Maven archetype, the
Tycho feature + p2 update site, and the batch/single CLIs.

[Unreleased]: https://github.com/sdybiec/Cambium/compare/v2.3.2...HEAD
[2.3.2]: https://github.com/sdybiec/Cambium/compare/v2.3.1...v2.3.2
[2.3.1]: https://github.com/sdybiec/Cambium/compare/v2.3.0...v2.3.1
[2.3.0]: https://github.com/sdybiec/Cambium/compare/v2.2.0...v2.3.0
[2.2.0]: https://github.com/sdybiec/Cambium/compare/v2.1.1...v2.2.0
[2.1.1]: https://github.com/sdybiec/Cambium/compare/v2.1.0...v2.1.1
[2.1.0]: https://github.com/sdybiec/Cambium/compare/v2.0.0...v2.1.0
[2.0.0]: https://github.com/sdybiec/Cambium/compare/v1.3.0...v2.0.0
[1.3.0]: https://github.com/sdybiec/Cambium/compare/v1.2.1...v1.3.0
[1.2.1]: https://github.com/sdybiec/Cambium/compare/v1.2.0...v1.2.1
[1.2.0]: https://github.com/sdybiec/Cambium/compare/v1.1.0...v1.2.0
[1.1.0]: https://github.com/sdybiec/Cambium/compare/v1.0.0...v1.1.0
[1.0.0]: https://github.com/sdybiec/Cambium/compare/v4.2.3...v1.0.0
[4.2.3]: https://github.com/sdybiec/Cambium/compare/v4.2.1...v4.2.3
[4.2.1]: https://github.com/sdybiec/Cambium/releases/tag/v4.2.1
