package com.humanfactor.emf.tools.maven;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;

import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.Component;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.MavenProject;
import org.sonatype.plexus.build.incremental.BuildContext;

import com.humanfactor.emf.tools.spec.CopierStyle;
import com.humanfactor.emf.tools.spec.EModelProjectSpec;
import com.humanfactor.emf.tools.engine.FreezeAndBumpEngine;
import com.humanfactor.emf.tools.spec.FreezeAndBumpSpec;
import com.humanfactor.emf.tools.spec.MigrationScenario;
import com.humanfactor.emf.tools.ScaffoldException;

/**
 * Composite <b>freeze-and-bump</b> version add for a live-application model — one command
 * that does the three order-sensitive steps a hand-run bump gets wrong (see
 * docs/EModel-Developer-On-Ramp.md):
 *
 * <ol>
 * <li>freeze the living model's <i>current</i> schema into a version-suffixed snapshot in
 * the corpus (so old instances stay readable);</li>
 * <li>bump the living {@code .ecore}'s nsURI to the new version;</li>
 * <li>scaffold the copier/migrator pair from the frozen snapshot to the living model.</li>
 * </ol>
 *
 * <p>The freeze is taken from the living Ecore read <i>before</i> the bump, so it can never
 * capture a half-edited new schema. Runs standalone:
 * <pre>{@code
 * mvn com.humanfactor.emf:emodel-maven-plugin:freeze-and-bump \
 *     -Demf.modelName=Widget -Demf.newVersion=2.0.0 \
 *     -Demf.basePackage=com.acme.model \
 *     -Demf.livingEcore=src/main/resources/model/widget.ecore \
 *     -Demf.livingGenmodel=src/main/resources/model/widget.genmodel
 * }</pre>
 */
@Mojo(name = "freeze-and-bump", requiresProject = false, threadSafe = true,
		requiresDependencyResolution = ResolutionScope.RUNTIME)
public class FreezeAndBumpMojo extends AbstractScaffoldMojo {

	/**
	 * The project (when run inside one) — needed to chain {@code write-evolution} over its runtime classpath.
	 * {@code null} for a standalone {@code requiresProject=false} invocation, where the snapshot step is skipped.
	 */
	@Parameter(defaultValue = "${project}", readonly = true)
	private MavenProject project;

	/** Model name, e.g. {@code Widget}. Prompted if omitted. */
	@Parameter(property = "emf.modelName")
	private String modelName;

	/** The new version to bump the living model to, e.g. {@code 2.0.0}. Prompted if omitted. */
	@Parameter(property = "emf.newVersion")
	private String newVersion;

	/** Java base package shared by the living package and the frozen snapshots. Prompted if omitted. */
	@Parameter(property = "emf.basePackage")
	private String basePackage;

	/**
	 * Option B living/legacy/migration split: the Java base package the <b>migration code</b> (the scaffolded
	 * copier/migrator pair) is written under — distinct from {@code basePackage} (the generated model types the
	 * copiers cast to) when a native-PDE split gives the migration project its own package (= its
	 * Bundle-SymbolicName, e.g. {@code org.eclipse.emf.examples.library.migration}). Leave unset to share {@code
	 * basePackage} (single-project and Maven/Tycho splits).
	 */
	@Parameter(property = "emf.migrationBasePackage")
	private String migrationBasePackage;

	/**
	 * The living model's {@code .ecore} — snapshotted, then bumped in place. When omitted, the goal looks under
	 * {@code modelDirectory}: for {@code <base>.ecore} at its top, then for the newest
	 * {@code <host>/<Model>/<version>/<base>.ecore}, as a new project keeps it; prompted if neither is found.
	 */
	@Parameter(property = "emf.livingEcore")
	private File livingEcore;

	/**
	 * The model's namespace URI base (e.g. {@code http://www.acme.com}); with {@link #modelFileBaseName}, finds the
	 * living Ecore when {@code livingEcore} is not given. A new project's {@code pom.xml} sets it.
	 */
	@Parameter(property = "emf.nsUriBase")
	private String nsUriBase;

	/** The model's file base name (e.g. {@code widget}); defaults to the model name in lower case. */
	@Parameter(property = "emf.modelFileBaseName")
	private String modelFileBaseName;

	/** The living model's {@code .genmodel}; copied into the snapshot when present. */
	@Parameter(property = "emf.livingGenmodel")
	private File livingGenmodel;

