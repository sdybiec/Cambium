# EModel Architecture & Module Map

Cambium (`com.humanfactor.emf.emodel`) is an EMF model-evolution framework: it migrates persisted
EMF instances across Ecore schema versions. This page orients a developer in the **source tree** —
what each module is, how they layer, and where to go for a given change. For *what the framework
does* and *how to use it*, start with the [Developer On-Ramp](EModel-Developer-On-Ramp.md) and the
[Framework Specification](EModel-Framework-Specification.md); this page is about the code.

New to the vocabulary (`EModelEvolution`, `EModel`, `Migrator`, …)? See the
[Glossary & Object Model](EModel-Glossary.md).

## The one-paragraph model

A model's whole version history is an **`EModelEvolution`**: a chain of **`EModel`** version nodes,
each linked to the next by a **`Migrator`**. You *declare* that lineage with an **`IEvolutionBuilder`**,
the framework *bootstraps* the packages (by an Eclipse plugin registry or a standalone classpath
scan), and at *runtime* an **`UpgradingURIConverter`** upgrades an old instance to the current
version on load by walking the migrator chain one step at a time. Authoring tooling (Maven goals, an
Eclipse UI) scaffolds and checks the lineage; none of it is required at runtime.

## Module layers

Dependencies point **downward** — a module depends only on those in the same or lower layers.

```
  ┌─────────────────────────────────────────────────────────────────────┐
  │ Authoring & IDE (build/design time only — not on the runtime path)   │
  │                                                                       │
  │  ModelForge (external)      emodel-maven-plugin   emodel-archetype    │
  │  (headless EMF codegen)     (goal → engine adapters)  (project gen)   │
  │                                    │                                  │
  │  com.humanfactor.emf.emodel.ui     │   emodel-tools-compare           │
  │  (Eclipse wizards/builder/view)    │   (EMF Compare rename detector)  │
  │                    └───────┬───────┴───────────┬─────────             │
  │                    emodel-tools-core ──────────┘                      │
  │                    (pure-Java authoring engines: *Spec + *Scaffold/   │
  │                     *Engine — scaffold, diff, freeze-and-bump, guard) │
  └─────────────────────────────────────────────────────────────────────┘
  ┌─────────────────────────────────────────────────────────────────────┐
  │ Lineage building & bootstrap                                         │
  │                                                                       │
  │  evolutionbuilder            projectmap / projectmap.standalone       │
  │  (IEvolutionBuilder SPI:      (bootstrap: reconstruct the package/    │
  │   declare the lineage)         migrator registries — Eclipse plugin   │
  │           │                    registry, or standalone classpath scan)│
  │           │        evolutionbuilder.projectmap (bridges the two)      │
  └───────────┼───────────────────────────┬───────────────────────────────┘
  ┌───────────┴───────────────────────────┴───────────────────────────────┐
  │ emodel  — the core                                                     │
  │   • the EModel metamodel (model/emodel.ecore → generated Java)         │
  │   • the runtime upgrade engine (upgrade/…) + per-step copiers          │
  │   • the migrator/evolution registries (registry/…)                    │
  │   • the version & batch-upgrade API (com.humanfactor.emf.upgrade/…)    │
  └────────────────────────────────────────────────────────────────────────┘
```

## Modules at a glance

