# EModel Framework — Design Specification

> **Status:** Forward design specification (implement-from-scratch)
> **Audience:** Developers implementing the framework
> **Scope:** Metamodel · Runtime upgrade pipeline · EPackage resolution · Developer workflow
> **Level:** Architecture overview with diagrams

---

## 1. Purpose

The **EModel framework** reduces the migration effort caused by the *evolution of
Ecore models*. As an Ecore model changes across releases (attributes renamed, added,
removed; classes restructured), previously persisted **model instances** become
invalid against the newer metamodel. EModel makes those old instances loadable again
by **transparently upgrading them in memory** to the current model version at load
time.

EMF raises the level of abstraction over Java; **EModel raises the level of
abstraction over EMF persistence and upgrade.** EMF scatters model configuration
across many artifacts (generated code, `genmodel`, plugin registrations, resource
factories, content-type declarations) and stops metamodeling at the `EPackage`
level — it has no first-class entity for *a collection of interdependent EPackages
that evolve over time*.

EModel fills that gap: it is **itself an EMF model** (`emodel.ecore`) that captures,
in one place, all components, artifacts, and metadata describing how a family of
EPackages evolves through discrete versions — and the **chain of migrators** needed
to upgrade any older instance to any newer version.

### 1.1 Core Value

By explicitly declaring the migration path, the framework can upgrade **any older
version to any newer version** by chaining single-step migrators. The developer
maintaining the model only writes the *delta* logic between two adjacent
versions — everything unchanged is copied automatically.

---

## 2. Goals & Non-Goals

### Goals
- **Transparent, read-through upgrade:** loading an old instance silently yields the
  target (default: most-recent) version. No caller code changes.
- **Version-path choreography:** upgrade by chaining one-step migrators along an
  explicit linear lineage.
- **Content-type-driven identity:** determine an instance's version from its
  *content* (embedded nsURI), not its file extension.
- **Registry isolation:** hold multiple versions — and both **dynamic** and
  **generated** forms of the same version — simultaneously, without touching EMF's
  global registries.
- **Minimal-delta migrators:** a `Copier`-based migrator so developers only code
  where source and target differ.

### Non-Goals
- **No automatic downgrade.** Upgrade runs forward on its own; save always writes the target format. Going
  back is opt-in, per step: a version with an *inverse step* can be rolled back or exported to the version
  before it, with every value it cannot carry back reported (see [Rolling back and exporting](EModel-Downgrade.md),
  new in 2.3.0); a version with none cannot be gone back past.
- **No branching lineage.** Version lineage is a strict linear chain.
- **No automatic delta inference.** Structural differences requiring semantic
  decisions are coded by the migration developer.

---

## 3. Terminology

| Term | Meaning |
|------|---------|
| **EModelEvolution** | Root container. The whole evolution history of one model family. |
| **EModel** | One *version* of the model family. Has its own `versionId`, dependent EPackages, resource descriptor, and migrator. |
| **EPackageEvolution** | The evolution history of a *single* `EPackage` (identified by `packageId`) across versions. |
| **VersionedEPackageDescriptor** | A specific EPackage at a specific version, in **dynamic** or **generated** form. Acts as a lazy `EPackage.Descriptor`. |
| **Root EPackage** | The one designated package whose lineage drives the version chain. |
| **Migrator** | The one-step bridge from an EModel to its immediate successor (`nextEModel`). |
| **VersionCopier** | `EcoreUtil.Copier` subclass backing a migrator; copies unchanged structure, developer overrides the deltas. |
| **VersionIdentifier** | `major.minor.patch` (versionNumber.releaseNumber.modificationNumber) with strict multi-decimal ordering. |
| **Content Type** | EMF-registered content-type ID that embeds the version, e.g. `http://rowtown.org/RML/1.4.0`. **1:1** with a root nsURI and with an EModel. |

---

## 4. The EModel Metamodel

`emodel.ecore` is the design-time model the developer *instantiates* to describe a
model family's evolution. The runtime reads that instance to choreograph upgrades.

### 4.1 Structural Overview