	/**
	 * Dependent-package Ecores of a multi-package model (comma-separated paths, e.g. a
	 * {@code person.ecore} the primary references). Each is frozen at its own current
	 * version and not bumped; the shared genmodel's references to them are retargeted.
	 */
	@Parameter(property = "emf.additionalEcores")
	private String additionalEcores;

	/** Corpus model root the frozen snapshot is written under. */
	@Parameter(property = "emf.modelDirectory", defaultValue = "src/main/resources/model")
	private File modelDirectory;

	/** Java source root the copier/migrator pair is written under. */
	@Parameter(property = "emf.outputDirectory", defaultValue = "src/main/java")
	private File outputDirectory;

	/**
	 * Option B living/legacy/migration split: the Eclipse {@code modelDirectory} to stamp into the frozen
	 * genmodel (e.g. {@code /widget-legacy/src/main/java}), so codegen on it emits the version-stamped types
	 * into the <b>legacy</b> project. Combine with {@code -Demf.modelDirectory} pointing at the legacy
	 * project's corpus and {@code -Demf.outputDirectory} at the migration project's source root to route a
	 * bump across the split. Leave unset for a single-project model (the frozen types land beside the living).
	 */
	@Parameter(property = "emf.frozenGenmodelModelDirectory")
	private String frozenGenmodelModelDirectory;

	/**
	 * Option B: the EMF {@code complianceLevel} to stamp into the frozen genmodel (e.g. {@code 17.0}), so
	 * codegen on it emits a bundle whose {@code Bundle-RequiredExecutionEnvironment} matches (e.g. {@code
	 * JavaSE-17}) instead of inheriting the living genmodel's (an old EMF sample can be {@code 5.0} → {@code
	 * J2SE-1.5}). Paired with {@code -Demf.frozenGenmodelModelDirectory}, which also re-identifies the frozen
	 * genmodel's plug-in id as the legacy bundle. Leave unset to keep the copied genmodel's compliance.
	 */
	@Parameter(property = "emf.frozenGenmodelComplianceLevel")
	private String frozenGenmodelComplianceLevel;

	/** Migration scenario for the scaffolded copier (see {@code new-migrator}); default unspecified. */
	@Parameter(property = "emf.scenario")
	private String scenario;

	/**
	 * Copier style: {@code typesafe} (default — cast to the generated classes) or {@code reflective}
	 * (read/write via {@code ReflectiveEMFUtils}, no generated imports). Reflective copiers are never
	 * pinned to a package name, so they need no re-point on later bumps — choose them for steps you
	 * intend to hand-maintain across a long lineage.
	 */
	@Parameter(property = "emf.copierStyle", defaultValue = "typesafe")
	private String copierStyle;

	/** Overwrite an existing frozen snapshot / migrator instead of skipping. */
	@Parameter(property = "emf.overwrite", defaultValue = "false")
	private boolean overwrite;

	/**
	 * Re-point the previous terminal copier to the just-frozen snapshot as part of the bump
	 * (default {@code true}). A type-safe copier targets the version-free living package; this bump
	 * advances that package, so the previous step's copier — which still produces the outgoing
	 * version — would otherwise cast to the moved type. Set {@code false} to keep earlier steps
	 * reflective by hand.
	 */
	@Parameter(property = "emf.repointPrevious", defaultValue = "true")
	private boolean repointPrevious;

	/**
	 * The LIVING bundle's {@code plugin.xml} to wire — the migrator + terminal {@code emodel_evolution} uri for a
	 * single project, or (with {@link #migrationPluginXml}) just the terminal bump and the tip's advanced {@code
	 * dynamic_package} for a split. When omitted, the project's own is used: {@code src/main/resources/plugin.xml},
	 * else {@code plugin.xml} at its root. Set it to {@code none} to skip plugin.xml wiring.
	 */
	@Parameter(property = "emf.pluginXml")
	private File pluginXml;

	/**
	 * Optional (living/legacy/migration split): the MIGRATION bundle's {@code plugin.xml} the {@code
	 * <migrator>} is registered in (its class lives there). Leave unset for a single project.
	 */
	@Parameter(property = "emf.migrationPluginXml")
	private File migrationPluginXml;

	/**
	 * Optional (living/legacy/migration split): the LEGACY bundle's {@code plugin.xml} the frozen version's
	 * {@code dynamic_package} is declared in (its ecore ships there) — needed for the standalone classpath scan
	 * to discover the whole lineage from the built bundles. Leave unset for a single project.
	 */
	@Parameter(property = "emf.legacyPluginXml")
	private File legacyPluginXml;

