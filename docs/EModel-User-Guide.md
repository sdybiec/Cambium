# Cambium: Overview and User Guide

![Cambium wordmark: Schema evolution for EMF](assets/user-guide/cambium-wordmark-schema-evolution-for-emf.png)

*Evolve EMF schemas without abandoning persisted models.*

![The tree-ring metaphor: history stays intact while the living schema advances. Migrators carry persisted instances forward; rings represent schema versions, not copies of instance data.](assets/user-guide/living-model.svg)

The tree-ring metaphor: history stays intact while the living schema
advances. Migrators carry persisted instances forward; rings represent
schema versions, not copies of instance data.

**Release baseline:** Cambium 2.3.1. The examples use that release. The
guide was first written for 2.1.1 and updated for 2.2.0 (the Sapwood
manifest), 2.3.0 (rolling back and exporting) and 2.3.1, whose fixes the
Maven walkthrough in sections 5 to 10 relies on (see the note in
section 7).

**Audience:** EMF model authors, Java/Eclipse application developers,
build engineers, and operators responsible for migrating existing
instance data. You should understand Ecore, EPackage, EObject, Resource,
and ResourceSet; you need not know Cambium’s internals.

## 1. What Cambium does

An application built on the Eclipse Modeling Framework (EMF) has two
things that evolve at different rates: its **metamodel**, which defines
classes, attributes, references, and constraints, and its **persisted
instances**, which may have been created by a much older release. Simply
regenerating the Java model from a new Ecore does not transform old
data. A renamed class or changed containment can make an old file
unreadable, or worse, readable with missing values.

Cambium is a Java framework and toolchain for changing the schema while
preserving a deliberate upgrade path for persisted instances. It retains
historical Ecores and the transformations connecting them. Given an old
instance, Cambium determines its version, loads it using the appropriate
historical model, and applies successive migrations to reach the current
schema. The application then works with current-version EMF objects.

![Why Cambium exists: a new Ecore alone cannot translate old values and relationships. Cambium resolves the historical schema and executes the defined migration path.](assets/user-guide/schema-problem.svg)

Why Cambium exists: a new Ecore alone cannot translate old values and
relationships. Cambium resolves the historical schema and executes the
defined migration path.

A useful way to think of Cambium is as **schema evolution and data
migration for EMF**, not source-control for instance edits. It does not
replace an EMF editing domain, persistence system, synchronization
engine, or database schema migration product. Its focus is a model’s
schema lineage and the conversion of instances across that lineage.

| **Need**                                      | **Cambium’s role**                                                                                                |
|-----------------------------------------------|-------------------------------------------------------------------------------------------------------------------|
| New model expected to evolve                  | Scaffold a versioned model, retain old schemas, and add migrations as the model changes.                          |
| Existing EMF model with saved data            | Adopt a baseline, preserve old namespace identity where necessary, and establish a forward migration path.        |
| Open older files in a current app             | Install the generated runtime adapter on the ResourceSet.                                                         |
| Upgrade an archive of files                   | Run the batch pipeline against a separate output directory, with validation and per-file reporting.               |
| Migrate models larger than the available heap | Use the optional Tessera-based partitioned migration engine if the model and steps meet its locality constraints. |
| Withdraw a release, or feed an older application | Roll models back, or export copies, through opt-in inverse steps that report every value they cannot carry back (2.3.0). |