```mermaid
classDiagram
    class EModelEvolution {
        +String name
        +findEPackageDescriptor(packageId, versionId, type)
        +findEModel(versionId)
        +findEModel(contentType)
        +mostRecentEModelVersion : EModel «derived»
    }
    class EModel {
        +VersionIdentifier versionId
        +getRootEPackage()
        +getLoadOptions()
    }
    class EPackageEvolution {
        +String packageId
        +findEPackageDescriptor(versionId, type)
    }
    class VersionedEPackageDescriptor {
        <<abstract>>
        +VersionIdentifier versionId
        +String nsURI
        +loadEPackage()
    }
    class DynamicEPackageDescriptor {
        +URI ecoreFileURI
    }
    class GeneratedEPackageDescriptor {
        +URI genModelURI
        +String packageImplClassName
    }
    class Migrator {
        +migrate(sourceEObject, monitor)
        +String sourceEModelPackageURI
        +String targetEModelPackageURI
    }
    class ResourceDescriptor {
        <<abstract>>
        +String contentType
        +factoryDescriptor
    }
    class ContentHandlerDescriptor {
        <<abstract>>
        +String[] handledFileExtensions
    }
    class NamespaceURIFormatter {
        +String nsURIFormat
        +formatURI(schemeAndHost, versionId, packageId)
    }

    EModelEvolution "1" o-- "1..*" EModel : models
    EModelEvolution "1" o-- "1..*" EPackageEvolution : packageEvolutions
    EModelEvolution "1" o-- "*" ResourceDescriptor : resourceDescriptors
    EModelEvolution "1" o-- "*" ContentHandlerDescriptor : contentHandlers
    EModelEvolution "1" o-- "*" OptionKey : optionKeys

    EModel "1" o-- "1" Migrator : migrator
    EModel "*" --> "*" VersionedEPackageDescriptor : dependentEPackages
    EModel "1" --> "1" ResourceDescriptor : resourceDescriptor
    Migrator --> "1" EModel : nextEModel

    EPackageEvolution "1" o-- "*" DynamicEPackageDescriptor
    EPackageEvolution "1" o-- "*" GeneratedEPackageDescriptor
    EPackageEvolution "1" o-- "1" NamespaceURIFormatter

    VersionedEPackageDescriptor <|-- DynamicEPackageDescriptor
    VersionedEPackageDescriptor <|-- GeneratedEPackageDescriptor
    ResourceDescriptor <|-- DynamicResourceDescriptor
    ResourceDescriptor <|-- GeneratedResourceDescriptor
    ContentHandlerDescriptor <|-- FixedContentHandlerDescriptor
    ContentHandlerDescriptor <|-- PatternContentHandlerDescriptor
```

### 4.2 Two Orthogonal Axes

The metamodel separates **versions of the family** from **versions of a package**:

- `EModel` (via `EModelEvolution.models`) is the **per-version** view: "everything
  version 1.4.0 needs to load and be migrated to 1.5.0."
- `EPackageEvolution` (via `EModelEvolution.packageEvolutions`) is the
  **per-package** view: "every version of package `RML`, in dynamic and generated
  form." Each `EModel.dependentEPackages` reference points into these descriptors.

```mermaid
graph LR
    subgraph "Per-version axis (models)"
      M14["EModel 1.4.0"] --> M15["EModel 1.5.0"] --> M16["EModel 1.6.0"]
    end
    subgraph "Per-package axis (packageEvolutions)"
      PE["EPackageEvolution: RML"]
      PE --> D14["Dyn RML 1.4.0"]
      PE --> D15["Dyn RML 1.5.0"]
      PE --> G16["Gen RML 1.6.0"]
    end
    M14 -. dependentEPackages .-> D14
    M15 -. dependentEPackages .-> D15
    M16 -. dependentEPackages .-> G16
```

### 4.3 Key Classifiers (contracts to implement)

**`EModelEvolution`** — root. Lookup services the runtime relies on:
- `findEModel(versionId)` / `findEModel(contentType)` → the matching `EModel`.
- `findEPackageDescriptor(packageId, versionId, type)` → delegates to the matching
  `EPackageEvolution` (see §7).