	/**
	 * Optional: the bundle packaging ({@code PDE} | {@code MAVEN} | {@code TYCHO}), used to decide how a wired
	 * {@code plugin.xml} ships — native PDE lists it in {@code bin.includes}; Maven/Tycho ship it via the
	 * resources copy. When omitted the engine infers it from the layout (a {@code build.properties} beside the
	 * {@code plugin.xml} marks a native-PDE bundle).
	 */
	@Parameter(property = "emf.packaging")
	private String packaging;

	/**
	 * After freezing, re-emit the {@code <model>.evolution} snapshot the bumped terminal {@code uri} now points
	 * at (default {@code true}), so read-mode has a current lineage and the plugin.xml reference is not left
	 * dangling. Chained best-effort — like the Eclipse Freeze-and-Bump wizard: it runs {@code write-evolution}
	 * over the project's runtime classpath and, when that isn't ready (a standalone run, or the project not yet
	 * built / no generated facade), logs guidance and skips rather than failing the freeze. It reflects the
	 * <b>current build output</b>, so run a build between the freeze and relying on the snapshot.
	 */
	@Parameter(property = "emf.writeEvolution", defaultValue = "true")
	private boolean writeEvolution;

	/** The generated {@code <Model>Upgrade} facade FQN for the chained snapshot; derived from modelName+basePackage if omitted. */
	@Parameter(property = "emf.facade")
	private String facade;

	/**
	 * Where the chained snapshot is written. Defaults to {@code <model>.evolution} at the resource root (the
	 * parent of {@code modelDirectory}, e.g. {@code src/main/resources}) — the bundle-relative location the
	 * {@code emodel_evolution} extension points at.
	 */
	@Parameter(property = "emf.evolutionOutput")
	private File evolutionOutput;

	@Component
	private BuildContext buildContext;

	public void execute() throws MojoFailureException {
		modelName = require(modelName, "modelName", "Model name (e.g. Widget)");
		newVersion = require(newVersion, "newVersion", "New version to bump to (e.g. 2.0.0)");
		basePackage = require(basePackage, "basePackage", "Java base package (e.g. com.acme.model)");
		File base = project == null ? null : project.getBasedir();
		if (livingEcore == null) {
			livingEcore = ModelLocations.livingEcore(base, modelDirectory, modelName, nsUriBase, modelFileBaseName);
			if (livingEcore != null) {
				getLog().info("Living model: " + livingEcore);
			}
		}
		String livingEcorePath = require(livingEcore == null ? null : livingEcore.getPath(), "livingEcore",
				"Path to the living model's .ecore (e.g. src/main/resources/model/widget.ecore)");
		livingEcore = new File(livingEcorePath);
		if (pluginXml == null) {
			pluginXml = ModelLocations.pluginXml(base == null ? new File(".") : base);
			if (pluginXml != null) {
				getLog().info("Registering the new version in " + pluginXml);
			}
		} else if (ModelLocations.NO_PLUGIN_XML.equals(pluginXml.getName())) {
			pluginXml = null;
		}

		MigrationScenario migrationScenario;
		CopierStyle style;
		try {
			migrationScenario = MigrationScenario.parse(scenario);
			style = CopierStyle.parse(copierStyle, CopierStyle.TYPESAFE);
		} catch (ScaffoldException e) {
			throw new MojoFailureException(e.getMessage(), e);
		}

		EModelProjectSpec.PackagingStyle packagingStyle = null;
		if (packaging != null && !packaging.trim().isEmpty()) {
			try {
				packagingStyle = EModelProjectSpec.PackagingStyle.valueOf(
						packaging.trim().toUpperCase(java.util.Locale.ROOT));
			} catch (IllegalArgumentException e) {
				throw new MojoFailureException("Unknown -Demf.packaging '" + packaging + "'. Use PDE, MAVEN, or TYCHO.");
			}
		}

		FreezeAndBumpSpec spec = new FreezeAndBumpSpec()
				.setModelName(modelName)
				.setNewVersion(newVersion)
				.setBasePackage(basePackage)
				.setMigrationBasePackage(migrationBasePackage)
				.setLivingEcore(livingEcore.toPath())
				.setLivingGenmodel(livingGenmodel == null ? null : livingGenmodel.toPath())
				.setModelDirectory(modelDirectory.toPath())
				.setOutputDirectory(outputDirectory.toPath())
				.setScenario(migrationScenario)
				.setOverwrite(overwrite)
				.setRepointPrevious(repointPrevious)
				.setCopierStyle(style)
				.setFrozenGenmodelModelDirectory(frozenGenmodelModelDirectory)
				.setFrozenGenmodelComplianceLevel(frozenGenmodelComplianceLevel)
				.setPluginXml(pluginXml == null ? null : pluginXml.toPath())
				.setMigrationPluginXml(migrationPluginXml == null ? null : migrationPluginXml.toPath())
				.setLegacyPluginXml(legacyPluginXml == null ? null : legacyPluginXml.toPath())
				.setPackaging(packagingStyle);
		if (additionalEcores != null && !additionalEcores.trim().isEmpty()) {
			for (String path : additionalEcores.split(",")) {
				if (!path.trim().isEmpty()) {
					spec.addAdditionalEcore(new File(path.trim()).toPath());
				}
			}
		}

		try {
			FreezeAndBumpEngine.Result result = FreezeAndBumpEngine.run(spec);
			getLog().info("freeze-and-bump " + modelName + ": froze " + result.getOutgoingVersion()
					+ ", bumped living model to " + newVersion);
			report("froze schema " + result.getOutgoingVersion() + " into", result.getFrozenFiles());
			if (result.isBumpApplied()) {
				getLog().info("  bumped nsURI -> " + newVersion + " in " + result.getBumpedEcore());
			} else {
				getLog().info("  living model was already at " + newVersion + " (nsURI unchanged)");
			}
			report("scaffolded migrator", result.getMigratorFiles());
			if (result.getRepointedCopier() != null) {
				getLog().info("  re-pointed the previous terminal copier to the frozen "
						+ result.getOutgoingVersion() + " snapshot: " + result.getRepointedCopier());
				if (buildContext != null) {
					buildContext.refresh(result.getRepointedCopier().toFile());
				}
			}
			getLog().info("Next: (1) edit the living .ecore to the new " + newVersion + " schema and regenerate it; "
					+ "(2) run codegen on the frozen " + result.getOutgoingVersion() + " genmodel to produce the "
					+ "snapshot's Java; (3) implement the copier's migration hooks.");
		} catch (ScaffoldException e) {
			throw new MojoFailureException(e.getMessage(), e);
		} catch (IOException e) {
			throw new MojoFailureException("freeze-and-bump failed: " + e.getMessage(), e);
		}

		// Chain the evolution snapshot (best-effort): the freeze already succeeded, so a snapshot problem never
		// rolls it back. Mirrors the Eclipse wizard — it degrades gracefully when the runtime classpath / facade
		// isn't ready (standalone run, or project not built).
		if (writeEvolution) {
			chainWriteEvolution();
		}
	}

