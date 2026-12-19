package com.humanfactor.emf.tools.maven;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.MavenProject;

/**
 * Takes a directory of models back to an older version, from the build: exporting copies ({@code emf.output} set)
 * or rolling the files back in place (no {@code emf.output}; {@code emf.backup} required). It runs the framework's
 * {@code DowngradeCli} over the project's runtime classpath, as {@code batch-upgrade} runs {@code BatchUpgradeCli},
 * with the application's {@code DowngradeConfigurer}, which gives the inverse steps.
 *
 * <pre>{@code
 * mvn com.humanfactor.emf:emodel-maven-plugin:downgrade \
 *     -Demf.configurer=com.acme.AcmeDowngradeConfigurer \
 *     -Demf.input=./models -Demf.to=2.1.0 \
 *     (-Demf.output=./models-2.1.0 | -Demf.backup=./backup) \
 *     [-Demf.acceptLoss=true] [-Demf.dryRun=true] [-Demf.ext=library]
 * }</pre>
 *
 * @since 2.3.0
 */
@Mojo(name = "downgrade", requiresProject = true, threadSafe = true,
		requiresDependencyResolution = ResolutionScope.RUNTIME, defaultPhase = LifecyclePhase.NONE)
public class DowngradeMojo extends AbstractMojo {

	/** The framework CLI class, loaded from the project's runtime classpath (it lives in emodel). */
	private static final String CLI_CLASS = "com.humanfactor.emf.emodel.downgrade.DowngradeCli";

	@Parameter(defaultValue = "${project}", readonly = true, required = true)
	private MavenProject project;

	/** Fully-qualified name of the application's {@code DowngradeConfigurer}. */
	@Parameter(property = "emf.configurer", required = true)
	private String configurer;

	/** Directory of models to take back. */
	@Parameter(property = "emf.input", required = true)
	private File input;

	/** The version to take them back to. */
	@Parameter(property = "emf.to", required = true)
	private String to;

	/** Export: write copies here. Leave unset to roll back in place. */
	@Parameter(property = "emf.output")
	private File output;

	/** Rollback: back each original up here, checked, before it is overwritten. */
	@Parameter(property = "emf.backup")
	private File backup;

	/** Let a rollback go ahead when it loses values. */
	@Parameter(property = "emf.acceptLoss", defaultValue = "false")
	private boolean acceptLoss;

	/** Downgrade every file in memory and report, writing nothing. */
	@Parameter(property = "emf.dryRun", defaultValue = "false")
	private boolean dryRun;

	/** File extension to match; defaults to the configurer's. */
	@Parameter(property = "emf.ext")
	private String ext;

	/** Fail a file whose downgraded model does not validate. */
	@Parameter(property = "emf.strict", defaultValue = "false")
	private boolean strict;

	/** Fail the build when the downgrade reports failures or refuses (otherwise they are only reported). */
	@Parameter(property = "emf.failOnError", defaultValue = "true")
	private boolean failOnError;

	public void execute() throws MojoExecutionException, MojoFailureException {
		List<String> argv = new ArrayList<String>();
		argv.add("--configurer");
		argv.add(configurer);
		argv.add("--input");
		argv.add(input.getAbsolutePath());
		argv.add("--to");
		argv.add(to);
		if (output != null) {
			argv.add("--output");
			argv.add(output.getAbsolutePath());
		}
		if (backup != null) {
			argv.add("--backup");
			argv.add(backup.getAbsolutePath());
		}
		if (acceptLoss) {
			argv.add("--accept-loss");
		}
		if (dryRun) {
			argv.add("--dry-run");
		}
		if (ext != null && !ext.isEmpty()) {
			argv.add("--ext");
			argv.add(ext);
		}
		if (strict) {
			argv.add("--strict");
		}
		int exitCode = ProjectClasspathCli.run(project, CLI_CLASS, argv.toArray(new String[0]),
				"Add a dependency on the emodel runtime (2.3.0 or later) to the project running this goal.");
		if (exitCode != 0 && failOnError) {
			throw new MojoFailureException("downgrade reported failures or refused (exit " + exitCode
					+ "); see the log above. Set -Demf.failOnError=false to report without failing the build.");
		}
	}
}
