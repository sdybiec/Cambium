# emodel — the core

The foundation module every other module depends on. It contains:

- **The EModel metamodel** (`com.humanfactor.emf.emodel`) — `EModelEvolution`, `EModel`, `Migrator`,
  `EPackageEvolution`, `VersionedEPackageDescriptor`, `ResourceDescriptor`, … — generated from
  `model/emodel.ecore` + `model/emodel.genmodel` (the source of truth).
- **The runtime upgrade engine** (`…emodel.upgrade`) — `EModelEvolutionModelUpgrader`,
  `UpgradingResourceSet` — and the per-step transforms (`…emodel.upgrade.copier`:
  `CopierMigrator`, `VersionCopier`, `NameMatchingVersionCopier`).
- **Downgrade** (`…emodel.downgrade`, 2.3.0) — inverse steps (`InverseSteps`), `ModelDowngrader`, which takes a
  model back and reports every value it cannot carry, and `DowngradeCli`. See
  [Rolling back and exporting](../docs/EModel-Downgrade.md).
- **The registries + discovery** (`…emodel.registry`) — `IMigrator.Registry`,
  `ClasspathMigratorScanner`, `EModelExtensionReader`.
- **The version & batch-upgrade API** (`com.humanfactor.emf.upgrade`) — `VersionIdentifier`,
  `UpgradingURIConverter`, `ValidationPolicy`, `BatchUpgrader`/`BatchUpgradeCli`.
- **`.evolution` read/write + scan-free load** (`…emodel.util`) — `EModelEvolutionUtil`,
  `ResourceEvolutionSource`.

Each package carries a `package-info.java` overview. Packaged as an OSGi bundle.

## Regenerating the metamodel

Edit `model/emodel.ecore` + `model/emodel.genmodel`, then:

```
mvn -pl emodel -Pgenerate-model generate-sources
```

JMerge preserves `@generated NOT` members. Do **not** hand-edit the generated `*Impl` classes as the
authoritative change — see [CONTRIBUTING](../CONTRIBUTING.md).

See the [Architecture map](../docs/EModel-Architecture.md) and [Glossary](../docs/EModel-Glossary.md).