- `mostRecentEModelVersion` (derived) → the `EModel` with the greatest `versionId`;
  the default upgrade target.

**`EModel`** — one version. Owns its `migrator` (containment, one-step to
`nextEModel`), its `resourceDescriptor` (content type + serialization options), and
its `dependentEPackages` (the descriptors resolving its nsURIs).

**`EPackageEvolution`** — one package's history. Holds `dynamicEPackageDescriptors`
and `generatedEPackageDescriptors`, plus a `NamespaceURIFormatter` for computing
version-stamped nsURIs.

**`VersionedEPackageDescriptor`** (abstract) — a lazy handle to one EPackage at one
version. `loadEPackage()` materializes the `EPackage` on demand; the descriptor
itself is registered as an `EPackage.Descriptor` so loading is deferred until first
use.
- `DynamicEPackageDescriptor` — loads an `EPackage` from an `.ecore` file
  (`ecoreFileURI`).
- `GeneratedEPackageDescriptor` — loads the generated `EPackage` Java singleton
  (via `genModelURI` / `packageImplClassName`).

**`Migrator`** — one-step transform. `migrate(sourceEObject, monitor)` returns the
successor-version `EObject`. `sourceEModelPackageURI` / `targetEModelPackageURI` are
**redundant lookup metadata** (mirroring `sourceEModel` / `nextEModel`).

**`ResourceDescriptor`** (abstract) — how a version is (de)serialized: `contentType`,
`factoryDescriptor`, and `serializationOptions`. `Dynamic`/`Generated` subtypes
select a dynamic (XML/XMI) vs generated resource factory.

**`ContentHandlerDescriptor`** (abstract) — declarative content-type detection:
- `FixedContentHandlerDescriptor` — a literal `nsURI`.
- `PatternContentHandlerDescriptor` — an `nsURIPattern` (regex) matched against the
  bytes read from the stream head.

**`NamespaceURIFormatter`** — builds a version-stamped nsURI from parts (see §9).

**`OptionKey` / `SerializationOption`** — typed EMF load/save options (see §8).

---

## 5. Version Identity & Lineage

`VersionIdentifier` = `versionNumber.releaseNumber.modificationNumber`
(e.g. `1.4.0`), positive integers, missing tokens default to `0`. Ordering is
strict multi-decimal (`isGreaterThan`), the same rule the upgrader uses to decide
when to stop.

**Lineage is a strict linear chain, forward-only.** Each `EModel` has exactly one
successor via `Migrator.nextEModel`. There is no branching or merging.

```mermaid
graph LR
    V100["EModel 1.0.0"] -->|migrator.nextEModel| V140["EModel 1.4.0"]
    V140 -->|migrator.nextEModel| V150["EModel 1.5.0"]
    V150 -->|migrator.nextEModel| V160["EModel 1.6.0 (most recent)"]
    V160 -.->|migrator absent / nextEModel null| STOP((end))
```

The upgrader walks `nextEModel` while `targetVersionId.isGreaterThan(sourceVersionId)`.
The number of steps = number of migrators traversed (used for progress reporting).

---

## 6. Content-Type-Based Loading & Detection

File extensions are an unreliable heuristic when a model spans multiple EPackages
and strict registry control is required. Instead, the framework uses **EMF content
handlers** that read the first bytes of the stream to extract the embedded nsURI and
map it to a **content-type ID**.

**Invariant — the identity triangle (1:1:1):**

```mermaid
graph TD
    NS["root nsURI<br/>http://rowtown.org/RML/1.4.0"]
    CT["content type ID<br/>http://rowtown.org/RML/1.4.0"]
    EM["EModel 1.4.0"]
    NS <-->|content handler regex| CT
    CT <-->|findEModel contentType| EM
    EM <-->|versionId| NS
```

Because the content type **embeds the version**, detecting the content type *is*
detecting the version. The two `ContentHandlerDescriptor` flavors let the modeler
declare this mapping either by a fixed nsURI or by a regex pattern that captures the
version-stamped family of nsURIs at once.

