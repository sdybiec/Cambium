# Library Acceptance Harness — Gap Analysis & Module-Layout Proposal

**Status:** assessment only — nothing implemented. This maps every framework
type the canonical Library test harness needs to its current build status, and
proposes where the artifacts should live and in what order to close the gaps.

## 1. What the harness is

Three jars supplied as a "first draft" of the acceptance test material:

| Jar | Holds | Role |
|-----|-------|------|
| `…emodel.test` | migrators, name-matching copiers, `library.evolution`, evolution builders, JUnit tests (`ModelVersionUpgradeTest`, `LibraryModelManagerTests`) | the **acceptance harness** |
| `…emodel.test.model` | per-version `library.ecore`/`library.genmodel`/`gutenberg.library` + generated `libraryNNN` packages | the **versioned model corpus** |
| `…emodel.test.model.library` | the current (2.3.0) generated model | the **current model** |

It exercises the EMF "Library" model evolving across **9 versions** —
`0.5.0 → 0.6.0 → 1.0.0 → 1.1.0 → 2.0.0 → 2.1.0 → 2.1.5 → 2.2.0 → 2.3.0` — with a
migrator + copier per step, wired through the framework's **own** extension
points (`emodel_evolution`, `emodel_migrator`) in `plugin.xml`. Each version
directory carries the same `gutenberg.library` instance so an upgrade can be run
and its result compared version-to-version.

This is the real end-to-end proof of the framework: "load an old `gutenberg.library`,
walk it forward through every migration, get a current-version model." The
copiers do genuine model surgery — e.g. `LibraryUpgradeNameMatchingCopierV1_0_0`
splits `Writer.name` (`"Abbott, Eleanor Hallowell, 1872-1958"`) into
`firstName`/`lastName`/`birthYear`/`deathYear` and de-duplicates writers,
re-pointing their books. (The `edocument.*` classes are out of scope per your
note.)

## 2. API inventory (verified against the current repo)

The harness references **58** framework types. Cross-checked against
`emodel/src/main/java`:

### 2a. Present and compatible — 32 types ✅

Includes the whole generated metamodel (`EModel`, `EModelEvolution`,
`EModelFactory`, `EModelPackage`, `Migrator`, `OptionKey`, `SerializationOption`,
`ResourceDescriptor`, `VersionedEPackageDescriptor`, the enums), the exceptions
(`VersionException`, `ModelEvolutionException`, `ResourceLoadException`,
`VersionedEPackageException`, `EPackageEvolutionFactoryException`), the
registries (`IMigrator`, `IMigratorRegistry`), the Phase-5 pipeline
(`EModelEvolutionModelUpgrader`, `IModelUpgrader`), and the Phase-4 engine base
(`AbstractMigrator`, `CopierMigrator`, `VersionCopier`, `MetadataExtractor`).

Spot-checked signatures the harness depends on and **confirmed present**:
`VersionIdentifier(int,int,int)`, `AbstractMigrator.setSourceEModelPackageURI(...)`
/ `setTargetEModelPackageURI(...)`.

### 2b. Present but **divergent** — needs rename / move / reshape — 4 types ⚠️

These exist in spirit but the harness won't compile against them as-is. **3 of the
4 are now aligned** (see the alignment step below). The 4th &mdash; the
`UpgradingURIConverter` package move &mdash; was **decided against**: it stays in
`…emodel.upgrade`, so the harness import will be pointed there when the corpus is
adopted.

| Harness expects | Repo had | Fix | Status |
|-----------------|----------|-----|--------|
| `…upgrade.copier.NameMatchingVersionCopier` | `ReflectiveVersionCopier` | adopted the authoritative abstract copier verbatim (rich `copyAttribute` + `mapToDifferent*`); deleted the old one | ✅ done |
| `…packageevolution.factory.metadataextractor.URISegmentMetadataExtractor(int,int,int,String)` | `DefaultMetadataExtractor` | adopted; `MetadataExtractor` is now the authoritative **interface** (`extractVersion` / `extractPackageId` / `extractNsURISchemeAndHostName` / `getNsURI`); `BaseMetadataExtractor` supplies `getNsURI` via new `EPackageUtil.loadEcoreFile`; deleted `DefaultMetadataExtractor` | ✅ done |
| `…emodel.util.EModelEvolutionUtil` | absent | adopted verbatim (save/load evolution + `convertContentHandlerDescriptor`) | ✅ done |
| `com.humanfactor.emf.upgrade.UpgradingURIConverter` | same class in `…emodel.upgrade` | **keep** in `…emodel.upgrade` (decided); repoint the harness import at corpus-adoption time | 🚫 won't move |

