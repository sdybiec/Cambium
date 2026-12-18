/**
 * Out-of-core migration: migrates a model that <a href="https://sdybiec.github.io/Tessera/">Tessera</a>
 * has partitioned, one partition at a time, so that peak memory follows the largest partition rather than the
 * whole model.
 * <p>
 * {@link com.humanfactor.emf.emodel.partitioning.PartitionedMigrationDriver} runs a version chain whose steps
 * declare their {@link com.humanfactor.emf.emodel.upgrade.copier.MigrationLocality} (L0 or L1), stages every
 * migrated partition, checks the staged model with a
 * {@link com.humanfactor.emf.emodel.partitioning.PartitionVerifier}, and publishes it all at once, by
 * {@link com.humanfactor.emf.emodel.partitioning.DirectorySwap} or a Tessera {@code ManifestCommit}. An L1 step
 * reads other partitions through {@link com.humanfactor.emf.emodel.partitioning.TesseraNeighbourReader} or
 * {@link com.humanfactor.emf.emodel.partitioning.LruNeighbourReader}, holding a bounded number of them.
 * <p>
 * The design, and measurements, are in <i>docs/EModel-Out-of-Core-Migration-Design.md</i>; the user guide is
 * <i>docs/EModel-Partitioned-Migration.md</i>.
 *
 * @since 1.1.0
 */
package com.humanfactor.emf.emodel.partitioning;