---

## 7. EPackage Resolution: Dynamic vs Generated, and Registry Isolation

### 7.1 The problem with EMF globals

EMF's global `EPackage.Registry.INSTANCE` keys packages by nsURI and holds **one**
descriptor per nsURI — you cannot register both the dynamic and generated form of
the same package, nor easily juggle many versions. Model evolution needs exactly
that: e.g. **generated** package for the newest version, **dynamic** packages for
older versions — so only one copy of generated Java code is maintained and Java
package-name conflicts are avoided.

### 7.2 Isolation strategy

**The framework never mutates EMF's global registries.** Each working `ResourceSet`
carries its own `EPackage.Registry` and `Resource.Factory.Registry`, populated only
with the descriptors relevant to the content types it must handle. Globals are used
only as a *fallback delegate*, never written to.

```mermaid
graph TD
    subgraph "Per-ResourceSet (isolated, writable)"
      PR["Package Registry<br/>nsURI → VersionedEPackageDescriptor"]
      FR["Factory Registry<br/>contentType → Factory.Descriptor"]
      CH["Content Handlers (front of list)"]
    end
    subgraph "EMF Globals (read-only fallback)"
      GPR["EPackage.Registry.INSTANCE"]
      GFR["Resource.Factory.Registry.INSTANCE"]
    end
    PR -.delegates on miss.-> GPR
    FR -.delegates on miss.-> GFR
```

- Descriptors are registered as **lazy** `EPackage.Descriptor`s, so a version's
  `EPackage` is only materialized when a stream of that content type is actually
  loaded.
- A per-content-type `ResourceSet` (one restricted to the exact content types of a
  single upgrade step) guarantees the parser picks the intended package form.

### 7.3 Dynamic-vs-generated selection is a property of the EModel

Which form (dynamic or generated) a version resolves to is fixed **per EModel** via
which descriptors its `dependentEPackages` point at. Lookup:

```text
EModelEvolution.findEPackageDescriptor(packageId, versionId, type):
    for each EPackageEvolution pe in packageEvolutions:
        if packageId == pe.packageId:
            d = pe.findEPackageDescriptor(versionId, type)   # dynamic|generated list
            if d != null: return d
    return null
```

Typical policy: newest `EModel` → `GeneratedEPackageDescriptor`s; older `EModel`s →
`DynamicEPackageDescriptor`s. Because the migrator has **both** source and target
EModels active at once, a single step can legitimately move data *between* a dynamic
and a generated form of the same version.

---

## 8. Serialization Options

`OptionKey` defines a typed, reusable EMF option (name, literal, `dataType`, and
`loadOption`/`saveOption` flags). `SerializationOption` binds a key to a value on a
`ResourceDescriptor`. The enums `LoadOptionKeyType` / `SaveOptionKeyType` enumerate
the standard EMF XML/XMI option literals.

At runtime the resource set / upgrader partitions a descriptor's serialization
options into a **load-options map** and a **save-options map** (by the key's
`loadOption` / `saveOption` flags), typing each value via `valueObject`, and applies
them to `Resource.load` / `Resource.save`.

---

## 9. Namespace URI Formatting

`NamespaceURIFormatter.formatURI(schemeAndHost, versionId, packageId)` composes a
version-stamped nsURI using a `MessageFormat` template `nsURIFormat`
(default `{0}/{1}/{2}` → `schemeAndHost / packageId / versionId`):

```text
formatURI("http://rowtown.org", 1.4.0, "RML") -> "http://rowtown.org/RML/1.4.0"
```

The reverse direction — extracting `packageId` and `versionId` *from* an nsURI — is
done by content-handler / metadata-extractor regexes (the formatter documents the
two canonical layouts: version-last and version-middle). This pairing keeps nsURI
construction and parsing symmetric.

---

## 10. The Runtime Upgrade Pipeline

