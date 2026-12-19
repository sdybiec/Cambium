/**
 * <b>Downgrade</b>: takes a model back to an older version of its evolution, for rolling a deployment back or for
 * exporting a copy to an application that reads only an older version.
 * <p>
 * A downgrade runs <em>inverse steps</em>, newest first. An inverse step is an ordinary
 * {@link com.humanfactor.emf.emodel.registry.IMigrator}, usually a
 * {@link com.humanfactor.emf.emodel.upgrade.copier.CopierMigrator}, from a version's package back to the package of
 * an older version; {@link com.humanfactor.emf.emodel.downgrade.InverseSteps} holds them, apart from the forward
 * steps. {@link com.humanfactor.emf.emodel.downgrade.ModelDowngrader} plans and runs the chain and measures what
 * it loses: every value an inverse step could not carry back. In
 * {@link com.humanfactor.emf.emodel.downgrade.DowngradeMode#ROLLBACK} any loss stops the downgrade unless it is
 * accepted; in {@link com.humanfactor.emf.emodel.downgrade.DowngradeMode#EXPORT} it is reported.
 * {@link com.humanfactor.emf.emodel.downgrade.DowngradeCli} downgrades a directory of models.
 * <p>
 * The design is <a href="https://sdybiec.github.io/Cambium/EModel-Downgrade-Design/">Downgrade</a>.
 *
 * @since 1.0.0
 */
package com.humanfactor.emf.emodel.downgrade;