	/** Re-emit the {@code <model>.evolution} snapshot over the project's runtime classpath; never fails the freeze. */
	private void chainWriteEvolution() {
		String facadeFqn = (facade != null && !facade.isEmpty())
				? facade
				: WriteEvolutionRunner.deriveFacade(basePackage, modelName);
		File resourceRoot = modelDirectory.getParentFile();
		File out = evolutionOutput != null ? evolutionOutput
				: new File(resourceRoot != null ? resourceRoot : new File("."),
						modelName.toLowerCase() + ".evolution");
		try {
			int exitCode = WriteEvolutionRunner.run(project, facadeFqn, out);
			if (exitCode == 0) {
				getLog().info("  wrote the evolution snapshot: " + out);
				if (buildContext != null) {
					buildContext.refresh(out);
				}
			} else {
				getLog().warn("  write-evolution reported exit " + exitCode + "; the freeze is unaffected. "
						+ "See the log above, then re-run write-evolution.");
			}
		} catch (WriteEvolutionRunner.NotRunnableException e) {
			getLog().info("  skipped writing the evolution snapshot (" + e.getMessage() + "). Build the project, "
					+ "then run: mvn com.humanfactor.emf:emodel-maven-plugin:write-evolution -Demf.modelName="
					+ modelName + " -Demf.basePackage=" + basePackage + " -Demf.output=" + out);
		} catch (MojoExecutionException e) {
			getLog().warn("  writing the evolution snapshot failed (" + e.getMessage() + "); the freeze is "
					+ "unaffected. Re-run write-evolution once resolved.");
		}
	}

	private void report(String label, java.util.List<Path> files) {
		if (files.isEmpty()) {
			getLog().info("  " + label + ": nothing written (already exists — pass -Demf.overwrite=true to replace)");
			return;
		}
		for (Path p : files) {
			getLog().info("  " + label + ": " + p);
			if (buildContext != null) {
				buildContext.refresh(p.toFile());
			}
		}
	}
}
