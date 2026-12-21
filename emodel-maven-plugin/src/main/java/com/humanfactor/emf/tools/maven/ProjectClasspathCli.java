package com.humanfactor.emf.tools.maven;

import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.List;

import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.project.MavenProject;

/**
 * Runs a framework command-line class from the <b>project's</b> runtime classpath, for the goals that drive the
 * application's own model (batch-upgrade, partitioned-upgrade). The class, the application's configurer and model,
 * and the {@code emodel} runtime all live there, not on the plugin's classpath, so the class is loaded from an
 * isolated child classloader built over {@link MavenProject#getRuntimeClasspathElements()} and its
 * {@code execute(String[], PrintStream)} invoked reflectively. The plugin thus needs no compile-time dependency on
 * the runtime and cannot clash with the project's EMF version.
 */
final class ProjectClasspathCli {

	private ProjectClasspathCli() {
	}

	/**
	 * Invokes {@code cliClass.execute(argv, System.out)}, which must never call {@link System#exit}, with the thread
	 * context classloader switched to the project's and, while it runs, {@code java.class.path} set to the
	 * project's runtime classpath: the standalone project map finds a model's {@code plugin.xml} contributions by
	 * scanning {@code java.class.path}, which inside Maven otherwise lists only Maven's own launcher. Both are
	 * restored afterwards. Since {@code java.class.path} is global, runs are serialized, so parallel module builds
	 * cannot see each other's classpath. Returns the exit code.
	 *
	 * @param missingHint what to tell the user when the class is not on the project's classpath
	 */
	static synchronized int run(MavenProject project, String cliClass, String[] argv, String missingHint)
			throws MojoExecutionException {
		List<String> elements = runtimeClasspath(project);
		ClassLoader child = buildProjectClassLoader(elements);
		Thread current = Thread.currentThread();
		ClassLoader saved = current.getContextClassLoader();
		String savedClassPath = System.getProperty("java.class.path");
		current.setContextClassLoader(child);
		System.setProperty("java.class.path", String.join(File.pathSeparator, elements));
		try {
			Class<?> cli = child.loadClass(cliClass);
			Method execute = cli.getMethod("execute", String[].class, java.io.PrintStream.class);
			Object result = execute.invoke(null, argv, System.out);
			return ((Integer) result).intValue();
		} catch (ClassNotFoundException e) {
			throw new MojoExecutionException("Could not find " + cliClass + " on the project's runtime classpath. "
					+ missingHint, e);
		} catch (NoSuchMethodException e) {
			throw new MojoExecutionException("Incompatible " + cliClass + " (no execute(String[],PrintStream)); "
					+ "the project's emodel version is older than this plugin expects.", e);
		} catch (InvocationTargetException e) {
			Throwable cause = (e.getCause() != null) ? e.getCause() : e;
			throw new MojoExecutionException(cliClass + " failed: " + cause, cause);
		} catch (IllegalAccessException e) {
			throw new MojoExecutionException("Could not invoke " + cliClass + ".execute", e);
		} finally {
			current.setContextClassLoader(saved);
			if (savedClassPath == null) {
				System.clearProperty("java.class.path");
			} else {
				System.setProperty("java.class.path", savedClassPath);
			}
		}
	}

	private static List<String> runtimeClasspath(MavenProject project) throws MojoExecutionException {
		try {
			return project.getRuntimeClasspathElements();
		} catch (org.apache.maven.artifact.DependencyResolutionRequiredException e) {
			throw new MojoExecutionException("Could not resolve the project's runtime classpath", e);
		}
	}

	private static ClassLoader buildProjectClassLoader(List<String> elements) throws MojoExecutionException {
		List<URL> urls = new ArrayList<URL>();
		for (String element : elements) {
			try {
				urls.add(new File(element).toURI().toURL());
			} catch (MalformedURLException e) {
				throw new MojoExecutionException("Bad classpath element: " + element, e);
			}
		}
		// Isolate from the plugin realm (parent = platform classloader) so the project's emodel/EMF and SLF4J are
		// the ones used, not any the plugin happens to carry.
		return new URLClassLoader(urls.toArray(new URL[0]), ClassLoader.getSystemClassLoader().getParent());
	}
}