The developer-facing entry point is **`UpgradingResourceSet`**. Loading a resource
through it transparently upgrades any old instance. Upgrading is a **pipeline of
streams** wired through EMF `URIHandler`s and a custom `URIConverter`.

### 10.1 Component collaboration

```mermaid
graph TD
    APP["Client: resourceSet.getResource(uri).load()"] --> URS["UpgradingResourceSet"]
    URS -->|installs| UUC["UpgradingURIConverter"]
    URS -->|isolated registries| REG["Package + Factory Registries"]
    UUC -->|createInputStream| CD["Content detection<br/>(content handlers)"]
    CD --> UP["EModelEvolutionModelUpgrader"]
    UP -->|per step| MIG["Migrator.migrate()"]
    MIG --> VC["VersionCopier (EcoreUtil.Copier)"]
    UP -->|upgraded stream| UUC
    UUC -->|target-format stream| PARSE["EMF parser builds target EObject"]
```

### 10.2 `UpgradingResourceSet` responsibilities (init)

1. Install a **private** `ResourceFactoryRegistryImpl` (so it does *not* delegate to
   the global factory registry).
2. Populate the isolated **package registry** with each version's
   `VersionedEPackageDescriptor`s (keyed by nsURI, lazy).
3. Populate the isolated **factory registry** with each version's
   `contentType → factoryDescriptor`.
4. Build a `URIConverter` = `UpgradingURIConverter` over the desired `URIHandler`s
   plus the declared `ContentHandlerDescriptor`s (added to the *front* so they take
   precedence).
5. Merge the most-recent version's load/save options into the resource set's load
   options.
6. `createResource(uri)` defaults new resources to the **most-recent** content type
   (new data is always written in the newest format).

### 10.3 `UpgradingURIConverter.createInputStream` (the interception point)

```text
inputStream        = super.createInputStream(uri)          # raw bytes
sourceContentType  = contentDescription(uri)               # detect version from content
if upgrader.needsUpgrade(sourceContentType):               # target > source ?
    targetContentType = option OPTION_TARGET_MODEL_CONTENT_TYPE
                        ?? upgrader.getMostRecentContentType()
    inputStream = upgrader.upgradeModel(inputStream,
                     sourceContentType, targetContentType, monitor)
return inputStream    # parser now sees target-format bytes
```

Progress is reported through an EMF `Monitor`: one unit to read the source, one unit
per upgrade step, one unit to read the upgraded result.

### 10.4 `EModelEvolutionModelUpgrader.upgradeModel` (the chain walk)

```mermaid
sequenceDiagram
    participant UUC as UpgradingURIConverter
    participant UP as ModelUpgrader
    participant RS as per-step ResourceSet
    participant MIG as Migrator
    UUC->>UP: upgradeModel(stream, uri, srcCT, tgtCT, monitor)
    UP->>RS: new ResourceSet limited to srcCT
    RS-->>UP: sourceEObject (loaded under uri, other documents not loaded)
    loop while targetVersionId > sourceVersionId
        UP->>MIG: migrate(sourceEObject, subMonitor)
        MIG-->>UP: upgradedEObject (next version)
        Note over UP: advance source and sourceEModel to the migrated result
    end
    UP->>RS: new ResourceSet limited to tgtCT
    UP->>RS: save upgradedEObject with target save-options
    RS-->>UP: byte[] (target format)
    UP-->>UUC: InputStream over upgraded bytes
```

Key points:
- Each step uses a `ResourceSet` **restricted to the exact content type** in play,
  so package resolution is unambiguous (dynamic vs generated as declared).
- The document is loaded and saved under the caller's URI, and a reference to another
  document is kept as an unresolved proxy, translated to each next version and written
  back as it was read. `setUnresolvedReferences(REMOVE)` restores the 1.0 behaviour,
  which pruned dangling references after loading.
- A step that fails is named: the `ModelEvolutionException` carries its from and to
  versions and migrator, and `MigrationMetrics` records the failure.
- The loop is driven purely by `versionId` comparison + `migrator.nextEModel`; a
  missing successor or migrator is a `ModelEvolutionException`.