### 2c. **Missing** subsystems — net-new — 22 types ❌

Grouped by subsystem, with the phase I'd assign each:

| Subsystem (package) | Types | Purpose | Phase |
|---------------------|-------|---------|-------|
| `…upgrade.contenthandler.*` | ✅ **implemented** — `VersionExtractorContentHandler` (abstract, buffers bytes + SAX-parses the root element; exposes `MODEL_VERSION` / `ROOT_ELEMENT_NAMESPACE`) + `Namespace…` (regex over root nsURI), `SingleAttribute…` (one root attr), `MultipleAttribute…` (major/minor/patch attrs). Own-implementation (not vendored); unit-tested with synthetic XMI. Per-corpus VALID/INVALID assertions validate when the real `gutenberg.library` files land. | Detect the **source version/content type** from bytes (root nsURI or attribute) | **Phase 3** ✅ |
| `…evolutionbuilder.*` | ✅ **new modules** `emodel.evolutionbuilder` (+ `.projectmap`) — `IEvolutionBuilder`, `Abstract/Base/BatchEvolutionBuilder`, `EModelEvolutionBuilderFactory`, `ModelDirectory…Factory`; projectmap module adds `plugin.PluginEPackageEvolutionBuilder` + `PluginXMLScanningEPackageEvolutionBuilderFactory` | Assemble an `EModelEvolution` by scanning the corpus | Phase 7 ✅ |
| `…packageevolution.factory.*` (non-plugin) | ✅ **landed in emodel core** — `VersionedEPackageEvolutionBuilder`, `BatchEPackageEvolutionBuilder`, `directory.{EPackageEvolutionBuilderFactory, ModelDirectory…, Dynamic…, Generated…, AbstractGeneratedManual…}`, `metadataextractor.{RegExMetadataExtractor, UpgradableContentType}`, plus `RegEx` extractor. (`plugin.*` variants land with the projectmap builder module.) | Build `EPackageEvolution`s from a directory tree (or scanned plugins) | Phase 7 (core ✅) |
| `…epackage.util.*` | ✅ **complete** — `EPackageUtil`, `ReflectiveEMFUtils`, `ModelUtils`, `ReflectiveException`, `VersionedEPackageException` all landed | Reflective `eGet/eSet/eAdd/eRemove/eGetAsEObjectList` used heavily by copiers; model load/save/serialize helpers | **Phase 4.1** ✅ done |
| `…partition.*` | `BasicModelPartitioner`, `IURIProvider`, `AbstractURIProvider`, `EClassURIProvider`, `PersistenceResources`, `ModelPartitionerException` (6) | Split a large model across resources on save | new **Phase 8** (independent of upgrade) |
| `…upgrade.AdapterFactoryProvider` | (1) | Supply an `AdapterFactory` for reflective item access | Phase 4.1 |
| `…upgrade.copier.CopierMigratorOrig` | (1) | Legacy copier variant | likely **drop** — confirm |

## 3. Method-level gaps inside "present" types

Even where the *type* exists, the copier's overridable surface differs from what
`BaseLibraryVersionCopier` and the `LibraryUpgradeNameMatchingCopier*` subclasses
call:

- **`copyAttribute(EAttribute, EObject, EObject)`** — ✅ resolved by the alignment
  step: the adopted `NameMatchingVersionCopier` makes `copyAttribute` the primary
  per-attribute override point (falling back to `super.copyAttribute(...)`), with
  name-matching as the default.
- **`error(EPackageEvolutionFactoryException)`** — ✅ resolved: the authoritative
  `Problem` is now an **interface** and `EPackageEvolutionFactoryException
  implements Problem` (with the 4-arg `(…, sourceEObject, targetEObject,
  targetEModel)` constructors the harness copiers use), so `error(Problem)`
  accepts it directly. `UpgradeProblem` was reworked to implement the interface.
- **`targetEModel`** field must remain visible to subclasses (it is today).