| Module (dir) | artifactId | Pkg | What it is |
|---|---|---|---|
| `emodel` | `emodel` | bundle | **The core.** EModel metamodel + runtime upgrade engine + copiers + registries + version/batch-upgrade API. Everything else depends on this. |
| `emodel-partitioning` | `emodel-partitioning` | jar | **Out-of-core migration** of a model partitioned by [Tessera](https://sdybiec.github.io/Tessera/), one partition at a time; depends on `emodel` and Tessera. Since 1.1.0; see [Migrating partitioned models](EModel-Partitioned-Migration.md). |
| `evolutionbuilder` | `…emodel.evolutionbuilder` | bundle | The `IEvolutionBuilder` SPI for **declaring a lineage** as an `EModelEvolution`. |
| `projectmap.standalone` | `…util.projectmap.standalone` | bundle | **Standalone bootstrap** — reconstructs the package/migrator registries by scanning `java.class.path` for `plugin.xml`. |
| `projectmap` | `…util.projectmap` | bundle | ProjectMap usable in **both** Eclipse and standalone. |
| `evolutionbuilder.projectmap` | `…evolutionbuilder.projectmap` | bundle | Bridges the evolution builder to the project-map bootstrap. |
| `emodel-tools-core` | `emodel-tools-core` | bundle | **Authoring engines**, pure Java (no Maven/Eclipse): scaffold, schema-diff, freeze-and-bump, coverage/lineage guards, runtime-adapter generation. |
| `emodel-tools-compare` | `emodel-tools-compare` | bundle | EMF Compare-based rename detector — separate so `emodel-tools-core` stays dependency-free. |
| — | — | — | **Headless EMF code generation** from a `.genmodel` (used for the emodel metamodel itself and for user models) is [ModelForge](https://github.com/sdybiec/ModelForge) (`com.humanfactor.modelforge:modelforge-maven-plugin`), which moved out of this reactor; see [EMF-Codegen-Maven-Plugin.md](EMF-Codegen-Maven-Plugin.md). |
| `emodel-maven-plugin` | `emodel-maven-plugin` | maven-plugin | The Maven **goals** (`add-version`, `new-migrator`, `diff-versions`, `freeze-and-bump`, `generate-runtime`, `batch-upgrade`, …) — thin adapters over `emodel-tools-core`. |
| `emodel-archetype` | `emodel-archetype` | maven-archetype | Getting-started project generator. |
| `com.humanfactor.emf.emodel.ui` | `…emodel.ui` | bundle | **Eclipse tooling** — authoring wizards, builder + markers/quick-fixes, lineage view, batch-upgrade launch. Split by concern into `…emodel.ui` (shared infra: `Messages`, `EModelStatus`, `EModelProjectContext`, `EngineProgress`, `EModelImages`), `.nature` (nature + builder + marker resolutions), `.wizards`, `.commands` (handlers, launches, generators), `.preferences`, and `.views`. |
| `test.model.library` | `…test.model.library` | bundle | The Library model bundle (generated packages, per version). |
| `test.model` | `…test.model` | bundle | The versioned **corpus** — ecores, instances, and migrators for every Library version. |
| `test` | `…emodel.test` | jar | The **acceptance harness** (`ModelVersionUpgradeTest`, `ClasspathScanBenchmarkTest`, …) that exercises the whole stack end-to-end. |
| `releng` | `emodel-releng` | pom | Tycho feature / p2 update-site packaging. |

(`emf-p2-mirror` is an adjacent utility, outside the main reactor, for mirroring the EMF/EMF-Compare
p2 dependencies — see its own README.)

## Where do I make a change?

| I want to… | Go to |
|---|---|
| Change the evolution metamodel (add a feature to `Migrator`, etc.) | `emodel/model/emodel.ecore` + `.genmodel`, then regenerate (see below) |
| Change how instances are migrated at runtime | `emodel` → `…emodel.upgrade` (engine) and `…emodel.upgrade.copier` (per-step transform) |
| Change how a lineage is declared | `evolutionbuilder` → `AbstractEvolutionBuilder` and subclasses |
| Change standalone bootstrap / classpath resolution | `projectmap.standalone` |
| Change/add a Maven goal | `emodel-maven-plugin` (mojo) + `emodel-tools-core` (the engine it adapts) |
| Change the Eclipse UI | `com.humanfactor.emf.emodel.ui` |
| Add a corpus version or exercise the stack | `test.model` / `test.model.library` / `test` |

## Runtime data flow (load → upgrade)

1. An app uses an `UpgradingResourceSet` (or installs an `UpgradingURIConverter` on its own
   resource set) built from the model's `EModelEvolution`.
2. `getResource(oldInstanceUri, true)` → the converter **detects the instance's version** by nsURI,
   via the evolution's content handlers.
3. `EModelEvolutionModelUpgrader` **walks the migrator chain**: while the target version is newer,
   follow `sourceEModel.getMigrator().getNextEModel()`, invoke the registered `IMigrator`
   (`CopierMigrator` + `VersionCopier`), feed the result into the next step.
4. The current-version objects are returned; the result is validated per the `ValidationPolicy`.

An N-version jump is N chained single-step copies (see
[Migration Performance](EModel-Migration-Performance.md) for the cost model and how to measure it).
Migrators are found in `IMigrator.Registry` —
populated by the classpath scan, by a generated evolution builder, or (scan-free) from a serialized
`.evolution` file; see the [SE Runtime Integration tutorial](EModel-Runtime-Integration-SE-Tutorial.md).

## Source-level orientation

Each core package now carries a `package-info.java` overview (its Javadoc landing page):

- `com.humanfactor.emf.emodel` — the metamodel vocabulary (`EModelEvolution`/`EModel`/`Migrator`/…)
- `com.humanfactor.emf.emodel.upgrade` — the runtime engine; `…upgrade.copier` — the per-step transform
- `com.humanfactor.emf.emodel.registry` — the migrator/evolution registries + discovery
- `com.humanfactor.emf.upgrade` — the version & batch-upgrade API
- `com.humanfactor.emf.emodel.evolutionbuilder` — the lineage-authoring SPI
- `com.humanfactor.emf.util.projectmap.standalone` — the standalone bootstrap
- `com.humanfactor.emf.tools` — the authoring engines

## Maintaining the emodel metamodel

The types in `com.humanfactor.emf.emodel` are **generated** from `emodel/model/emodel.ecore` +
`emodel.genmodel`, which are the source of truth. To change the metamodel, edit those, then
regenerate:

```
mvn -pl emodel -Pgenerate-model generate-sources
```

EMF JMerge preserves hand-written `@generated NOT` members on regeneration. Do **not** hand-edit the
generated `*Impl` classes as the authoritative change — the next codegen run would reconcile against
a stale model and lose it.