The product is named **Cambium**; Java packages and Maven goals retain
the EModel name. For example, Maven’s goal prefix is `emodel:` and the
core artifact is `com.humanfactor.emf:emodel`. See the [repository
README](https://github.com/sdybiec/Cambium/blob/main/README.md)
and [Golden
Paths](GOLDEN-PATHS.md).

## 2. The essential mental model

| **Concept**                 | **Meaning**                                                                                                                           |
|-----------------------------|---------------------------------------------------------------------------------------------------------------------------------------|
| EModelEvolution             | The root descriptor of a model lineage: versions, package histories, resource descriptions, content handlers and associated metadata. |
| EModel                      | A version node describing the packages and resource format required at that version.                                                  |
| EPackageEvolution           | The version history of one Ecore package. A multi-package model can have multiple histories within its lineage.                       |
| VersionedEPackageDescriptor | Locates a generated (compiled) or dynamic (Ecore-only) package for a particular version.                                              |
| Migrator / IMigrator        | The declared edge between versions and its executable implementation, respectively.                                                   |
| VersionCopier               | Copies an EObject graph into target-version packages; overrides encode intentional schema-dependent transformation.                   |
| ResourceDescriptor          | Defines version-specific resource factories, content type and serialization options.                                                  |
| IEvolutionBuilder           | SPI that builds the evolution. Generated builders discover schemas and migrators rather than requiring hand-maintained version lists. |
| UpgradingURIConverter       | Intercepts EMF resource reads, detects old instances, and provides upgraded bytes to the loading resource.                            |

**Version identity matters.** Cambium’s convention is a versioned
EPackage nsURI, e.g. `http://www.acme.com/Orders/1.0.0` and
`http://www.acme.com/Orders/1.1.0`. A historical package’s namespace
must keep identifying the schema for which instances were written. A
source file’s extension alone cannot distinguish those two versions.

For a normal single-lineage model, a migration from 1.0.0 to 2.0.0 may
execute the 1.0.0 → 1.1.0 step followed by 1.1.0 → 2.0.0; it need not
include a custom direct transformation for every historical pair. Each
step is tested independently. Do not silently reuse a namespace for two
different schema shapes.

![A directed migration path through a single lineage. Each version resolves to its own package descriptor; an edge selects its migrator and copier.](assets/user-guide/version-graph.svg)

A directed migration path through a single lineage. Each version
resolves to its own package descriptor; an edge selects its migrator and
copier.

The version-free Java package name or path of a **living** generated
model is distinct from its versioned namespace identity. A frozen
snapshot retains the historical nsURI and receives a version-suffixed
package name where needed.

![Living and frozen schemas are distinct: historical Ecores are retained; only the current model is edited. Versioned namespaces identify all releases.](assets/user-guide/living-frozen.svg)

Living and frozen schemas are distinct: historical Ecores are retained;
only the current model is edited. Versioned namespaces identify all
releases.

Reference: [Glossary and object
model](EModel-Glossary.md),
[architecture and module
map](EModel-Architecture.md).

## 3. The model authoring lifecycle

The central workflow is deliberately repeatable. Set up the initial
model once; then release each new version by capturing its predecessor
before changing the schema.

![Freeze and bump workflow: released schema, freeze and bump, edit, complete and test the copier, ship.](assets/user-guide/freeze-and-bump-workflow-released-schema.png)

Freeze and bump workflow: released schema, freeze and bump, edit,
complete and test the copier, ship.

1.  **Freeze first.** Preserve the exact last-released Ecore (and
    GenModel for generated models).
2.  **Bump identity.** Assign the new version’s nsURI and scaffold the
    adjacent migrator.
3.  **Edit the living model.** Make the intended class/feature changes.
    Regenerate Java as necessary.
4.  **Complete the transformation.** Review the schema diff, use
    declarative renames where appropriate, and write business-specific
    copy hooks.
5.  **Verify and release.** Test actual instance data, rebuild the
    generated runtime adapter, and ship the appropriate schemas and
    migration implementations together.

An additive, optional feature may need no custom copy code if existing
values still map by name and the target validates. Required fields,
feature deletions, semantic changes, retyping, and structural moves need
human decisions and tests. Never start by modifying the released Ecore
and then freezing it; doing so misrepresents the history.

Choose a starting point:

![Choose the entry point according to your model’s maturity. All three paths lead to a managed version lineage. Official Cambium wizard marks identify each workflow.](assets/user-guide/three-paths.svg)

Choose the entry point according to your model’s maturity. All three
paths lead to a managed version lineage. Official Cambium wizard marks
identify each workflow.

| **Your situation**           | **Start here**                                          |
|------------------------------|---------------------------------------------------------|
| New model                    | Section 5: new project.                                 |
| Existing model               | Section 6: adoption.                                    |
| Already managing the lineage | Section 7: evolve a version; Section 8: test and guard. |
| Consuming a model            | Section 9: runtime integration.                         |
| Migrating files in bulk      | Section 10: operating a batch.                          |
| Large Tessera model          | Section 11: out-of-core migration.                      |

## 4. Installation and architecture

### Prerequisites and installation

Cambium requires Java 17 or newer. Run `mvn -version` to confirm that
Maven itself executes on a compatible JDK. The authoring UI requires
Eclipse 2025-06 or later, the EMF SDK, and a Java installation
compatible with that Eclipse release. Cambium’s generated code targets
Java 17. In Eclipse installations, leave “Contact all update sites
during install to find required software” enabled so p2 can obtain the
SWT SVG fragment and dependencies.

For Maven consumers, use the released artifact version rather than a
development snapshot unless intentionally building from source.

    <dependency>
      <groupId>com.humanfactor.emf</groupId>
      <artifactId>emodel</artifactId>
      <version>2.3.1</version>
    </dependency>

The model’s generated project will include the relevant
bootstrap/builder dependencies and plugin configuration; prefer the
generated POM rather than adding only the core jar manually. Cambium
logs through SLF4J; the application supplies a logging backend.

To build the libraries, the Maven plugin and the archetype from source,
Java 17 is enough:

    git clone https://github.com/sdybiec/Cambium.git
    cd Cambium
    git checkout v2.3.1
    mvn clean install

Building the Eclipse tooling and the IDE’s local update site needs a
**JDK 25**, because the UI bundle compiles against JDT 3.48. Tycho also
reads Eclipse’s large XML metadata, which recent JDKs refuse by default,
so lift those limits for the build:

    export MAVEN_OPTS="-Djdk.xml.maxGeneralEntitySizeLimit=0 \
      -Djdk.xml.totalEntitySizeLimit=0 -Djdk.xml.entityExpansionLimit=0"
    mvn -Peclipse-ui install
    mvn -f releng/pom.xml clean verify

In Eclipse open **Help \> Install New Software \> Add \> Local**, then
choose the built repository directory at
`releng/com.humanfactor.emf.emodel.repository/target/repository`.
Install **Cambium (EModel Tooling)** in the authoring IDE. Add **Cambium
(EModel Runtime)** to the consuming project’s target platform; add the
optional **Cambium (Out-of-Core Migration)** feature for Tessera
migration. Include EMF and the SLF4J API plus a backend in the target.
See the [IDE installation
guide](EModel-Eclipse-Tooling.md)
and [releng
instructions](https://github.com/sdybiec/Cambium/blob/main/releng/README.md).

### Module map

| **Layer**                | **Primary modules and purpose**                                                                                                                                   |
|--------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Core runtime             | `emodel`: evolution metamodel, migrator registry, upgrade engine, copiers, validation and batch APIs.                                                             |
| Bootstrap                | `evolutionbuilder`, `evolutionbuilder.projectmap`, `projectmap`, `projectmap.standalone`: lineage construction, registry discovery and standalone classpath scan. |
| Authoring engines        | `emodel-tools-core`: pure-Java scaffolding, diff, coverage and integrity engines.                                                                                 |
| User tooling             | `emodel-maven-plugin`, `emodel-archetype`, Eclipse UI bundle: Maven goals, new project creation and IDE workflows.                                                |
| Optional rename matching | `emodel-tools-compare`: EMF Compare-based rename detection, separate from the core authoring engine.                                                              |
| Large models             | `emodel-partitioning`: Tessera-based offline driver, on-load upgrades and verification.                                                                           |
| Testing and examples     | `test.model`, `test.model.library`, `test`, `examples/`: versioned corpus, generated model and regression harness.                                                |

The two authoring front ends use the same engine so Eclipse guidance and
CI can enforce the same conventions. The runtime does not require the
IDE or Maven authoring tools. Headless code generation is a separate
project, [ModelForge](https://github.com/sdybiec/ModelForge).

![Cambium fits above EMF and beside complementary tooling. The runtime can be used without the Eclipse or Maven authoring front ends.](assets/user-guide/ecosystem.svg)

Cambium fits above EMF and beside complementary tooling. The runtime can
be used without the Eclipse or Maven authoring front ends.

## 5. Start a new model

### Maven quick start

Create a single-module, dynamic model called Widget. These commands are
for the released archetype; adapt the group, host and package names to
your project. Run the command from a parent directory where the project
should be created. Explicit `example=false` selects the plain starter
rather than the worked example.

    mvn -B archetype:generate \
      -DarchetypeGroupId=com.humanfactor.emf \
      -DarchetypeArtifactId=emodel-archetype \
      -DarchetypeVersion=2.3.1 \
      -DemodelVersion=2.3.1 \
      -DgroupId=com.acme -DartifactId=widget-model \
      -Dversion=1.0.0-SNAPSHOT -Dpackage=com.acme.widget \
      -DmodelName=Widget -DinitialVersion=1.0.0 \
      -DnsUriBase=http://www.acme.com -Dhost=www.acme.com \
      -DmodelFileBaseName=widget -Dexample=false \
      -Dgenerated=false -Dsplit=false -Dpackaging=maven
    cd widget-model
    mvn clean verify

A starter includes a first schema, a base version copier, an evolution
builder, authoring configuration and an OSGi-bundle POM. The built
artifact has a discovery-visible `plugin.xml`, even when used outside
Eclipse.

![Quick Start generates a versioned starting point and the scaffolding needed for later migration work.](assets/user-guide/quick-start.svg)

Quick Start generates a versioned starting point and the scaffolding
needed for later migration work.

Typical corpus layout (relative to the starter):

    src/main/resources/
      model/www.acme.com/Widget/1.0.0/widget.ecore
      plugin.xml
    src/main/java/com/acme/widget/
      builder/            evolution builder and overlay
      upgrade/            version copiers
      migrator/           per-version migrators as they are added
    .settings/            Cambium settings
    pom.xml

For a complete runnable two-module demonstration, use `-Dexample=true`
(dynamic model plus consumer). To generate typed Java, select
`-Dgenerated=true` for a plain starter and use the GenModel/codegen
workflow. Verify the project’s actual Ecore path and generated README
rather than assuming every packaging layout is identical.

Reference: [Developer
On-Ramp](EModel-Developer-On-Ramp.md),
[archetype
descriptor](https://github.com/sdybiec/Cambium/blob/main/emodel-archetype/src/main/resources/META-INF/maven/archetype-metadata.xml).

### Eclipse quick start

In an EMF-enabled Eclipse with Cambium installed, select **File \> New
\> Project \> Cambium \> Start Here**. Choose “Start a new evolvable
model.” The New EModel Project wizard collects project and model
details, supports a runnable example, and creates the project. Open the
**Cambium Lineage** view to inspect the version and integrity status.

![Actual Eclipse Start Here wizard.](assets/user-guide/actual-eclipse-start-here-wizard.png)

Eclipse Start Here: select the desired development path. “Start a new
evolvable model” opens the New EModel Project wizard.

![New EModel Project wizard: enter project and model identity, version, and namespace base, then select generated model, runnable example, split layout or packaging as appropriate.](assets/user-guide/new-emodel-project-wizard.png)

New EModel Project wizard: enter project and model identity, version,
and namespace base, then select generated model, runnable example, split
layout or packaging as appropriate.

The screenshot is from the repository’s automated IDE captures on
Eclipse 2025-09. See the [Eclipse
tour](EModel-Eclipse-Tour.md)
for videos and the complete sequence.

## 6. Adopt an existing EMF model

Adoption is the bridge for applications with a real installed base.
Before running the tool, commit the current Ecore, GenModel, generated
Java, POM and plugin metadata. Retain representative old instances,
including the oldest data you intend to support, and identify which
namespace identities external tools rely on.

| **Strategy** | **What it does**                                                                        | **When to use**                                                                |
|--------------|-----------------------------------------------------------------------------------------|--------------------------------------------------------------------------------|
| A: keep      | Adds evolution scaffolding without changing the existing nsURI.                         | Least disruptive if you are not ready for a breaking identity change.          |
| B: reversion | Assigns a conventional versioned nsURI and records the old namespace as a legacy alias. | Recommended for entering a versioned lineage now when the identity can change. |

Strategy A defers, rather than removes, the need for versioning when the
baseline has no version segment. Before the first standard
freeze-and-bump, re-version it and retain the bridge for pre-adoption
data.

![Adopt an existing model with either the original namespace or a versioned identity and a legacy alias. The first freeze establishes the preserved baseline.](assets/user-guide/adoption.svg)

Adopt an existing model with either the original namespace or a
versioned identity and a legacy alias. The first freeze establishes the
preserved baseline.

From a configured model POM, after adding the framework dependencies and
plugin as specified by the [adoption
tutorial](EModel-Brownfield-Adoption-Tutorial.md):

    mvn emodel:adopt \
      -Demf.livingEcore=src/main/resources/model/foo.ecore \
      -Demf.livingGenmodel=src/main/resources/model/foo.genmodel \
      -Demf.nsUriStrategy=reversion -Demf.baselineVersion=1.0.0

This detects the model, generates missing builder/overlay/base-copier
artifacts and records the re-versioned namespace. For Strategy A, omit
the strategy or pass `-Demf.nsUriStrategy=keep`. For an Ecore-only model
omit the GenModel argument when appropriate.

**After Strategy B:** regenerate typed model code (the old namespace
constant is baked into generated Java), generate a runtime adapter with
the recorded legacy alias, compile, and test pre-adoption and new
instances. If necessary pass the alias explicitly, for example:

    mvn emodel:generate-runtime \
      -Demf.livingEcore=src/main/resources/model/foo.ecore \
      -Demf.legacyNsUri=http://acme.com/foo=1.0.0

In Eclipse, either choose “Adopt an existing EMF model” from Start Here
or right-click the pre-adoption Ecore and choose **Cambium \> Add EModel
Evolution**. Verify the next steps dialog.

![Add EModel Evolution wizard with Strategy B selected.](assets/user-guide/add-emodel-evolution-wizard-with-strategy.png)

Add EModel Evolution: choose a baseline version and the namespace
strategy. Strategy B (shown) assigns a versioned identity and records
the legacy alias.

At adoption time the baseline may be a living model and not yet listed
in the versioned corpus. The first freeze preserves it. Cambium 2.1.1
fixes discovery for ordinarily packaged Maven projects adopted without
an existing `plugin.xml`: freeze registers the outgoing baseline as well
as the new version. Use 2.1.1 or later for that workflow.

## 7. Cut the next version and write the migrator

### Freeze-and-bump

In a starter with the plugin configured, run:

    mvn emodel:freeze-and-bump -Demf.newVersion=1.1.0

The goal finds the model itself: `<base>.ecore` at the top of the model
directory if there is one, or else the newest
`<host>/<Model>/<version>/<base>.ecore`, which is how a new project
keeps it. It registers the new version in the project’s `plugin.xml`
(`src/main/resources/plugin.xml`), as the Eclipse wizard does; pass
`-Demf.pluginXml=none` to leave the file alone.

> **On Cambium 2.3.0**, the walkthrough needs 2.3.1. In 2.3.0,
> `freeze-and-bump`, `check-copier-targets` and `generate-runtime` need
> `-Demf.livingEcore=<path to the model's .ecore>`, and `freeze-and-bump`
> registers the new version only with
> `-Demf.pluginXml=src/main/resources/plugin.xml`. Once it is registered,
> the generated migration test fails outside Eclipse, and
> `emodel:batch-upgrade` reports “The evolution has no versions”. Use
> 2.3.1, where all of this works as written.

For a living model with a custom layout, specify the relevant
`-Demf.livingEcore` and optional `-Demf.livingGenmodel`,
`-Demf.additionalEcores`, model directory, and base package settings. If
using pure Maven without prefix configuration, invoke the plugin by its
full coordinates,
e.g. `com.humanfactor.emf:emodel-maven-plugin:2.3.1:freeze-and-bump`.
Use the goal’s help for all parameters.

The authoring engine snapshots the outgoing model before bumping the
namespace, scaffolds the per-step copier and migrator, and updates the
discovery metadata if configured. When a living generated package
advances again, the previous terminal type-safe copier is re-pointed to
the newly frozen package so that only the terminal copier targets the
moving living type. A reflective copier avoids that compile-time package
coupling. For a model with several Ecores, freeze additional dependent
Ecores at their own versions and regenerate affected generated Java.

![Freeze and Bump creates an immutable historical schema and the new living version, with the adjacent migration scaffold.](assets/user-guide/freeze-cut.svg)

Freeze and Bump creates an immutable historical schema and the new
living version, with the adjacent migration scaffold.

![Freeze and Bump wizard with new version 1.1.0.](assets/user-guide/freeze-and-bump-wizard-with-new.png)

Freeze and Bump: confirm the living Ecore and new version; the selected
options re-point the previous copier, generate code, write the evolution
snapshot, and register the migrator.

After freezing, edit the intended new-version schema. If the model is
generated, use your EMF/ModelForge codegen workflow for both current and
retained GenModels. ModelForge’s `generate-all` goal can generate the
whole lineage; for configuration see the [codegen
guide](EMF-Codegen-Maven-Plugin.md).

### Decide how to carry each change

A `CopierMigrator` delegates the adjacent version’s migration to a
`VersionCopier`. Cambium’s `NameMatchingVersionCopier` resolves source
classes and features against the target metamodel, copies contained
objects, then references and IDs. It handles familiar unchanged
structures automatically. Its hooks are the seam for changes that cannot
be inferred safely.

![Anatomy of a copier step: copy the containment graph, map references and identifiers, then run finalization. The hooks are the explicit seams for semantic change.](assets/user-guide/copier-anatomy.svg)

Anatomy of a copier step: copy the containment graph, map references and
identifiers, then run finalization. The hooks are the explicit seams for
semantic change.

**Illustrative example:** suppose the Widget model’s `Item.name` becomes
`Item.label` between 1.0.0 and 1.1.0. In that step’s generated copier
constructor, declare the mapping:

    declareFeatureRename("Item", "name", "label");

This uses the **source** class name. For a class rename, use
`declareClassRename("OldName", "NewName")`. For a semantic conversion
(e.g., multiple values split into separately typed fields), supply the
appropriate copy hook and assert the resulting values. If an intentional
drop or custom carry is invisible to the value check, explicitly declare
it handled; document why.

![Decide what is automatic, what needs a rename mapping, and what requires a custom copier hook. Always assert the intended transformation.](assets/user-guide/migration-decision.svg)

Decide what is automatic, what needs a rename mapping, and what requires
a custom copier hook. Always assert the intended transformation.

| **Change**                                     | **Typical treatment**                                                                   |
|------------------------------------------------|-----------------------------------------------------------------------------------------|
| Optional attribute or class added              | Default matching; decide whether existing instances need populated defaults.            |
| Class or feature renamed                       | Declare the old-to-new mapping, or use rename detection to propose it and review.       |
| Attribute type, cardinality or meaning changes | Transform explicitly, including nulls, invalid values, and collection ordering.         |
| New required feature                           | Populate a valid value or fail with actionable diagnostics.                             |
| Removal                                        | Decide whether to map, archive, or deliberately discard; do not accidentally lose data. |
| Containment changes, splits, merges            | Implement structural logic and verify references, IDs, opposites and ownership.         |

Use `emodel:diff-versions` to inspect the schema delta and
`emodel:reconcile-migrator` to regenerate/merge delta-shaped hooks for
an existing step. The IDE **New Migrator** wizard previews the delta and
can scaffold a missing step. Review generated changes in Git,
particularly when a copier already contains handwritten semantics; do
not overwrite blindly.

![New Migrator wizard showing a real Orders schema delta.](assets/user-guide/new-migrator-wizard-showing-a-real.png)

New Migrator: select source and target versions, inspect the actual
Orders schema delta, then choose how rename detection and migration
registration are handled.

References: [Live-model
tutorial](EModel-Live-Model-Tutorial.md),
[On-Ramp: authoring
goals](EModel-Developer-On-Ramp.md).

## 8. Verify the lineage, not just the latest schema

Build authoring checks into the development process. The Lineage view
shows version-to-version migration presence, coverage gaps, TODO stubs,
tests and integrity findings. Quick-fixes can generate missing tests,
open a copier, or trigger a runtime adapter generation. Configurable
markers surface authoring issues during an Eclipse build.

![Cambium Lineage view showing two Orders versions, a generated test and a GAP status.](assets/user-guide/cambium-lineage-view-showing-two-orders.png)

Cambium Lineage view: the version pair, namespace, GAP badge and test
indicator expose the status of the Orders evolution step.

![Cambium’s lineage status palette makes completeness and coverage findings visible. Consult the actual view and details for the reported cause.](assets/user-guide/lineage-health.svg)

Cambium’s lineage status palette makes completeness and coverage
findings visible. Consult the actual view and details for the reported
cause.

| **Status** | **Meaning and action**                                                         |
|------------|--------------------------------------------------------------------------------|
| OK         | Tool sees the step and no coverage/stub issue; still require functional tests. |
| STUB       | Unimplemented hook remains; finish its intended behavior.                      |
| GAP        | Schema delta appears unhandled; inspect copier and test semantics.             |
| MISSING    | The adjacent step lacks a migrator; scaffold and implement it.                 |

For the Maven model configured with the corpus conventions, use checks
like these, supplying source/target versions where needed:

    mvn emodel:status -Demf.failOnIssues=true
    mvn emodel:check-lineage
    mvn emodel:check-copier-targets
    mvn emodel:check-coverage \
      -Demf.sourceVersion=1.0.0 -Demf.targetVersion=1.1.0
    mvn emodel:generate-runtime
    mvn emodel:new-migration-test \
      -Demf.sourceVersion=1.0.0 -Demf.targetVersion=1.1.0
    mvn clean verify

The generated test loads its fixture through the runtime adapter and
checks that the root reached the newest version, validates, and has no
dangling references; a test whose versions are not registered fails
rather than passing on the unmigrated instance.

Checks that read the versioned directory layout must see the applicable
snapshots and current model configuration. Run
`mvn emodel:help -Ddetail -Dgoal=check-coverage` to inspect
goal-specific properties. A generated migration test includes a
source-version fixture and baseline round-trip assertions; strengthen it
with domain assertions.

![Generate Migration Tests: the captured confirmation reports generation of two files for untested steps. Inspect and extend those generated tests with domain assertions.](assets/user-guide/generate-migration-tests.png)

Generate Migration Tests: the captured confirmation reports generation
of two files for untested steps. Inspect and extend those generated
tests with domain assertions.

**Minimum acceptance tests for each step**

- Old data loads through the same adapter your deployed app uses; target
  EClasses and nsURI are correct.
- Required values, identifiers, counts, containment, references, and
  opposites survive; expected transformation results are asserted, not
  merely the absence of exceptions.
- Empty and optional values, boundary conditions, unknown/newer
  versions, deleted and renamed features behave as designed.
- Every supported historical version has a path to the terminal version;
  no cycles, collision of package identities or unexplained missing
  step.
- Performance and peak heap are measured on representative data; compare
  repeated runs for leaks and deterministic behavior.

![Source-to-target copy mapping preserves object identity and reconnects non-containment references in the target graph. This illustrates the intended contract; domain tests verify it.](assets/user-guide/object-identity.svg)

Source-to-target copy mapping preserves object identity and reconnects
non-containment references in the target graph. This illustrates the
intended contract; domain tests verify it.

The runtime validation policy is OFF, WARN (default), or STRICT
(error-level validation fails migration). `ValueCarryPolicy.STRICT` adds
a per-step loss check: populated source features must retain a populated
counterpart and many-valued features must retain the required element
count, unless explicitly handled. This helps detect omissions but does
not prove the copied values are semantically correct. Use tests for
that.

For performance risks, run `emodel:check-schema-shape` on versions
(especially feature-map/mixed-content changes). For serialized
evolutions, write and check the snapshot as part of the release. See the
[testing
guidance](EModel-Developer-On-Ramp.md),
[acceptance
corpus](Library-Evolution-Test-Cases.md),
[migration
performance](EModel-Migration-Performance.md)
and [migration
memory](EModel-Migration-Memory.md).

## 9. Integrate Cambium at application runtime

### The generated adapter is the normal entry point

From the model project, generate the runtime seam and rebuild the model
artifact:

    mvn emodel:generate-runtime
    mvn clean install

This generates `<Model>Upgrade` and `<Model>BatchUpgradeConfigurer` in
the model’s runtime package. The application depends on the published
model/migration artifact(s). For a generated Widget model the usage is:

    ResourceSet rs = WidgetUpgrade.upgradingResourceSet();
    URI uri = URI.createFileURI("old/widget.widget");
    EObject current = rs.getResource(uri, true)
                        .getContents().get(0);

If the app already creates its own ResourceSet, such as an Eclipse EMF
editing domain, install the adapter **before** loading resources:

    WidgetUpgrade.install(resourceSet, ValidationPolicy.STRICT);

The code assumes the usual EMF imports and the generated facade’s
package. Use EObject and reflective access for dynamic models, or cast
the loaded root to its current generated Java type for a generated
model. For Strategy B adoption, ensure the facade includes the legacy
aliases.

![Full-DOM runtime load: converter identifies version, uses lineage and steps, validates, and supplies migrated bytes to EMF.](assets/user-guide/full-dom-runtime-load-converter-identifies.png)

Full-DOM runtime load: converter identifies version, uses lineage and
steps, validates, and supplies migrated bytes to EMF.

The converter alters the bytes read by EMF, not the original instance on
disk just by opening it. A later save or explicit batch conversion
materializes the new schema. Cost depends on the size of the instance
and number of version steps. The adapter must be installed at the
ResourceSet boundary actually used for reads.

### Discovery, formats and policies

| **Environment**      | **How discovery works**                                                                                                                                                                                                      |
|----------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Java SE / Maven      | The standalone project map scans classpath jars or appropriate classes directories for `plugin.xml` version registrations and builder metadata. Ensure all historical packages, steps and factories are visible.             |
| Eclipse / OSGi       | Use the platform extension registry, with EMF package/parser extensions and Cambium migrator/evolution declarations as applicable. Add runtime bundles to the target platform; IDE tooling is not needed in the application. |
| Scan-free deployment | Serialize a portable `<model>.evolution` resource, including migrator class names, and use the facade’s read-mode. Re-emit it with `emodel:write-evolution` after rebuilding; guard drift with `emodel:check-evolution`.     |

An XML/XMI content handler detects the source version from a namespace
or configured version attributes; the generated facade uses the
evolution’s namespace descriptors, including configured legacy aliases.
The XMI stream pipeline and default facade do not automatically detect
all arbitrary formats. For binary, JSON with a suitable EMF factory, or
custom formats, the application loads the correct version using its own
factory, calls the object-level upgrader with explicit source and target
EModels, then serializes the result. Unknown formats require
application-specific integration.

From 2.0 the default newest version is the terminal of the **instance’s
own lineage**. Cross-lineage upgrades are refused. Prefer one evolution
per root lineage or ask the upgrader model-specific questions if holding
several. A previous 1.x consumer relying on a single global latest
version needs review.

![Evolution discovery combines schema and package metadata with migrator declarations. The generated builder assembles the lineage used by the runtime.](assets/user-guide/evolution-discovery.svg)

Evolution discovery combines schema and package metadata with migrator
declarations. The generated builder assembles the lineage used by the
runtime.

References: [Java SE runtime
tutorial](EModel-Runtime-Integration-SE-Tutorial.md),
[Eclipse runtime
tutorial](EModel-Runtime-Integration-Eclipse-Tutorial.md),
[instance
formats](EModel-Instance-Formats.md),
[upgrading to
2.0](EModel-Upgrading-to-2.0.md).

## 10. Bulk-upgrade files safely

For an archive of independently stored instances, the batch goal runs
the application’s own converter and preserves per-file outcomes. Build
the generated configurer and model classes first. From the configured
model project:

    mvn clean compile
    mvn emodel:batch-upgrade \
      -Demf.configurer=com.acme.widget.runtime.WidgetBatchUpgradeConfigurer \
      -Demf.input=./old -Demf.output=./upgraded \
      -Demf.ext=widget -Demf.strict=true

Adjust the class name, path, and extension to the actual model. In
Eclipse choose **Batch-upgrade instances** from the Lineage toolbar, set
input/output folders and configurer, and inspect the Console.

![Batch-upgrade dialog with a separate input and output.](assets/user-guide/batch-upgrade-dialog-with-a-separate.png)

Batch-upgrade dialog: supply the configurer, separate input and output
folders, file extension and strict-mode choice.

Run on copies first, retain the input archive, and never silently
substitute a partial output for the source corpus. Files already current
pass through; failures are isolated and the Maven goal fails on any
failed file by default. A strict validation failure is a failed file,
not a reason to ignore the error.

![Batch migration operates on independently stored instances. Successful outputs are separated from failures; the original input archive is kept.](assets/user-guide/batch-pipeline.svg)

Batch migration operates on independently stored instances. Successful
outputs are separated from failures; the original input archive is kept.

For additional operational controls use the standalone Java CLI (with
your model, framework and dependencies on its classpath):

    java -cp "<application runtime classpath>" \
      com.humanfactor.emf.upgrade.BatchUpgradeCli \
      --configurer com.acme.widget.runtime.WidgetBatchUpgradeConfigurer \
      --input ./old --output ./upgraded --strict --dry-run

Remove `--dry-run` to perform the operation. The CLI also supports
`--backup <dir>` (verified input backup), `--dead-letter <dir>` (failed
input plus diagnosis), `--resume` (skip outputs already present),
`--abort-on-failure`, `--max-bytes` and `--on-oversize refuse|warn`.
Resume only after confirming existing output belongs to the same input,
configuration and target; skipping a filename is not proof of an
equivalent migration.

Review **upgrade-manifest.tsv**, **run-audit.json**, and the console
report. The run ID correlates the manifest, JSON and logs; per-file
results include status, failure category and timing. Default CLI exit
values: 0 success, 1 per-file failures, 2 usage/configuration error. For
a single-instance performance profile, use SingleUpgradeCli with
`--metrics` and/or `--measure-heap`.

![Eclipse Console detail (cropped from the repository capture): the Orders example reports two successful files and zero failures. Review the run ID, per-run result and timing; this screenshot is an example, not a new performance measurement.](assets/user-guide/eclipse-console-detail-cropped-from-the.png)

Eclipse Console detail (cropped from the repository capture): the Orders
example reports two successful files and zero failures. Review the run
ID, per-run result and timing; this screenshot is an example, not a new
performance measurement.

Keep validated backups, rehearse restoration, and preserve audit
evidence until the cutover is accepted. Reference: [On-Ramp: batch
migration](EModel-Developer-On-Ramp.md),
[observability](EModel-Observability.md), [large
models](EModel-Large-Models.md).

### Roll back or export to an older version

Two tools take models back. **`RestoreCli`** returns the exact bytes a
batch upgrade backed up; use it when nothing has been edited since the
upgrade. **Downgrade** (2.3.0) runs *inverse steps*, so models edited
since the upgrade keep those edits wherever the older version can hold
them:

- An inverse step is an ordinary `CopierMigrator` from version N+1's
  package back to N's. A step that only renames can be generated from
  the forward step with `InverseSteps.addReversed`. A version with no
  inverse step cannot be gone back past.
- Every value an inverse step cannot carry back, and does not declare
  handled, is reported with its object's ID. Loss is measured on each
  model's data: a feature only the newer version has costs nothing until
  someone sets it.
- `DowngradeCli` and `emodel:downgrade` take a directory back with a
  `DowngradeConfigurer` (your batch configurer plus the inverse steps).
  An **export** (`--output`) writes copies and reports what they drop. A
  **rollback** (in place, with `--backup`) is all or nothing: if any
  file fails, or would lose a value without `--accept-loss`, nothing is
  written; otherwise each original is backed up, checked, and can be
  restored with `RestoreCli`.

A dry run reports what each file would lose, and writes nothing:

    java -cp "<application runtime classpath>" \
      com.humanfactor.emf.emodel.downgrade.DowngradeCli \
      --configurer com.acme.widget.runtime.WidgetDowngradeConfigurer \
      --input ./models --to 1.0.0 --backup ./before-rollback --dry-run

Partitioned models cannot be downgraded yet. See [Rolling back and
exporting](EModel-Downgrade.md).

## 11. Migrate large and partitioned models

A full-DOM migration loads the whole EObject graph and copies it step by
step. Each copy needs source and target resident at once; a chain has
repeated peaks rather than retaining every past version concurrently.
The resident graph may be several times the serialized file’s size.
Measure instead of treating a file-size cap as an exact heap limit.

The optional `com.humanfactor.emf:emodel-partitioning:2.3.1` module
extends Cambium for models partitioned by
[Tessera](https://sdybiec.github.io/Tessera/),
using Tessera 2.1 or later compatible with the declared 2.x API. This
supports bounded working sets, but not arbitrary whole-graph
transformations in tiny memory.

![Decision tree for selecting full-DOM, offline driver, or on-load upgrade.](assets/user-guide/decision-tree-for-selecting-full-dom.png)

Decision tree for selecting full-DOM, offline driver, or on-load
upgrade.

**Model prerequisites:** stable object IDs, containment proxies, and
appropriately annotated fragmenting containment references in all
versions. Choose partition boundaries that prevent large shared-object
hubs from undermining memory limits. If a single XMI must be partitioned
first, use ModelPartitioner and consider deferred IDREF resolution for
the full load.

![Whole-model versus partitioned migration. Full-DOM may require the complete graph; an eligible partitioned step works with a bounded partition working set.](assets/user-guide/full-dom-partitioned.svg)

Whole-model versus partitioned migration. Full-DOM may require the
complete graph; an eligible partitioned step works with a bounded
partition working set.

### Declare migration locality

| **Locality** | **Scope**                               | **Execution**                                                                                                                     |
|--------------|-----------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------|
| L0           | Reads and writes its own partition.     | Offline driver or per-partition load.                                                                                             |
| L1           | Reads bounded neighboring partitions.   | Driver starts a new pass at the step; on load reads source-version originals.                                                     |
| L2           | Moves objects across partitions.        | Driver executes a dedicated pass using a MovePlanner; local on-load install runs the driver through the last L2 before app loads. |
| L3           | Needs whole model, e.g. a global merge. | Refused out-of-core; redesign the step or run full-DOM.                                                                           |

Annotate each migrator with `@MigrationLocality`, conservatively.
Undeclared steps are treated as L3 unless a driver option explicitly
asserts a supported locality. In L1, use the copier’s `neighbour(proxy)`
and bounded reader mechanism rather than forcing arbitrary proxy
resolution. In L2, express moves with MovePlanner/MovePlan so Tessera
maintains link and containment integrity. Check the [locality
cookbook](EModel-Locality-Cookbook.md)
for implementation patterns.

![Migration locality governs each step’s eligibility. L0 and L1 support on-load; L2 needs a driver phase; whole-model L3 must run full-DOM.](assets/user-guide/locality-levels.svg)

Migration locality governs each step’s eligibility. L0 and L1 support
on-load; L2 needs a driver phase; whole-model L3 must run full-DOM.

### Offline driver: stage, verify, publish

With the partitioned module and the application’s batch configurer on
the project’s runtime classpath:

    mvn emodel:partitioned-upgrade \
      -Demf.configurer=com.acme.widget.runtime.WidgetBatchUpgradeConfigurer \
      -Demf.model=/data/widget -Demf.dryRun=true

Start with a backed-up model at a single source version. The dry run
stages and verifies without publishing. Stop writers before actual
migration; rerun without dryRun using an appropriate work directory on
the same filesystem for directory swap. The driver migrates one
partition at a time through passes, journals staged work, verifies
links/target versions/opposites and publishes all partitions and
required sidecars together. Its report includes passes, staged/skipped
partitions, proxies, moves, neighbor reads, largest partition,
verification and publication.

![Partitioned offline workflow: stage independently, verify, then publish with a supported cutover mechanism. Resumable staged work is kept separate from the source.](assets/user-guide/partition-driver.svg)

Partitioned offline workflow: stage independently, verify, then publish
with a supported cutover mechanism. Resumable staged work is kept
separate from the source.

If a run fails, fix the cause and use the same work directory with
`-Demf.resume=true` (or abort/discard invalid staged work).
Directory-swap recovery can repair interrupted publication. Manifest
publishing is another Java API option, including compare-and-set
commits; the driver itself works on local files, not directly on a
remote object-store model.

Treat the report and the original backup as release evidence. Test
out-of-core output against full-DOM on a tractable sample, including
business-value joins and fingerprints via PartitionVerifier. Refer to
the [partitioned migration
guide](EModel-Partitioned-Migration.md)
and [operator
runbook](EModel-Partitioned-Migration-Runbook.md).

### Upgrade partitions as the application loads them

The application installs the on-load upgrade before attaching or loading
any partition. The model’s target EPackage must be registered.
Illustrative setup using actual model-specific values for `base`,
`targetNsURI`, `targetPackage`, `evolution` and `rootId`:

    DefaultPartitionManager manager = new DefaultPartitionManager(
        URI.createFileURI(base.toString()));
    manager.resourceSet().getPackageRegistry()
           .put(targetNsURI, targetPackage);
    OnLoadUpgrade upgrade =
        OnLoadUpgrade.install(manager, base, evolution);
    Partition root = manager.attachModel(rootId);

The application sees the target schema while stored partitions may
remain mixed-version. L0 and L1 steps run as each partition loads;
reading alone does not save migrated files. In the presence of L1, the
upgrade preserves pre-migration copies under `.cambium/originals/`
beside the model’s partitions, including in its installed Tessera store
since 2.1.0. Source-version neighbor reads deliberately do not see
subsequent app changes.

![On-load migration upgrades a partition for application use when loaded. An old stored partition remains old until it is saved or drained.](assets/user-guide/on-load.svg)

On-load migration upgrades a partition for application use when loaded.
An old stored partition remains old until it is saved or drained.

Check `status()` for convergence; save dirty partitions normally; run
`drain(...)` to migrate and persist remaining old partitions. Only then
verify and treat the stored model as fully current. Do not allow a
process that lacks the upgrade to save mixed-version data, because it
can destroy original values needed by later L1 reads. Allow disk/store
space for the preserved originals.

![Mixed-version storage converges as current partitions are persisted, followed by drain and verification. For L1, preserved originals supply source-version neighbor reads until convergence.](assets/user-guide/mixed-convergence.svg)

Mixed-version storage converges as current partitions are persisted,
followed by drain and verification. For L1, preserved originals supply
source-version neighbor reads until convergence.

On-load install for local models runs a driver pass before loading
through the last L2 step. That can delay first startup and requires a
suitable uniform source version. For a remote store, install refuses an
unpassed L2 step—upgrade a local copy through it using the driver and
publish under an application-controlled cutover. Drain mixed data before
any further offline driver run. See the [strategy
comparison](EModel-Large-Model-Strategy.md)
and [on-load
walkthrough](EModel-On-Load-Example-Walkthrough.md).

## 12. Maintain the lineage and ship reliably

For early development, a single project is simplest. Once historical
schemas and generated types accumulate, `emodel:split` (or the IDE split
action) can separate **living**, **legacy**, and **migration** projects,
optionally a runtime module. The living artifact contains the current
API; legacy holds snapshots; migration contains version transformations.
A consumer uses artifacts appropriate to its needs, and the runtime
performing upgrades must have the historical data and migrations
reachable. Do not move history out before you have frozen versions to
move. Review the generated dependency and discovery wiring before
removing the original project; use `-Demf.preserveOriginal=true` when
appropriate.

### Recommended release checklist

- The previous Ecore and namespace have been frozen correctly; every
  declared version resolves.
- Source-controlled Ecore/GenModel and custom copier/overlay logic are
  authoritative. Generated Java, plugin.xml and optional serialized
  evolution are reconciled with them.
- The terminal adapter targets the intended current version; current and
  all supported historical fixtures pass tests with domain-value
  assertions.
- Lineage integrity, coverage, copier-target checks and serialized
  snapshot drift checks pass in CI. Test builds use pinned dependency
  and tooling versions.
- Consumers test from a packaged artifact (not just from an IDE
  workspace or an unbuilt source directory).
- Operational migration runbook, backup and restore procedures, size
  limits, observability and data retention are appropriate for the
  release.
- If the release may need to be withdrawn, the new version has an
  inverse step, and its round trips pass: older data comes back
  unchanged, and newer data loses only what the downgrade reports.

The `emodel:lineage-doc` goal generates a version graph and per-step
delta documentation from the corpus; bind it into your build so
explanations track version changes. Inspect `emodel:help` for the full
goal catalog and the [versioning/API
policy](EModel-Versioning-and-API-Policy.md)
for supported compatibility surfaces.

![Release readiness requires a complete path, successful migration assertions, and packaged runtime artifacts—not just a compilable latest Ecore.](assets/user-guide/release-readiness.svg)

Release readiness requires a complete path, successful migration
assertions, and packaged runtime artifacts—not just a compilable latest
Ecore.

### Integrating with other EMF tooling

Cambium is complementary to ModelForge for headless Java generation and
Tessera for partitioned persistence. With a model-aware offline store
such as Tessera, a schema migration still requires coordinating the
schema upgrade with the storage lifecycle; do not confuse
partition-level upgrade with concurrent model-edit conflict merging.

![Cambium provides model evolution and schema migration; Tessera supplies partitioned model persistence. Both operate on EMF models, with optional migration integration.](assets/user-guide/cambium-tessera.svg)

Cambium provides model evolution and schema migration; Tessera supplies
partitioned model persistence. Both operate on EMF models, with optional
migration integration.

Since 2.2.0, the
`emodel:write-manifest` goal generates a `<model>.evolution.json` for
Sapwood, containing ordered versions, file extensions/content types, and
Ecore/GenModel references and hashes. It is intended for Sapwood’s
TypeScript generator, requires the project’s Sapwood Java dependency,
and is designed for binding at process-classes. See the
[changelog](https://github.com/sdybiec/Cambium/blob/main/CHANGELOG.md)
for compatibility notes.

## 13. Learn through the shipped examples

The repository has three complementary Library examples, plus the core
test corpus. These are more useful for learning real transformation
semantics than a toy schema alone.

| **Example**                            | **What to study**                                                                                                                                                     |
|----------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `examples/library-dynamic-example`     | Ecore-only model and reflective copiers across 0.5.0 → 2.4.0. Inspect migrations for rename, split, externalized Person package, and containment/feature-map changes. |
| `examples/library-generated-example`   | Same Library lineage, with generated Java model types and type-safe copiers; compare each step with the dynamic variant.                                              |
| `examples/library-partitioned-example` | A partitioned ExtLibrary example with local steps, cross-partition reads and a move plan to 2.1.0; see offline and on-load walkthroughs.                              |
| `test.model` and `test`                | Historical fixtures, multi-version registration, functional tests, random-instance/property tests, and migration regression coverage.                                 |

After checking out v2.3.1 and installing prerequisites, run:

    mvn -pl examples/library-dynamic-example -am install
    mvn -pl examples/library-generated-example -am install
    mvn -pl examples/library-partitioned-example -am install

Open the test classes (e.g. LibraryDynamicUpgradeTest and
LibraryGeneratedUpgradeTest) and the example runtime facades. Read the
source and destination Ecores side by side, then the corresponding
copier. Study which source fields are preserved automatically, which
need a hook, and which tests demonstrate correctness. In the dynamic
corpus one whole-model de-duplication step is L3 and must be completed
full-DOM before proceeding out-of-core.

Start with the [side-by-side worked
example](EModel-Example-Walkthrough-Tutorial.md)
and [partitioned
example](EModel-Partitioned-Example-Walkthrough.md).

### 13.1. Library walkthrough: one lineage, two implementations

The Library example is a deliberate stress test of schema evolution, not
nine variations of a simple rename. Its ten schema versions exercise
metadata relocation, attribute transformations, duplicate
reconciliation, containment restructuring, new model data, and nested
and external package evolution. The same starting instance,
`instances/gutenberg-0.5.0.library`, is approximately 4 MB and drives
the full chain to the committed 2.4.0 golden instance.

![The Library lineage, read across each row: each arrow is one migrator and its copier.](assets/user-guide/library-lineage.png)

The Library lineage, read across each row. Each arrow represents one
migrator and its associated copier.

The source and target Ecore definitions are independent snapshots. A
step is named for its source version: `LibraryMigratorV1_1_0` upgrades
Library 1.1.0 to 2.0.0 and constructs
`LibraryUpgradeNameMatchingCopierV1_1_0`. Each variant has a package
named `migrator` and another named `upgrade`; the files share the same
names but live in different Java packages. The implementation is
intentionally hybrid in the generated series: V0_5_0, V0_6_0 and V1_0_0
still use reflection, while later steps use generated types where
useful. Both use the same underlying engine.

![Dynamic and generated migrations share the same engine. Dynamic EObjects use reflective access; generated implementations can use typed access when the target and source packages are compiled.](assets/user-guide/dynamic-generated.svg)

Dynamic and generated migrations share the same engine. Dynamic EObjects
use reflective access; generated implementations can use typed access
when the target and source packages are compiled.

| **Aspect**            | **Dynamic example**                                                        | **Generated example**                                                                                |
|-----------------------|----------------------------------------------------------------------------|------------------------------------------------------------------------------------------------------|
| Model loading         | All ten Library versions use Ecore-only descriptors and dynamic EObjects.  | Builder requests DYNAMIC descriptors for 0.5.0, 0.6.0 and 1.0.0; GENERATED from 1.1.0 onward.        |
| Copier implementation | ReflectiveEMFUtils, EObject, EClass, and structural-feature access.        | Same reflective base; generated types and getters/setters for selected complex steps.                |
| Discovery             | LibraryDynamicEvolutionBuilder reads schema resources and scans migrators. | LibraryGeneratedEvolutionBuilder uses classpath registry discovery and the reused generated bundles. |
| Run-time seam         | LibraryUpgrade facade, upgrading converter and validation.                 | Same seam; current objects can be used through typed generated APIs.                                 |

**The migration contract.** A CopierMigrator prepares a fresh
VersionCopier, copies the graph (including containments), links
cross-references, attaches the target resource and transfers XMI IDs,
then calls the copier’s finalize hook. The base copier resolves
unchanged classes and features by name. Each example step implements
only the delta that requires intervention. At the end of an upgrade the
framework returns objects for the requested target version; it does not
mutate the historical input Ecore or overwrite the original instance
merely by reading it.

Read the [shared CopierMigrator
implementation](https://github.com/sdybiec/Cambium/blob/main/emodel/src/main/java/com/humanfactor/emf/emodel/upgrade/copier/CopierMigrator.java)
and
[NameMatchingVersionCopier](https://github.com/sdybiec/Cambium/blob/main/emodel/src/main/java/com/humanfactor/emf/emodel/upgrade/copier/NameMatchingVersionCopier.java)
alongside the examples. Compare the [dynamic evolution
builder](https://github.com/sdybiec/Cambium/blob/main/examples/library-dynamic-example/src/main/java/com/humanfactor/emf/emodel/example/library/dynamic/runtime/LibraryDynamicEvolutionBuilder.java)
and [generated evolution
builder](https://github.com/sdybiec/Cambium/blob/main/examples/library-generated-example/src/main/java/com/humanfactor/emf/emodel/example/library/generated/runtime/LibraryGeneratedEvolutionBuilder.java)
to see the exact descriptor selections.

### 13.2. How the corpus changes

The following counts are from the checked-in historical Gutenberg XMI
files, not a newly executed migration. Books remain constant across all
ten versions; writer reconciliation intentionally decreases the writer
population; the introduction of Person adds patrons. Counts for split
books are shown separately to make the containment change visible.

![Categorical timeline of Gutenberg corpus counts across ten Library versions. Writers: 22,565 through 1.0.0 then 7,204. Books: 22,565 through 1.1.0, split into 2,257 borrowed and 20,308 returned through 2.3.0, rejoined at 2.4.0. Patrons: zero until 2.1.0, then 522.](assets/user-guide/categorical-timeline-of-gutenberg-corpus-counts.png)

Gutenberg corpus evolution across the ten Library snapshots. Bands span
versions with unchanged counts; the book branches show the change in
containment, not a change in total books.

![Book containment flow across the committed Gutenberg corpus: 22,565 books split into 2,257 borrowed and 20,308 returned, then rejoin at 2.4.0. Band thickness is proportional to the counts (rounded to display pixels).](assets/user-guide/book-containment-flow.svg)

Book containment flow across the committed Gutenberg corpus: 22,565
books split into 2,257 borrowed and 20,308 returned, then rejoin at
2.4.0. Band thickness is proportional to the counts (rounded to display
pixels).

| **Library version** | **Writers** | **Books (single)** | **Borrowed** | **Returned** | **Patrons** |
|---------------------|-------------|--------------------|--------------|--------------|-------------|
| 0.5.0, 0.6.0, 1.0.0 | 22,565      | 22,565             | —            | —            | 0           |
| 1.1.0               | 7,204       | 22,565             | —            | —            | 0           |
| 2.0.0               | 7,204       | —                  | 2,257        | 20,308       | 0           |
| 2.1.0–2.3.0         | 7,204       | —                  | 2,257        | 20,308       | 522         |
| 2.4.0               | 7,204       | 22,565             | —            | —            | 522         |

Source: [versioned Gutenberg instance
corpus](https://github.com/sdybiec/Cambium/tree/main/test.model/src/main/resources/model/www.humanfactor.com/Library).
An em dash indicates that a separate containment does not exist in that
schema.

The next nine subsections explain what each step changes, the relevant
hooks, the two authoring styles, and useful assertions to add when
applying the pattern to your own model.

### 13.3. 0.5.0 → 0.6.0: split a version attribute

**Schema delta.** In 0.5.0 Library.version is a string such as "0.5.0".
The next version replaces it with three integer features: version,
release and modification. The Library namespace also advances to /0.6.0.

![V0_5_0: the string version is reconstructed as three integer attributes from the target VersionIdentifier, rather than by splitting the old string.](assets/user-guide/lib-050-060.svg)

V0_5_0: the string version is reconstructed as three integer attributes
from the target VersionIdentifier, rather than by splitting the old
string.

**Copier behavior (V0_5_0).** Both implementations override
`copyAttribute`. When the source feature is Library.version, they obtain
the target VersionIdentifier from the target EModel’s package descriptor
and set the three target attributes. They deliberately write the target
version, not the three pieces of the old instance’s string. Every
unrelated attribute delegates to the inherited name-matching logic.

    VersionIdentifier v = targetEModel.getDependentEPackages()
        .get(0).getVersionId();
    ReflectiveEMFUtils.eSet(targetEObject, "version", v.getVersionNumber());
    ReflectiveEMFUtils.eSet(targetEObject, "release", v.getReleaseNumber());
    ReflectiveEMFUtils.eSet(targetEObject, "modification", v.getModificationNumber());

**Fixture and takeaway.** The original document’s version="0.5.0"
becomes version=0, release=6, modification=0. The books and writers
remain unchanged. Use this pattern when one legacy field must be
reconstructed from authoritative metadata or mapped to several typed
fields; the default copier cannot infer that intent.

View the actual copier:
[dynamic](https://github.com/sdybiec/Cambium/blob/main/examples/library-dynamic-example/src/main/java/com/humanfactor/emf/emodel/example/library/dynamic/upgrade/LibraryUpgradeNameMatchingCopierV0_5_0.java)
and
[generated](https://github.com/sdybiec/Cambium/blob/main/examples/library-generated-example/src/main/java/com/humanfactor/emf/emodel/example/library/generated/upgrade/LibraryUpgradeNameMatchingCopierV0_5_0.java).

### 13.4. 0.6.0 → 1.0.0: move version metadata into identity

**Schema delta.** Library’s three version-related attributes are
removed. The model version is inferred from the root EPackage namespace,
now http://www.humanfactor.com/Library/1.0.0.

![V0_6_0: the override suppresses the removed attributes. Schema version is distinct from the XMI serialization version.](assets/user-guide/lib-060-100.svg)

V0_6_0: the override suppresses the removed attributes. Schema version
is distinct from the XMI serialization version.

**Copier behavior (V0_6_0).** Both reflective copyAttribute overrides
suppress copying version, release and modification only on Library. The
empty branch is intentional: all other attributes go through
super.copyAttribute. The original instance can still be recognized by
namespace or a legacy content handler; the version metadata now belongs
to the schema identity rather than its data.

**Fixture and takeaway.** None of the three application version
attributes appears in the 1.0.0 fixture. Do not confuse the separate XMI
serialization version (xmi:version="2.0") with the Library’s schema
version. A deliberate removal is a semantic decision, not a failed name
match. For production, document ignored fields and declare intentional
drops when enabling strict value-carry checking.

View the actual copier:
[dynamic](https://github.com/sdybiec/Cambium/blob/main/examples/library-dynamic-example/src/main/java/com/humanfactor/emf/emodel/example/library/dynamic/upgrade/LibraryUpgradeNameMatchingCopierV0_6_0.java)
and
[generated](https://github.com/sdybiec/Cambium/blob/main/examples/library-generated-example/src/main/java/com/humanfactor/emf/emodel/example/library/generated/upgrade/LibraryUpgradeNameMatchingCopierV0_6_0.java).

### 13.5. 1.0.0 → 1.1.0: parse writer names and reconcile duplicates

**Schema delta.** Writer.name disappears. Writer gains firstName,
lastName, birthYear and deathYear. This is a data normalization step as
well as a schema change.

![V1_0_0: copyAttribute parses writer names and lifespan values; finalize remaps books to surviving writers. The pictured duplicate pair is illustrative; counts are from the committed corpus.](assets/user-guide/lib-100-110.svg)

V1_0_0: copyAttribute parses writer names and lifespan values; finalize
remaps books to surviving writers. The pictured duplicate pair is
illustrative; counts are from the committed corpus.

**Copier behavior (V1_0_0).** Both copiers use reflection in
copyAttribute to parse comma-separated name components and lifespan
expressions, initialize unknown years to −1, and fill the four new
attributes. In finalize, after copying references, they compare writers
by firstName and lastName, collect duplicate writers with books and map
those books to a surviving writer. They clear the duplicates’ book
references, remove the duplicate writers from the Library, then link
their books to the survivor; the EMF opposite keeps Book.author and
Writer.books consistent.

**Actual fixture example.** "Abbott, Eleanor Hallowell, 1872-1958"
becomes firstName = "Eleanor Hallowell", lastName = "Abbott", birthYear
= 1872, deathYear = 1958. The writer population changes from 22,565 to
7,204 (15,361 fewer writers); all 22,565 books remain.

**Developer caution.** The example’s name match is a demonstration, not
a production identity-resolution policy. Namesakes may be incorrectly
merged, special formats may need more parsing, and the nested comparison
can be expensive for large models. In the reviewed example source, the
birth-only matcher uses the birth-and-death pattern again rather than
the separately declared birth-only pattern; harden that case and null
names before reusing the parser. Test collisions, surviving IDs, book
counts and opposites. This step requires whole-model reasoning and is
undeclared (treated as L3) in the dynamic Library example’s partitioned
test; run it full-DOM before partitioned migration or redesign it.

View the actual copier:
[dynamic](https://github.com/sdybiec/Cambium/blob/main/examples/library-dynamic-example/src/main/java/com/humanfactor/emf/emodel/example/library/dynamic/upgrade/LibraryUpgradeNameMatchingCopierV1_0_0.java)
and
[generated](https://github.com/sdybiec/Cambium/blob/main/examples/library-generated-example/src/main/java/com/humanfactor/emf/emodel/example/library/generated/upgrade/LibraryUpgradeNameMatchingCopierV1_0_0.java).

### 13.6. 1.1.0 → 2.0.0: split book containment

**Schema delta.** The single Library.books containment becomes a
FeatureMap group named books with derived containment views
borrowedBooks and returnedBooks. Writer.books remains a non-containment
opposite of Book.author; the migration must not confuse it with the
Library’s containment.

![V1_1_0: copyContainment routes every copied Book into borrowedBooks or returnedBooks. The demo’s modulo rule is illustrative and does not establish real borrowing history.](assets/user-guide/lib-110-200.svg)

V1_1_0: copyContainment routes every copied Book into borrowedBooks or
returnedBooks. The demo’s modulo rule is illustrative and does not
establish real borrowing history.

**Copier behavior (V1_1_0).** Override copyContainment for
Library.books, copy each source Book with the same copier, then route
the target Book to the appropriate list. Zero-based positions divisible
by ten are borrowed; the rest are returned. This is an example routing
policy, not evidence that a book was actually borrowed.

**Reflective version** (condensed from the dynamic copier):

    List<EObject> books = ReflectiveEMFUtils.eGetAsEObjectList(
        object, "books");
    for (int i = 0; i < books.size(); i++) {
        EObject b = copy(books.get(i));
        ReflectiveEMFUtils.eAdd(copyEObject,
            i % 10 == 0 ? "borrowedBooks" : "returnedBooks", b);
    }

**Generated version** (condensed; target types are from library200,
source types from library110):

    List<Book> books = sourceLibrary.getBooks();
    for (Book book : books) {
        library200.Book b = (library200.Book) copy(book);
        if (books.indexOf(book) % 10 == 0)
            targetLibrary.getBorrowedBooks().add(b);
        else
            targetLibrary.getReturnedBooks().add(b);
    }

**Fixture and takeaway.** 2,257 books become borrowed and 20,308
returned, totaling 22,565. The dynamic version names features at
runtime; the generated version uses compile-time getters and typed
lists. In either implementation the same copier creates the target book
so reference remapping remains coherent. Production code should use an
explicit loop index rather than repeated indexOf for a long list, and
use the application’s real status mapping.

View the actual copier:
[dynamic](https://github.com/sdybiec/Cambium/blob/main/examples/library-dynamic-example/src/main/java/com/humanfactor/emf/emodel/example/library/dynamic/upgrade/LibraryUpgradeNameMatchingCopierV1_1_0.java)
and
[generated](https://github.com/sdybiec/Cambium/blob/main/examples/library-generated-example/src/main/java/com/humanfactor/emf/emodel/example/library/generated/upgrade/LibraryUpgradeNameMatchingCopierV1_1_0.java).

### 13.7. 2.0.0 → 2.1.0: introduce Person and populate patrons

**Schema delta.** Library introduces a nested EPackage Person/1.0.0
(person100), containing Person and a Gender enum, and a new
Library.patrons containment. Person includes firstName, lastName,
profession and gender. No corresponding patron objects exist in the
source model.

![V2_0_0: finalize populates the new patrons containment from the bundled CSV. Dynamic and generated factories construct Person instances in the new nested package.](assets/user-guide/lib-200-210.svg)

V2_0_0: finalize populates the new patrons containment from the bundled
CSV. Dynamic and generated factories construct Person instances in the
new nested package.

**Copier behavior (V2_0_0).** The finalize hook creates new patron
objects from a bundled Car Talk credits CSV using CarTalkPersonFactory.
The dynamic factory resolves the Person EClass from the target patrons
reference, calls EcoreUtil.create, and sets features and enum values
reflectively. The generated factory returns typed Person instances; the
copier adds them through copiedLibrary.getPatrons().addAll(persons).

**Fixture and takeaway.** The 2.1.0 golden contains 522 patrons without
changing book or writer counts. This demonstrates enrichment from
external, version-controlled input during a migration, as well as the
introduction of a nested package. In a production migration, pin and
verify enrichment data, make missing input a deliberate failure or
reported exception, and test expected counts. The example logs CSV I/O
errors rather than always failing the step.

View the actual copier:
[dynamic](https://github.com/sdybiec/Cambium/blob/main/examples/library-dynamic-example/src/main/java/com/humanfactor/emf/emodel/example/library/dynamic/upgrade/LibraryUpgradeNameMatchingCopierV2_0_0.java)
and
[generated](https://github.com/sdybiec/Cambium/blob/main/examples/library-generated-example/src/main/java/com/humanfactor/emf/emodel/example/library/generated/upgrade/LibraryUpgradeNameMatchingCopierV2_0_0.java).

### 13.8. 2.1.0 → 2.1.5: evolve a nested package

**Schema delta.** The nested Person package advances from Person/1.0.0
to Person/1.0.5 (person100 → person105). Person gains an integer
memberId; the Library version advances to 2.1.5.

![V2_1_0: getTargetEPackage redirects the nested package, then finalize assigns sequential member IDs. The IDs follow containment order.](assets/user-guide/lib-210-215.svg)

V2_1_0: getTargetEPackage redirects the nested package, then finalize
assigns sequential member IDs. The IDs follow containment order.

**Copier behavior (V2_1_0).** The getTargetEPackage override intercepts
source classes whose EPackage has the old Person namespace. It retrieves
the Person/1.0.5 VersionedEPackageDescriptor, then calls
EMFModelUtil.findEPackage on the resolved package to locate the exact
nested namespace. Dynamic and generated variants request DYNAMIC and
GENERATED descriptors respectively. The fallback delegates all other
source classes to the base copier. In finalize, the dynamic version sets
memberId reflectively, whereas the generated version iterates typed
Person objects and calls setMemberId.

    int memberId = 0;
    for (Person person : copiedLibrary.getPatrons()) {
        person.setMemberId(memberId++);
    }

**Fixture and takeaway.** The 522 patrons receive sequential IDs 0–521
in containment order. This demonstrates that dependent package versions
must evolve alongside, but independently of, the root model. Sequential
IDs are deterministic for the same input ordering; use stable business
identifiers instead where cross-file, cross-system or retry-stable
identity is required. Assert the actual target EPackage and each
patron’s memberId, not simply that the Library root is now 2.1.5.

View the actual copier:
[dynamic](https://github.com/sdybiec/Cambium/blob/main/examples/library-dynamic-example/src/main/java/com/humanfactor/emf/emodel/example/library/dynamic/upgrade/LibraryUpgradeNameMatchingCopierV2_1_0.java)
and
[generated](https://github.com/sdybiec/Cambium/blob/main/examples/library-generated-example/src/main/java/com/humanfactor/emf/emodel/example/library/generated/upgrade/LibraryUpgradeNameMatchingCopierV2_1_0.java).

### 13.9. 2.1.5 → 2.2.0: extract Person into an external model

**Schema delta.** Person is no longer a Library subpackage. Person/1.0.5
becomes the top-level Person/1.1.0 EPackage, and Library.patrons
references the external Person EClass. The Library still contains the
patron objects; moving the package definition does not move these
instances into another resource.

![V2_1_5: getTargetEPackage resolves Person in a separate top-level EPackage. The type definition moves, not the contained patron objects.](assets/user-guide/lib-215-220.svg)

V2_1_5: getTargetEPackage resolves Person in a separate top-level
EPackage. The type definition moves, not the contained patron objects.

**Copier behavior (V2_1_5).** The active getTargetEPackage override
matches Person/1.0.5 and requests the Person/1.1.0 descriptor. Since
this is now an external root package, the copier returns
descriptor.getEPackage() directly rather than searching nested
subpackages. The rest of the graph is copied by name; finalize merely
logs the transition (the generated variant also casts the root). The
runtime evolution declares the dependent external package at the target
version.

**Fixture and takeaway.** The patron count stays 522 and memberIds are
carried across. This demonstrates type relocation without a rename:
matching Person by simple class name alone would not suffice to choose
its new package. Test registration, resolution, serialization and
references to the correct external package in the deployed environment.

View the actual copier:
[dynamic](https://github.com/sdybiec/Cambium/blob/main/examples/library-dynamic-example/src/main/java/com/humanfactor/emf/emodel/example/library/dynamic/upgrade/LibraryUpgradeNameMatchingCopierV2_1_5.java)
and
[generated](https://github.com/sdybiec/Cambium/blob/main/examples/library-generated-example/src/main/java/com/humanfactor/emf/emodel/example/library/generated/upgrade/LibraryUpgradeNameMatchingCopierV2_1_5.java).

### 13.10. 2.2.0 → 2.3.0: land on the living model

**Schema delta.** The Library metamodel now lives in the unsuffixed
package library with a versioned nsURI ending /2.3.0; the external
Person dependency advances from /1.1.0 to /1.1.1. The 2.3.0 package is
the current model in test.model.library, even though the overall example
continues to the historical corpus’s 2.4.0 target.

![V2_2_0: the base name-matching copier carries unchanged domain values into the living model and its updated dependent package.](assets/user-guide/lib-220-230.svg)

V2_2_0: the base name-matching copier carries unchanged domain values
into the living model and its updated dependent package.

**Copier behavior (V2_2_0).** No custom conversion is necessary.
NameMatchingVersionCopier maps features into target descriptors, and
finalize only logs source and target package namespaces (the generated
implementation also casts to the living Library type). This step shows
the distinction between Java package name and version identity: an
unsuffixed package is not an unversioned nsURI.

**Fixture and takeaway.** 7,204 writers, 2,257 borrowed books, 20,308
returned books and 522 patrons are carried across. The important
assertion is that every object uses the target’s expected EPackage and
all references resolve. A pure identity change can be a meaningful step
even when the domain values are unchanged.

View the actual copier:
[dynamic](https://github.com/sdybiec/Cambium/blob/main/examples/library-dynamic-example/src/main/java/com/humanfactor/emf/emodel/example/library/dynamic/upgrade/LibraryUpgradeNameMatchingCopierV2_2_0.java)
and
[generated](https://github.com/sdybiec/Cambium/blob/main/examples/library-generated-example/src/main/java/com/humanfactor/emf/emodel/example/library/generated/upgrade/LibraryUpgradeNameMatchingCopierV2_2_0.java).

### 13.11. 2.3.0 → 2.4.0: merge containments and change an attribute type

**Schema delta.** Library’s FeatureMap books and its
borrowedBooks/returnedBooks views are replaced by a single ordinary
books containment. Book.pages changes from EInt to EString. The target
references external Person/1.1.0 again (as declared by the 2.4.0 Ecore);
package dependency versions need not numerically track Library’s
version.

![V2_3_0: copyAttribute converts pages and skips the FeatureMap, copyReferences filters reference candidates, and finalize combines the two lists. The resulting order is borrowed then returned.](assets/user-guide/lib-230-240.svg)

V2_3_0: copyAttribute converts pages and skips the FeatureMap,
copyReferences filters reference candidates, and finalize combines the
two lists. The resulting order is borrowed then returned.

**Copier behavior (V2_3_0).** Three hooks cooperate. copyAttribute skips
the source FeatureMap books attribute because its target counterpart is
a reference, and renders an explicitly set pages value with
String.valueOf. copyReferences iterates only ordinary, non-derived,
changeable non-containment/non-container EReferences to avoid trying to
copy FeatureMap entries as regular references. finalize merges
borrowedBooks first, then returnedBooks, into a single target
containment, copying each Book through the copier and reconnecting its
author to the correct target Writer. EMF maintains the Writer.books
opposite when that author is assigned.

**Two implementations.** The dynamic merge uses ReflectiveEMFUtils and
counterpart(sourceAuthor), which can preserve a partition link rather
than forcing a neighbor to load. After late book copies it calls
copyXMIIDs() again. The generated merge uses typed source and target
Book/Writer and Library.getBooks(), resolving a source author through
the existing copy map with get(sourceAuthor). Both use reflective
attribute conversion and reference filtering; the final containment
repair is where the styles diverge.

**Fixture and takeaway.** The split lists merge to 22,565 books (2,257 +
20,308), 7,204 writers and 522 patrons. For an actual fixture book, "A
Study of Fairy Tales", the serialized pages value appears as 261 in both
XMI files, but the target EAttribute’s type is EString rather than EInt.
Verify datatype and semantic value in memory—not just the textual
serialization. Because merge order is borrowed then returned, it does
not in general restore the original pre-split ordering. In a real
migration, explicitly test order where it is significant, absent versus
explicit default values, author opposites, and the transfer of XMI IDs
for objects copied in finalize.

View the actual copier:
[dynamic](https://github.com/sdybiec/Cambium/blob/main/examples/library-dynamic-example/src/main/java/com/humanfactor/emf/emodel/example/library/dynamic/upgrade/LibraryUpgradeNameMatchingCopierV2_3_0.java)
and
[generated](https://github.com/sdybiec/Cambium/blob/main/examples/library-generated-example/src/main/java/com/humanfactor/emf/emodel/example/library/generated/upgrade/LibraryUpgradeNameMatchingCopierV2_3_0.java).

### 13.12. How to validate and extend the example

The example acceptance tests load the 0.5.0 fixture through the actual
LibraryUpgrade facade, supply 2.4.0 as the target content type to
UpgradingURIConverter, parse the migrated stream, resolve references,
verify the terminal namespace, validate the root and compare it with the
committed 2.4.0 golden. They do not require a running Eclipse workbench.

| **Test or corpus**          | **What it establishes**                                                                                                                                                                   |
|-----------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| LibraryDynamicUpgradeTest   | All-dynamic execution. Compares the terminal graph for object counts and identical attribute values at corresponding containment positions. Does not require identical reference targets. |
| LibraryGeneratedUpgradeTest | Generated-package execution. Compares the terminal graph with the golden using equality ignoring order of set-like non-containment references.                                            |
| ModelVersionUpgradeTest     | Core acceptance harness checks individual adjacent migrations against known-good fixtures, in addition to exercising generated/dynamic copying.                                           |
| StepPropertyTest            | Additional randomized coverage of core corpus migrators: value carry, ID preservation and determinism; separate from the example-specific golden tests.                                   |

Source: [dynamic acceptance
test](https://github.com/sdybiec/Cambium/blob/main/examples/library-dynamic-example/src/test/java/com/humanfactor/emf/emodel/example/library/dynamic/LibraryDynamicUpgradeTest.java),
[generated acceptance
test](https://github.com/sdybiec/Cambium/blob/main/examples/library-generated-example/src/test/java/com/humanfactor/emf/emodel/example/library/generated/LibraryGeneratedUpgradeTest.java),
and [corpus test
cases](Library-Evolution-Test-Cases.md).

**Interpret equality carefully.** Writer de-duplication can leave
attribute-identical writers. The dynamic comparison permits differences
in reference-target identity; the generated comparison is stronger.
Neither result should be generalized into a guarantee that any
reflective migration preserves all reference semantics. For your own
models, make assertions over stable object IDs, referential integrity
and business facts as well as counts and attributes. Test a step
independently before testing the whole lineage, so a failing final
golden can be localized to its earliest incorrect transformation.

To study a step, start with the two Ecores and the two copiers linked
above, then inspect LibraryMigratorVx_y_z for the actual source and
target namespace declaration. Set a breakpoint in createCopier,
copyAttribute, copyContainment, getTargetEPackage or finalize as
appropriate. Run each example module from the root reactor as described
above. Review the target fixture in addition to the console’s validation
and migration timing.

**Suggested exercise.** Add one custom, well-defined change to a
disposable copy of the example. Scaffold a new version and adjacent
migrator, write the equivalent reflective and type-safe transformations
if both forms are needed, and assert the domain values on a small
fixture before testing Gutenberg. Leave the nine existing
transformations unchanged. The goal is to learn the pattern of adding a
new step while preserving the old lineage.

## 14. Troubleshooting quick reference

| **Symptom**                                 | **Likely cause and next action**                                                                                                                                                      |
|---------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| “release version 17 not supported”          | Maven runs under an older JDK. Inspect `mvn -version`, correct JAVA_HOME, then rebuild.                                                                                               |
| “The evolution has no versions”             | `emodel:batch-upgrade` on Cambium 2.3.0 cannot see `plugin.xml` registrations from inside Maven. Use 2.3.1.                                                                           |
| Eclipse cannot install or render icons      | Eclipse release is too old or missing SWT SVG fragment. Use Eclipse 2025-06+ and allow required update sites.                                                                         |
| “Unable to find an EModel for content type” | Namespace isn’t registered, the classpath lacks historical Ecore/plugin.xml, or legacy alias is missing. Rebuild and inspect discovery. Adopted plain Maven models should use 2.1.1+. |
| ClassCastException in a generated copier    | Historical step may target a living package that advanced. Run check-copier-targets and re-point or redesign the copier.                                                              |
| GAP/STUB/MISSING                            | Schema changes not covered, TODO remains, or migrator absent. Open the step, implement, and run value-specific tests.                                                                 |
| Stale evolution resource                    | Build classes, use write-evolution, then check-evolution; verify portable paths.                                                                                                      |
| Batch job leaves failures                   | Check audit/category and dead-letter diagnosis, repair step or input, re-run a known clean output (or verified resume).                                                               |
| Heap pressure or slow upgrade               | Measure peak heap and step timings, set size cap, profile model shape; consider Tessera if partitionable.                                                                             |
| Partition driver rejects mixed versions     | Complete the earlier on-load drain; ensure uniform version and consistent storage before attempting the driver.                                                                       |
| On-load neighbor read fails                 | Missing source-version original or wrong deployment path. Stop incompatible writers; restore known-good model or use a rehearsed recovery plan, then drain and verify.                |

## Source and further reading

Primary material is linked throughout: pages of this site, and project
files on GitHub. This site has current,
searchable tutorials, module pages, API references and Eclipse video
clips. Visual identity: [Cambium brand
guide](https://github.com/sdybiec/Cambium/blob/main/docs/branding/README.md).

This is a source-based user guide synthesizing existing documentation
and implementation rather than a new API specification. The commands are
adapted from the project’s supported examples and verified against its
documentation and relevant source; they were not executed in this
document-production environment. Illustrative Widget/Item and Foo
samples are not pre-existing complete runnable models. The actual
Library examples are the recommended way to exercise the full
implementation.