These are the substance of the "reshape" in §2b — not a pure rename.

## 4. Proposed module layout

Mirror the jars as three sibling Maven modules under the existing reactor, so the
corpus is versioned in-repo and the harness runs as a normal test build:

```
Cambium/
├─ emodel/                      (framework — exists)
├─ projectmap[.standalone]/     (exists)
├─ emodel.test.model.library/   NEW  current generated model (2.3.0)
│   ├─ model/{library.ecore, library.genmodel, person.ecore, gutenberg.library}
│   └─ src/main/java/…/emodel/test/model/library/**        (generated)
├─ emodel.test.model/           NEW  versioned corpus
│   ├─ model/www.humanfactor.com/Library/<Version>/
│   │     {library.ecore, library.genmodel, gutenberg.library}
│   ├─ model/www.humanfactor.com/Person/1.1.0/…
│   └─ src/main/java/…/emodel/manager/test/model/library050 … library220/  (generated, renamed per version to avoid nsURI clash)
└─ emodel.test/                 NEW  the harness
    ├─ src/main/java/…/migrator/*            (LibraryMigratorV*)
    ├─ src/main/java/…/upgrade/*             (LibraryUpgradeNameMatchingCopierV*)
    ├─ src/{main,test}/…                     (evolution builders + JUnit tests)
    └─ src/main/resources/{plugin.xml, plugin.properties, library.evolution}
```

Notes / open items on layout:
- The per-version generated packages are namespaced `library050 … library220`
  to let all versions coexist on one classpath — keep that convention.
- `library.evolution` is referenced by `plugin.xml`
  (`location="library.evolution"`, `uri=".../Library/2.3.0"`) but is **not
  present in the jars** — it is produced by one of the `*EvolutionBuilder`s.
  Decide whether to check in a static `library.evolution` or generate it in a
  test fixture.
- Acceptance tests are **JUnit 3** (`extends TestCase`, `junit.framework`). Either
  keep the vintage engine (`junit-vintage-engine` on the Surefire classpath) or
  port them to JUnit 5. Recommend the vintage engine first (zero edits to the
  authoritative tests), port later.
- These three modules **cannot build until §2b + §2c land** — adoption is gated
  on the alignment and subsystem phases below.

## 5. Sequenced plan to reach a green harness

Each step is independently buildable; the harness is the acceptance gate at the end.

1. **API alignment (small, corrective).** Rename/move/reshape the four §2b types
   and add the `copyAttribute`/`error` surface from §3. Keeps my Phase 4/5 code
   on the authoritative names. *No new subsystems.*
2. **Phase 4.1 — copier support utils.** `ReflectiveEMFUtils`, `EPackageUtil`,
   `ModelUtils`, `AdapterFactoryProvider`, `EModelEvolutionUtil`. Unblocks every
   `LibraryUpgradeNameMatchingCopier*`.
3. **Phase 3 — content-type / version detection.** The `upgrade.contenthandler.*`
   family, plugging into `UpgradingURIConverter.ContentTypeResolver` (the seam
   left open in Phase 5). Enables transparent load without a caller-supplied
   content type.
4. **Phase 7 — evolution / package-evolution builders.** `evolutionbuilder.*` and
   `packageevolution.factory.{directory,plugin}.*` so an `EModelEvolution` can be
   assembled by scanning the corpus or plugins instead of hand-wiring.
5. **Adopt the corpus & harness modules** (§4) and register `library.evolution`.
6. **Run `ModelVersionUpgradeTest` / `LibraryModelManagerTests`** under the
   vintage engine → the real acceptance gate. (Phase 8 partitioning is only
   needed if those tests exercise `partition.*`; it is otherwise independent and
   can follow.)

## 6. Decisions needed before implementing

- **Vintage JUnit vs port** the acceptance tests (recommend vintage first).
- **`library.evolution`**: check in static vs generate in a fixture.
- **`CopierMigratorOrig`** and the `partition.*` subsystem: in scope for the
  acceptance run, or deferred? (Partitioning looks orthogonal to upgrade.)
- **Regenerate vs vendor** the per-version generated `libraryNNN` packages:
  regenerate headlessly from each version's `.genmodel` (consistent with the
  emodel model-gen setup) or vendor the jar's sources as-is?
