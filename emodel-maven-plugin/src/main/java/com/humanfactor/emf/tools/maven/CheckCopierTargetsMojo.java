package com.humanfactor.emf.tools.maven;

import java.io.File;
import java.io.IOException;

import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;

import com.humanfactor.emf.tools.engine.CopierTargetGuardEngine;
import com.humanfactor.emf.tools.engine.CopierTargetGuardEngine.Result;
import com.humanfactor.emf.tools.engine.CopierTargetGuardEngine.Violation;
import com.humanfactor.emf.tools.ScaffoldException;

/**
 * Guards the live-model invariant that <b>only the terminal copier is type-safe against the
 * version-free living package</b>; every earlier copier must target its own frozen snapshot. A
 * non-terminal copier still pinned to the living package is a latent {@code ClassCastException} (the
 * living package has advanced past the version that step produces) — this fails the build instead.
 * It pairs with {@code freeze-and-bump}'s automatic re-point as the CI safety net for
 * hand-authored/edited copiers, or copiers left stale under {@code -Demf.repointPrevious=false}.
 *
 * <pre>{@code
 * mvn com.humanfactor.emf:emodel-maven-plugin:check-copier-targets \
 *     -Demf.basePackage=com.acme.model \
 *     -Demf.livingEcore=src/main/resources/model/widget.ecore
 * }</pre>
 */
@Mojo(name = "check-copier-targets", requiresProject = false, threadSafe = true)
public class CheckCopierTargetsMojo extends AbstractScaffoldMojo {

	/** The version-free living model's {@code .ecore} (its nsURI is the terminal version). Prompted if omitted. */
	@Parameter(property = "emf.livingEcore")
	private File livingEcore;

	/** Corpus model root, searched for the living Ecore when {@code livingEcore} is not given. */
	@Parameter(property = "emf.modelDirectory", defaultValue = "src/main/resources/model")
	private File modelDirectory;

	/** The project, whose directory the model is found in. */
	@Parameter(defaultValue = "${project}", readonly = true)
	private org.apache.maven.project.MavenProject project;

	/**
	 * The model's namespace URI base (e.g. {@code http://www.acme.com}); with {@link #modelFileBaseName}, finds the
	 * living Ecore when {@code livingEcore} is not given. A new project's {@code pom.xml} sets it.
	 */
	@Parameter(property = "emf.nsUriBase")
	private String nsUriBase;

	/** The model's file base name (e.g. {@code widget}); defaults to the model name in lower case. */
	@Parameter(property = "emf.modelFileBaseName")
	private String modelFileBaseName;

	/** Model name (e.g. {@code Widget}); used to find the living Ecore when {@code livingEcore} is not given. */
	@Parameter(property = "emf.modelName")
	private String modelName;

	/** Java base package shared by the living package and the frozen snapshots. Prompted if omitted. */
	@Parameter(property = "emf.basePackage")
	private String basePackage;

	/** Java source root the copier/migrator pairs live under. */
	@Parameter(property = "emf.outputDirectory", defaultValue = "src/main/java")
	private File outputDirectory;

	/** Fail the build when a non-terminal copier is still type-safe against the living package. */
	@Parameter(property = "emf.failOnStale", defaultValue = "true")
	private boolean failOnStale;

	public void execute() throws MojoFailureException {
		if (livingEcore == null) {
			livingEcore = ModelLocations.livingEcore(project == null ? null : project.getBasedir(), modelDirectory,
					modelName, nsUriBase, modelFileBaseName);
			if (livingEcore != null) {
				getLog().info("Living model: " + livingEcore);
			}
		}
		String livingEcorePath = require(livingEcore == null ? null : livingEcore.getPath(), "livingEcore",
				"Path to the living model's .ecore (e.g. src/main/resources/model/widget.ecore)");
		livingEcore = new File(livingEcorePath);
		basePackage = require(basePackage, "basePackage", "Java base package (e.g. com.acme.model)");

		try {
			Result result = CopierTargetGuardEngine.audit(livingEcore.toPath(), basePackage,
					outputDirectory.toPath());
			getLog().info("check-copier-targets: terminal " + result.getTerminalNsUri()
					+ " (living package " + result.getLivingPackage() + ")");
			if (result.isClean()) {
				getLog().info("  OK - only the terminal copier targets the living package.");
				return;
			}
			for (Violation v : result.getViolations()) {
				getLog().warn("  stale: " + v.getCopier() + " produces " + v.getStepTargetNsUri()
						+ " but is type-safe against the living package (should target its frozen snapshot).");
			}
			if (failOnStale) {
				throw new MojoFailureException(result.getViolations().size()
						+ " non-terminal copier(s) still target the living package. Re-point them to their frozen"
						+ " snapshot (freeze-and-bump does this automatically) or make them reflective.");
			}
		} catch (ScaffoldException e) {
			throw new MojoFailureException(e.getMessage(), e);
		} catch (IOException e) {
			throw new MojoFailureException("check-copier-targets failed: " + e.getMessage(), e);
		}
	}
}