- The final `EObject` is re-serialized in the **target** content type and returned as
  a fresh stream for the outer parser.

---

## 11. Migrator Authoring Model (`VersionCopier`)

A migrator must hold **both** the source and target model instances in memory while
transforming one into the other. Because adjacent versions are usually very similar,
the base migrator is a **modified `EcoreUtil.Copier`** (`VersionCopier`): it copies
everything structurally identical automatically, so the developer only codes the
*deltas*.

### 11.1 What `VersionCopier` provides

- **Cross-version target resolution:** for each source `EClass` /
  `EStructuralFeature`, find the corresponding element in the *target* package by
  matching `packageId` across `EPackageEvolution`s (handles root **and** dependent
  sub-packages).
- **Reference handling:** copies non-container references; skips parent uplinks;
  supports `FeatureMap`s, with entries of references, attributes and mixed-content text. An entry whose
  feature has no counterpart, or an attribute's whose type changed, is left out; `finalize` can add it.
- **`copyXMIIDs()`:** preserves XMI IDs from source to copied objects.
- **Problem collection:** accumulates errors/warnings instead of failing fast.

### 11.2 Developer extension points

To author a migration step, subclass `VersionCopier` and implement:

| Hook | Purpose |
|------|---------|
| `getMatchingTargetEClass(targetEPackage, sourceEClass)` | Map a source class to its target class (rename/move logic here). |
| `getMatchingTargetEStructuralFeature(targetEPackage, sourceFeature)` | Map a source feature to its target feature. |
| `getMetadataExtractor()` | Extract `packageId` / `versionId` from an nsURI. |
| `finalize(sourceEObject, copiedEObject)` | Post-copy fix-ups for changes the Copier can't express structurally. |

The developer overrides these **only where the two versions differ**; everything
else is copied by the base class.

```mermaid
graph TD
    SRC["source EObject (v_n)"] --> VC["VersionCopier subclass"]
    VC -->|copy structure| CP["copied EObject (v_n+1)"]
    VC -->|getMatchingTargetEClass / Feature| MAP["delta mapping"]
    VC -->|copyReferences / copyXMIIDs| REFS["refs + IDs"]
    VC -->|finalize| FIN["semantic fix-ups"]
    CP --> OUT["target EObject (v_n+1)"]
```

---

## 12. Error Handling

| Exception | Raised when |
|-----------|-------------|
| `ModelEvolutionException` | No EModel for a content type; broken chain (missing `nextEModel` / migrator); nothing to upgrade. |
| `ResourceLoadException` | Source instance fails to parse/load (carries diagnostics + version). |
| `VersionedEPackageException` | An EPackage cannot be resolved/loaded for a descriptor. |
| `VersionException` | Malformed `VersionIdentifier` string. |

`UpgradingURIConverter` wraps these as `IOException` so they propagate through the
standard EMF `Resource.load` contract while preserving the cause.

---

## 13. Developer / Modeler Workflow

To add version **N+1** to an evolving model family:

```mermaid
graph TD
    A["1. Author metamodel v_N+1<br/>(.ecore, optionally generate code)"]
    B["2. Add EPackageDescriptor(s)<br/>dynamic and/or generated to EPackageEvolution"]
    C["3. Add EModel v_N+1<br/>versionId + dependentEPackages + ResourceDescriptor(contentType)"]
    D["4. Wire predecessor's Migrator.nextEModel -> EModel v_N+1"]
    E["5. Implement Migrator = VersionCopier subclass<br/>(only the deltas)"]
    F["6. Declare ContentHandlerDescriptor mapping nsURI<->contentType"]
    G["7. Load old instances through UpgradingResourceSet -> auto-upgraded"]
    A --> B --> C --> D --> E --> F --> G
```

The client then simply loads through `UpgradingResourceSet`; no per-version client
code is required.

---

## 14. Component Responsibility Summary

