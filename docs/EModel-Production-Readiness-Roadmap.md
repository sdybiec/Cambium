# EModel Production-Readiness Roadmap

Where the framework needs investment to move from a capable internal framework to something a
team can safely adopt for real data. Items are grounded in the current code (evidence cited) and
prioritized by how much each blocks a real deployment.

**What's already production-shaped** (not repeated below): the chained-migration pipeline (version
detection → per-step copier → validation policy → metrics/monitor), both dynamic and generated
model support, brown-field adoption + freeze-and-bump, the authoring tooling (adopt, add-version,
diff-versions, check-coverage, new-migrator with rename detection, Eclipse wizards, scaffolds,
archetype), the batch + single CLIs with per-file failure isolation, and a real multi-version
corpus with golden verification.

Priority key: **P0** = safety blocker (don't run on irreplaceable data without it) · **P1** =
robustness/scale · **P2** = operability/coverage · **P3** = release/ecosystem.
Size is rough (S ≤ few days, M ≤ ~2 weeks, L = larger).

---

## P0 — Safety blockers

### PR-1 · Atomic, recoverable, auditable batch upgrades — P0 — **DONE**
**Problem.** `BatchUpgrader` isolates per-file failures but writes with no atomicity, no backup, no
resume, and no run manifest. A crash, disk-full, or subtly-wrong migrator can leave a directory
half-migrated with no undo. (Only `SingleUpgradeCli` has a dry run; batch has none.)
**Feature.** Write-to-temp + atomic rename; opt-in per-file backup; a batch `--dry-run`; resumable
runs (skip already-migrated, checkpoint); a machine-readable run manifest/audit log of what changed.
**Accept.** A kill -9 mid-run leaves every input either untouched or fully migrated; a manifest lists
each file's outcome; `--dry-run` reports the plan without writing.

### PR-2 · Guaranteed reversibility (verified backup / downgrade) — P0 — **DONE (backup+restore; downgrade phase 1 in 2.3.0)**
**Done.** Verified, hash-recorded backups (`backup-manifest.tsv`; the copy is verified before the
original is overwritten) plus a one-command `RestoreCli` that reproduces the exact pre-upgrade bytes and
verifies them against the manifest — covered by a corpus test (exact-byte restore; tampered-backup
detection). **Downgrade, phase 1 (2.3.0):** opt-in inverse steps, a downgrade that measures and reports every value
it cannot carry back, and `DowngradeCli` / `emodel:downgrade` to roll models back in place (all or nothing, with a
verified backup) or export copies; see [Rolling back and exporting](EModel-Downgrade.md). Partitioned models and
the IDE are phase 2.


**Problem.** Migration is forward-only; combined with PR-1 a bad upgrade is unrecoverable.
**Feature.** At minimum a *verified* backup per instance (hash-checked, restorable by a `restore`
command). Optionally a downgrade path where migrators declare an inverse.
**Accept.** After any upgrade, a single command restores the exact pre-upgrade bytes for every
instance; restore is covered by a corpus test.

### PR-3 · Untrusted-input hardening (XXE / entity-expansion) — P0 — **DONE**
**Problem.** `VersionExtractorContentHandler` parses instance files with a bare
`SAXParserFactory.newInstance()` — no `FEATURE_SECURE_PROCESSING`, no disallow-DOCTYPE, no
entity/size limits. XMI loading of untrusted files is likewise unbounded. XXE + billion-laughs DoS
exposure for any externally-sourced instance.
**Feature.** Harden all instance parsing: secure processing on, external entities/DTDs disabled,
input size/entity limits; a documented trust-boundary contract.
**Accept.** A test feeds a malicious DOCTYPE/entity payload and the parser rejects it (no external
fetch, bounded memory); happy-path detection unchanged.

### PR-4 · Instance-level migration verification — P0 — **DONE**
**Problem.** `check-coverage` is schema-level. There is no built-in check that a migration preserved
what it should at the instance level — the reflective-vs-type-safe divergence found in the example
work was caught only by a hand-written golden comparator.
**Feature.** A reusable post-migration verification pass: object-count-by-class conservation,
referential integrity (no dangling/duplicated refs), no silent data loss on unmapped features, with
a pluggable per-model invariant hook. Wire it into `ValidationPolicy`.
**Accept.** A deliberately lossy migrator is flagged by the verifier on the corpus; the honest
dynamic-vs-golden data-equivalence check from the examples generalizes into this API.

## P1 — Robustness & scale

### PR-5 · Context-scoped registries (concurrency / multi-tenancy) — P1 — **DONE (scoped)**
**Problem.** The pipeline was thought to rely on process-global mutable singletons throughout.
**Finding.** The upgrade <em>hot path</em> is already context-scoped: `EModelEvolutionModelUpgrader`
resolves every model/migrator off its supplied `EModelEvolution` instance (migrators are wired into the
`EModel` graph) and works in its own `ResourceSet`. The genuine hazard was narrower — the global
<em>discovery</em> registries (`EModelEvolutionRegistry`, `IMigratorRegistry`) both `extends HashMap`,
so concurrent bootstrap/lazy-resolve could corrupt the shared map.
**Done.** Backed both discovery registries with `ConcurrentHashMap` (keys/values are non-null; lazy
descriptor resolution is idempotent, so check-then-put is race-safe); documented the isolation contract
(for multi-tenant use, give each lineage its own evolution + `ResourceSet` + converter — the facade
pattern the examples already use); added `ConcurrentUpgradeIsolationTest` (six independent evolutions
upgrade concurrently with no cross-talk).
**Not done (follow-up).** Concurrent *bootstrap* of the classpath-scan `ProjectMap` was not stress-tested
here; multi-tenant servers should build evolutions once and reuse them.

### PR-6 · Large-model / streaming / out-of-core support — P1 — **DONE (cut A: safety & predictability; cut B: out-of-core for partitioned models, 1.1.0)**
**Done (cut A).** The full-DOM engine is now safe and predictable at scale. **Cancellation** via the existing
`Monitor` is wired into the chain — `setCanceled(true)` stops the upgrade at its next checkpoint (between
version steps, before load/save) with a `MigrationCancelledException`, and `BatchUpgrader` stops between and
during files — so *"cancellation stops a run promptly"* is met. A **pre-flight `ResourceBudget` size guard**
refuses/warns on an oversized instance before the full-DOM load (`--max-bytes` / `--on-oversize`), and
`SingleUpgradeCli --measure-heap` reports peak heap so limits are sized from measurement. The memory model
(~2× per step, several× serialized size resident), limits, and cancellation are documented in
`docs/EModel-Large-Models.md`. Covered by `ResourceBudgetTest` and `LargeModelGuardTest` (refuse/warn +
batch/engine cancellation); the heavy corpus regression stays green.
**Deferred (cut B/C — the out-of-core acceptance).** *"A model an order of magnitude larger than a heap-full
DOM upgrades within a bounded heap"* is **not** met by cut A and cannot be without changing the migration
model: the name-matching copier needs the whole graph resident. It requires either **partitioned/fragmented
resources** (migrate fragment-by-fragment — cut B, L) or a **lazy-loading CDO/DB-backed store** (cut C, L+),
both larger efforts with new fixtures/dependencies. Cut A makes the current engine safe at its real ceiling;
B/C raise the ceiling.
**Done (cut B, 1.1.0).** A model partitioned by Tessera migrates one partition at a time in the
`emodel-partitioning` module ([Migrating partitioned models](EModel-Partitioned-Migration.md);
[design](EModel-Out-of-Core-Migration-Design.md)), for chains of L0 and L1 steps declared with
`@MigrationLocality`, so the acceptance is met for partitioned models: the scheduled Large models workflow migrates
890,000 objects in 56–80 MB, where the full-DOM migration needs 768–896 MB, and checks the result partition by
partition. Not covered: models that are not partitioned (cut C), steps that move objects between partitions (L2),
and upgrade on load.

**Problem.** Everything is full-DOM XMI in memory (4 MB ≈ 130 s reflective). No streaming, chunking,
CDO/DB-backed, or binary-resource path.
**Feature.** Bounded-memory/streamed or partitioned migration for large resources; a CDO / binary /
non-file resource story; cancellation via the existing `Monitor`; documented size limits.
**Accept.** A model an order of magnitude larger than a heap-full DOM upgrades within a bounded heap;
cancellation stops a run promptly.

### PR-7 · Structured failure taxonomy & dead-letter handling — P1 — **DONE**
**Problem.** Policy is only `OFF/STRICT/WARN`; failures are logged strings.
**Feature.** Machine-readable per-step/per-object error records (which feature of which object failed
on which step, and why); continue-vs-abort policy with a dead-letter sink for failed instances.
**Accept.** A batch with mixed good/bad instances yields a structured report; failed instances land
in a dead-letter location with their diagnostics.

## P2 — Operability & migration coverage

### PR-8 · Observability (metrics export, run IDs, audit trail, log hygiene) — P2 — **DONE**
**Done.** A `RunId` (`run-<UTC instant>-<hex>`) stamps every batch run and is echoed through the log, the
`upgrade-manifest.tsv`, and `BatchUpgradeReport`. A dependency-free `MetricsExporter` renders both
`MigrationMetrics` (per-instance, per-step timing) and `BatchUpgradeReport` (whole run) as JSON or CSV;
each batch run writes a machine-readable JSON **audit record** (`run-audit.json`: run id, start/finish,
counts, per-file outcome — `--audit`/`--no-audit`), and `SingleUpgradeCli --metrics <file>` exports a
single run's timing (CSV or JSON by extension). The framework's logging contract (ERROR = unrecovered,
WARN = degraded-but-recovered, INFO = run milestones, DEBUG = per-file detail) is documented in
`docs/EModel-Observability.md`, and the in-repo handled-condition ERROR sites on the migration path were
reclassified to WARN. Covered by `MetricsExportTest` (run id + audit shape + metrics JSON/CSV + escaping).
**Not done (dependency).** The `Unable to find package descriptor for nsURI …` ERROR noise during a
standalone registry scan originates in the external `com.humanfactor.emf.util.projectmap.standalone`
dependency (not recompilable here); it is a documented, handled scan probe with a one-line logger-config
mitigation (and it runs once if evolutions are built once and reused). No OpenTelemetry exporter yet —
JSON/CSV cover the metrics-pipeline need; OTel is a thin follow-up.

**Problem.** `MigrationMetrics` is render-to-string only; logging levels are inconsistent (handled
conditions logged at ERROR — visible in the standalone registry scans).
**Feature.** JSON/CSV/OpenTelemetry metrics export; per-run IDs and audit trail; a logging-level pass.
**Accept.** A run emits machine-readable metrics + an audit record; no handled condition logs at ERROR.

### PR-9 · Migration scenario breadth + authoring safety — P2 — **DONE**
**Done.** Three scenarios were added to the taxonomy — `feature-deletion` (the copier drops an
unmatched feature *silently*; the stub is where the loss is made intentional or the value salvaged),
`split-one-to-many` (fan one source object out into several targets — `copyContainment`), and
`cross-model-reference-rewrite` (re-point a non-containment reference across models — `copyReference`)
— each with a pre-stubbed hook and guidance (`MigratorScaffold`, verified in `MigratorScaffoldTest`).
`new-migrator` now scaffolds a **runnable isolated test** per migrator (`MigratorTestScaffold`,
on by default) asserting the step declares the exact source/target nsURIs — a wiring bug that silently
skips a step otherwise; the generated test was verified to compile and pass against the corpus's real
`LibraryMigratorV2_3_0`. The **behavioural gap check** — "a migrator that ignores a changed feature is
flagged" — is served by the existing schema-level `check-coverage` (`MigrationCoverageEngine`), which
cross-references the schema delta against the copier source and reports unaddressed changes.
**Done in 2.0.** Property-based testing of a single step (`StepPropertyTest` over random instances from
`RandomInstances`, every step of both test lineages), and a runtime "every feature carried a value across" check
(`ValueCarryPolicy`, `VersionCopier.checkValuesCarried`, with `declareHandled` for a step that carries a value
elsewhere or drops it on purpose), beside the static `check-coverage`. The random instances found two crashes and
an undeclared drop in the Library corpus's steps, now fixed.

**Problem.** The `MigrationScenario` taxonomy (attribute transform, containment restructure, type
relocation, feature move, enum remap, multiplicity change, superclass extraction, post-copy fixup)
has no first-class **feature/class deletion, split-one-into-many, or cross-model reference rewrite**;
scenarios are stubs (transforms are hand-written); there's no single-step unit-test scaffolding and
no behavioural check that a migrator touches every changed feature.
**Feature.** Add the missing scenarios; generate a per-step unit-test harness from `new-migrator`;
add property-based/fuzz testing of a step; a behavioural coverage check (every changed feature is
handled) complementing the schema-level `check-coverage`.
**Accept.** A migrator that ignores a changed feature is flagged; each generated migrator ships a
runnable isolated test.

## P3 — Release & ecosystem maturity

### PR-10 · Ship a released, versioned, changelogged framework — P3 — **DONE (infra); publish needs credentials**
**Done.** `CHANGELOG.md` (Keep-a-Changelog); a versioning + API-compatibility policy designating the
public API surface (`docs/EModel-Versioning-and-API-Policy.md`); a `RELEASING.md` runbook for both
channels; and the Maven release scaffolding — property-driven `distributionManagement` (inert for
normal builds) plus a `publish` profile that attaches `-javadoc.jar`s and GPG-signs artifacts
(release-only; the javadoc jar was verified to build). A CI workflow (`.github/workflows/ci.yml`)
builds+tests the reactor on a JDK 17/21 matrix.
**Maven Central** (added later): the `publish` profile became the `central` profile, which publishes through the
Central Portal with `central-publishing-maven-plugin`, and the **Publish to Maven Central** workflow
(`.github/workflows/central.yml`) runs it on a release tag; see
[RELEASING.md](../RELEASING.md#publish-to-maven-central).
**Needs a human (credentials/decisions).** The Central Portal namespace (`com.humanfactor`), a Portal user token
and a GPG key, stored as this repository's secrets; hosting the p2 update site needs a static host. These are
intentionally left to a maintainer — the process is a documented, credentialed button-press now. Original scope
below.


**Problem.** `-SNAPSHOT` only, local `file://` p2 mirror, no `distributionManagement`, no published
Maven Central / p2 update site, no CHANGELOG, and almost no API-stability signals (`@since`, OSGi
package versions largely absent). Adopters can't depend on it.
**Feature.** Published versioned Maven + p2 artifacts; a semantic-versioning + API-compatibility
policy with a designated public API surface; a CHANGELOG; a CI compatibility matrix across EMF/JDK
versions.
**Accept.** A downstream consumer resolves a released (non-SNAPSHOT) coordinate; the public API is
demarcated and versioned; releases are changelogged.

### PR-11 · Format & provenance breadth — P3 — **DONE**
**Done.** A format-agnostic migration entry point — `EModelEvolutionModelUpgrader.upgrade(EObject, EModel,
EModel, Monitor)` — takes an already-loaded object and returns the upgraded object, leaving load/save to the
caller's `Resource.Factory`, so the copier chain (which only ever touches `EObject`s) runs over **any**
EMF-supported serialization: XMI, EMF **binary** (`BinaryResourceImpl`), JSON (with an EMF-JSON factory), or a
custom factory. `findEModelForInstance(EObject)` resolves the source version from a loaded object's nsURI (the
byte-peeking detection is XML-only), and a detached root is tolerated. `MultiFormatUpgradeTest` proves a
**binary** instance upgrades data-equivalently to the in-memory path. Provenance is documented
(`docs/EModel-Example-Provenance.md`) and attributed at source: the worked examples + corpus are the in-house
`humanfactor.com/Library` model (no third-party license); the brown-field Extended Library on-ramp is derived
from Eclipse EMF's `org.eclipse.emf.examples.library` and carries EPL-2.0 provenance. See also
`docs/EModel-Instance-Formats.md`.
**Not done (follow-up).** Auto version-detection remains XML-only (a non-XMI instance identifies its version
from the loaded object, not its bytes), and `BatchUpgradeCli` still drives the XML stream path — batching
non-XMI instances means looping the object-level entry point with the app's factory; composing this with the
large-model/streaming work (PR-6) is the natural next step.

**Problem.** XMI-only; the bundled Extended Library example is EPL-origin.
**Feature.** JSON/binary-EMF instance support (composes with PR-6); confirm and document
license/provenance for shipped example content.
**Accept.** A non-XMI instance upgrades through the same pipeline; example provenance is documented.

---

## Suggested first slice

The three that move it from "impressive internal framework" to "adoptable," small enough to land
quickly and testable against the existing corpus:

1. **PR-3** (XXE hardening) — S, self-contained, high risk-reduction.
2. **PR-1** (atomic write + backup in the batch path) — the "safe on real files" line.
3. **PR-5** (context-scoped registries) — removes the global-singleton concurrency hazard.

PR-10 (a real release) is the fourth, and the one that unblocks external adoption once the above make
the runtime safe.
