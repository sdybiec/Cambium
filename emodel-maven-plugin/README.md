# emodel-maven-plugin — the Maven goals

The `emodel` Maven goals: thin mojo adapters over the [emodel-tools-core](../emodel-tools-core)
engines (and, for `batch-upgrade`, over the `emodel` runtime). Goal prefix: **`emodel`**.

| Goal | Does |
|---|---|
| `emodel:add-version` | Scaffold a new version's Ecore/genmodel |
| `emodel:new-migrator` | Scaffold a migrator + type-safe copier for a step |
| `emodel:reconcile-migrator` | Regenerate-or-merge a copier as the schema evolves |
| `emodel:diff-versions` | Diff two versions (rename/move detection) |
| `emodel:check-coverage` | Guard that a copier handles its step's delta |
| `emodel:check-schema-shape` | Lint a version's Ecore for performance-risky shapes (feature maps) |
| `emodel:new-migration-test` | Scaffold a migration test |
| `emodel:freeze-and-bump` | One-step live-model evolution |
| `emodel:adopt` | Brown-field: adopt an existing EMF model |
| `emodel:generate-runtime` | Generate the `<Model>Upgrade` runtime facade |
| `emodel:write-evolution` | Re-emit a portable `<model>.evolution` snapshot (for scan-free read-mode) |
| `emodel:write-manifest` | Write the evolution manifest for Sapwood's TypeScript code generator on every build, into the build output with the package files it names (the project depends on `com.humanfactor.sapwood:sapwood-java`, 0.1.0 or later, from Maven Central) |
| `emodel:check-evolution` | Check that a committed `.evolution` snapshot is current with the lineage |
| `emodel:lineage-doc` / `status` / `check-lineage` / `check-copier-targets` | Lineage docs & guards |
| `emodel:batch-upgrade` | Bulk-upgrade real instances (drives the runtime CLI) |
| `emodel:downgrade` | Take instances back to an older version: export copies or roll back in place (drives the runtime CLI) |
| `emodel:partitioned-upgrade` | Migrate a Tessera-partitioned model one partition at a time (drives `emodel-partitioning`'s CLI; the project depends on `emodel-partitioning`) |

The full authoring workflow is in the [Developer On-Ramp](../docs/EModel-Developer-On-Ramp.md).
Depends on `emodel-tools-core`. See the [Architecture map](../docs/EModel-Architecture.md).
