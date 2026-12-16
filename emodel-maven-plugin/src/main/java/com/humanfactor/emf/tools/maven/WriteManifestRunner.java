package com.humanfactor.emf.tools.maven;

import java.io.File;
import java.io.IOException;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import org.apache.maven.plugin.MojoExecutionException;

/**
 * Runs {@link WriteManifestMain} in a forked JVM whose classpath is the model project's (runtime
 * plus compile, so {@code provided} jars are on it) followed by this plugin's own classes. Forking
 * gives Cambium's standalone project map, which reads {@code java.class.path}, the project's model
 * bundles, and keeps the run's classes and global EMF registries out of Maven's JVM.
 */
final class WriteManifestRunner {

	private WriteManifestRunner() {
	}

	/** Writes the manifest of {@code facadeFqn}'s evolution to {@code output}, over {@code classpath}. */
	static void run(List<String> classpath, String facadeFqn, File output) throws MojoExecutionException {
		List<String> entries = new ArrayList<String>(classpath);
		entries.add(ownLocation());
		List<String> command = new ArrayList<String>();
		command.add(new File(System.getProperty("java.home"), "bin/java").getPath());
		command.add("-cp");
		command.add(String.join(File.pathSeparator, entries));
		command.add(WriteManifestMain.class.getName());
		command.add(facadeFqn);
		command.add(output.getAbsolutePath());
		int exit;
		try {
			Process process = new ProcessBuilder(command).inheritIO().start();
			exit = process.waitFor();
		} catch (IOException e) {
			throw new MojoExecutionException("could not start a JVM for write-manifest", e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new MojoExecutionException("write-manifest was interrupted", e);
		}
		if (exit != WriteManifestMain.EXIT_OK) {
			throw new MojoExecutionException("write-manifest failed (exit " + exit + "); see the log above");
		}
	}

	/** This plugin's jar, or its classes folder in a build. */
	private static String ownLocation() throws MojoExecutionException {
		try {
			return new File(WriteManifestMain.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getPath();
		} catch (URISyntaxException | SecurityException | NullPointerException e) {
			throw new MojoExecutionException("could not locate the emodel-maven-plugin's classes", e);
		}
	}
}
