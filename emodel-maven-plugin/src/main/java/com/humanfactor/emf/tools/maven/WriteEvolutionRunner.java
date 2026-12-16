package com.humanfactor.emf.tools.maven;

import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.List;

import org.apache.maven.artifact.DependencyResolutionRequiredException;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.project.MavenProject;

/**
 * Drives the framework's {@code WriteEvolutionCli} — which invokes the app's generated {@code <Model>Upgrade}
 * facade's {@code writeEvolutionResource(...)} — to re-emit a portable {@code <model>.evolution} snapshot from
 * the build. The facade and the app's model classes live on the <b>project's runtime classpath</b>, so the CLI
 * is loaded from a child classloader over {@link MavenProject#getRuntimeClasspathElements()} and invoked
 * reflectively (no compile-time dependency on the runtime). Shared by {@code write-evolution} (which surfaces a
 * non-zero result as a build failure) and {@code freeze-and-bump} (which chains it best-effort).
 */
final class WriteEvolutionRunner {

	private static final String CLI_CLASS = "com.humanfactor.emf.upgrade.WriteEvolutionCli";

	private WriteEvolutionRunner() {
	}

	/** Thrown when the CLI cannot even be started (classpath unresolved / CLI or facade absent) — vs. a run that ran and failed. */
	static final class NotRunnableException extends Exception {
		private static final long serialVersionUID = 1L;

		NotRunnableException(String message, Throwable cause) {
			super(message, cause);
		}
	}

	/**
	 * Derives the generated facade FQN {@code <basePackage>.runtime.<Model>Upgrade}. Callers pass an explicit
	 * facade when a split places it elsewhere (e.g. a native-PDE runtime bundle under its own package).
	 */
	static String deriveFacade(String basePackage, String modelName) {
		return basePackage + ".runtime." + modelName + "Upgrade";
	}

	/**
	 * Runs the CLI over {@code project}'s runtime classpath, returning its exit code (0 = wrote the snapshot).
	 * Throws {@link NotRunnableException} when the environment isn't ready — the runtime classpath is unresolved
	 * (the project wasn't built) or the CLI / facade isn't on it — so a caller can degrade gracefully instead of
	 * failing. Throws {@link MojoExecutionException} for a genuine run error.
	 */
	static int run(MavenProject project, String facadeFqn, File output)
			throws MojoExecutionException, NotRunnableException {
		if (project == null) {
			throw new NotRunnableException("no Maven project (run inside the project, not standalone)", null);
		}
		ClassLoader child = buildProjectClassLoader(project);
		Thread current = Thread.currentThread();
		ClassLoader saved = current.getContextClassLoader();
		current.setContextClassLoader(child);
		try {
			Class<?> cli = child.loadClass(CLI_CLASS);
			Method execute = cli.getMethod("execute", String[].class, java.io.PrintStream.class);
			String[] argv = { "--facade", facadeFqn, "--output", output.getAbsolutePath() };
			Object result = execute.invoke(null, argv, System.out);
			return ((Integer) result).intValue();
		} catch (ClassNotFoundException e) {
			throw new NotRunnableException("could not find " + CLI_CLASS + " (or the facade " + facadeFqn
					+ ") on the project's runtime classpath; build the project first", e);
		} catch (NoSuchMethodException e) {
			throw new MojoExecutionException("Incompatible " + CLI_CLASS + " (no execute(String[],PrintStream)); "
					+ "the project's emodel version is older than this plugin expects.", e);
		} catch (InvocationTargetException e) {
			Throwable cause = (e.getCause() != null) ? e.getCause() : e;
			throw new MojoExecutionException("write-evolution failed: " + cause, cause);
		} catch (IllegalAccessException e) {
			throw new MojoExecutionException("Could not invoke " + CLI_CLASS + ".execute", e);
		} finally {
			current.setContextClassLoader(saved);
		}
	}

	static ClassLoader buildProjectClassLoader(MavenProject project) throws NotRunnableException {
		List<String> elements = projectClasspath(project, false);
		List<URL> urls = new ArrayList<URL>();
		for (String element : elements) {
			try {
				urls.add(new File(element).toURI().toURL());
			} catch (MalformedURLException e) {
				throw new NotRunnableException("bad classpath element: " + element, e);
			}
		}
		return new URLClassLoader(urls.toArray(new URL[0]), ClassLoader.getSystemClassLoader().getParent());
	}

	/**
	 * The project's runtime classpath and, with {@code withProvided}, its compile classpath too, so
	 * {@code provided} dependencies (such as the Eclipse runtime a model project expects its IDE to
	 * supply) are on it for a goal that runs at build time.
	 */
	static List<String> projectClasspath(MavenProject project, boolean withProvided) throws NotRunnableException {
		List<String> elements = new ArrayList<String>();
		try {
			elements.addAll(project.getRuntimeClasspathElements());
			if (withProvided) {
				for (String element : project.getCompileClasspathElements()) {
					if (!elements.contains(element)) {
						elements.add(element);
					}
				}
			}
		} catch (DependencyResolutionRequiredException e) {
			throw new NotRunnableException("the project's classpath is not resolved", e);
		}
		return elements;
	}
}
