package com.humanfactor.emf.tools.maven;

import java.io.File;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.MavenProject;

/**
 * Writes the model evolution's manifest for Sapwood, from which Sapwood's TypeScript code generator
 * builds one npm package. Bound to {@code process-classes}, it runs on every build, so the manifest
 * is never older than the lineage it is derived from, and it lands in the build output, so it is
 * packaged into the project's jar. Package files Cambium reads from other jars or bundles are
 * copied beside it, keeping their {@code model/<host>/<Model>/<version>/} paths, so the manifest's
 * folder holds every file it names.
 *
 * <p>The evolution comes from the model's {@code <Model>Upgrade} facade; Sapwood for Java writes
 * the manifest, so the project depends on {@code com.humanfactor.sapwood:sapwood-java}. The goal forks a JVM
 * over the project's runtime and compile classpaths, so {@code provided} dependencies such as the
 * Eclipse runtime, which reading a {@code .genmodel} needs, are on it too. See
 * {@link WriteManifestRunner} and {@link WriteManifestMain}.
 *
 * <pre>{@code
 * <plugin>
 *   <groupId>com.humanfactor.emf</groupId>
 *   <artifactId>emodel-maven-plugin</artifactId>
 *   <executions>
 *     <execution>
 *       <goals><goal>write-manifest</goal></goals>
 *       <configuration>
 *         <modelName>Library</modelName>
 *         <basePackage>com.acme.model</basePackage>
 *       </configuration>
 *     </execution>
 *   </executions>
 * </plugin>
 * }</pre>
 */
@Mojo(name = "write-manifest", requiresProject = true, threadSafe = true,
		requiresDependencyResolution = ResolutionScope.COMPILE_PLUS_RUNTIME, defaultPhase = LifecyclePhase.PROCESS_CLASSES)
public class WriteManifestMojo extends AbstractMojo {

	@Parameter(defaultValue = "${project}", readonly = true, required = true)
	private MavenProject project;

	/** The {@code <Model>Upgrade} facade FQN; derived from modelName and basePackage if omitted. */
	@Parameter(property = "emf.facade")
	private String facade;

	@Parameter(property = "emf.modelName")
	private String modelName;

	@Parameter(property = "emf.basePackage")
	private String basePackage;

	/** Where to write the manifest; by default {@code <modelName, lower case>.evolution.json} in the build output. */
	@Parameter(property = "emf.manifest")
	private File output;

	/** Skips the goal. */
	@Parameter(property = "emf.manifest.skip", defaultValue = "false")
	private boolean skip;

	public void execute() throws MojoExecutionException, MojoFailureException {
		if (skip) {
			getLog().info("write-manifest skipped");
			return;
		}
		String facadeFqn = facade;
		if (facadeFqn == null || facadeFqn.isEmpty()) {
			if (modelName == null || modelName.isEmpty() || basePackage == null || basePackage.isEmpty()) {
				throw new MojoFailureException("Provide -Demf.facade=<Model>Upgrade-FQN, or both "
						+ "-Demf.modelName and -Demf.basePackage to derive it.");
			}
			facadeFqn = WriteEvolutionRunner.deriveFacade(basePackage, modelName);
		}
		File target = output();
		java.util.List<String> classpath;
		try {
			classpath = WriteEvolutionRunner.projectClasspath(project, true);
		} catch (WriteEvolutionRunner.NotRunnableException e) {
			throw new MojoExecutionException("write-manifest could not run: " + e.getMessage(), e);
		}
		WriteManifestRunner.run(classpath, facadeFqn, target);
		getLog().info("Wrote the evolution manifest: " + target);
	}

	/** The manifest's file: the one configured, or one named after the model in the build output. */
	File output() throws MojoFailureException {
		if (output != null) {
			return output;
		}
		String name = modelName;
		if (name == null || name.isEmpty()) {
			String fqn = facade == null ? "" : facade;
			String simple = fqn.substring(fqn.lastIndexOf('.') + 1);
			name = simple.endsWith("Upgrade") ? simple.substring(0, simple.length() - "Upgrade".length()) : simple;
		}
		if (name.isEmpty()) {
			throw new MojoFailureException("Provide -Demf.manifest, or -Demf.modelName to name the manifest.");
		}
		return new File(project.getBuild().getOutputDirectory(), name.toLowerCase(java.util.Locale.ROOT) + ".evolution.json");
	}
}