| Component | Responsibility |
|-----------|----------------|
| `EModelEvolution` (instance) | Declarative source of truth: versions, packages, migrators, content handlers, options. |
| `UpgradingResourceSet` | Public entry point; installs isolated registries + upgrading converter; defaults writes to newest format. |
| `UpgradingURIConverter` | Intercepts stream creation; detects source content type; triggers upgrade; reports progress. |
| `EModelEvolutionModelUpgrader` | Walks the linear chain; loads source, runs each migrator, re-serializes to target. |
| `EModelEvolutionResourceSet` | Per-content-type isolated registries layered over (never mutating) EMF globals. |
| `Migrator` / `VersionCopier` | One-step, delta-only data transform with both versions in memory. |
| `NamespaceURIFormatter` | Symmetric nsURI construction (parsing done by content-handler regexes). |

---

## 15. Implementation Steps Plan

**Phase 1 — Metamodel foundation**
1. Finalize `emodel.ecore`; generate the EModel model code (interfaces + impls +
   factory + package).
2. Implement `VersionIdentifier` (parse, ordering, equality) and its exceptions.
3. Implement the derived `mostRecentEModelVersion` and the `findEModel` /
   `findEPackageDescriptor` operations.

**Phase 2 — EPackage resolution & registry isolation**
4. Implement `VersionedEPackageDescriptor.loadEPackage()` for dynamic (`.ecore`) and
   generated (Java singleton) forms; expose each as a lazy `EPackage.Descriptor`.
5. Implement `EModelEvolutionResourceSet`: isolated package + factory registries,
   fallback-only delegation to globals, per-content-type filtering.
6. Implement `NamespaceURIFormatter` + the metadata extractor (nsURI ⇄ packageId /
   versionId).

**Phase 3 — Content-type detection**
7. Implement `Fixed` / `Pattern` `ContentHandlerDescriptor` → EMF `ContentHandler`
   conversion.
8. Verify content-type detection from stream head across all declared versions.

**Phase 4 — Migration engine**
9. Implement `VersionCopier` (target resolution by `packageId`, reference/FeatureMap
   copy, `copyXMIIDs`, problem collection).
10. Implement the `Migrator` contract and one reference `VersionCopier` subclass as a
    template.

**Phase 5 — Upgrade pipeline**
11. Implement `EModelEvolutionModelUpgrader` (chain walk, per-step isolated resource
    sets, references to other documents kept, target re-serialization, progress).
12. Implement `UpgradingURIConverter` (interception, `needsUpgrade`, target-content-
    type option, progress-monitor streams).
13. Implement `BaseResourceSet` + `UpgradingResourceSet` (registry install, converter
    wiring, load/save option merge, newest-format default).

**Phase 6 — Serialization options & polish**
14. Implement `OptionKey` / `SerializationOption` typing and load/save partitioning.
15. Wire options end-to-end into load and save.

**Phase 7 — Validation**
16. Fixtures: a family with ≥3 versions, mixing dynamic and generated forms.
17. Tests: single-step upgrade, multi-step chain (oldest→newest), dynamic↔generated
    crossover, XMI-ID preservation, error paths (broken chain, unknown content type),
    and "no upgrade needed" pass-through.

---

## Appendix A — End-to-End Load Flow

```mermaid
sequenceDiagram
    actor Client
    participant URS as UpgradingResourceSet
    participant UUC as UpgradingURIConverter
    participant UP as ModelUpgrader
    participant MIG as Migrator(s)
    participant Parser as EMF Parser

    Client->>URS: getResource(uri, true) / load
    URS->>UUC: createInputStream(uri)
    UUC->>UUC: detect sourceContentType (content handlers)
    UUC->>UP: needsUpgrade(sourceContentType)?
    alt needs upgrade
        UUC->>UP: upgradeModel(stream, uri, srcCT, mostRecentCT, monitor)
        UP->>UP: load sourceEObject (isolated RS, under uri)
        loop each version step
            UP->>MIG: migrate(sourceEObject)
            MIG-->>UP: next-version EObject
        end
        UP-->>UUC: upgraded stream (target format)
    else no upgrade
        UUC-->>UUC: pass source stream through
    end
    UUC-->>Parser: target-format stream
    Parser-->>Client: target-version EObject
```
