package com.humanfactor.emf.tools.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.apache.maven.plugin.MojoExecutionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The {@code write-manifest} goal finds the facade and Sapwood's writer on the project's classpath
 * (here the test classes, with a stand-in writer, so Cambium's build needs no Sapwood) and hands
 * the writer the facade's evolution, in a forked JVM.
 */
class WriteManifestTest {

	private static final String GENERATED = "com.humanfactor.emf.tools.maven.manifest.GeneratedUpgrade";
	private static final String HAND_WRITTEN = "com.humanfactor.emf.tools.maven.manifest.HandWrittenUpgrade";

	private final ByteArrayOutputStream errors = new ByteArrayOutputStream();

	private int execute(ClassLoader loader, String... args) {
		return WriteManifestMain.execute(args, loader, new PrintStream(errors, true, StandardCharsets.UTF_8));
	}

	private String errors() {
		return errors.toString(StandardCharsets.UTF_8);
	}

	private static ClassLoader testLoader() {
		return WriteManifestTest.class.getClassLoader();
	}

	@Test
	void writesTheEvolutionAGeneratedFacadeGives(@TempDir Path dir) throws Exception {
		Path out = dir.resolve("nested/library.evolution.json");
		assertEquals(WriteManifestMain.EXIT_OK, execute(testLoader(), GENERATED, out.toString()), errors());
		assertEquals("{\"name\":\"Generated\"}", Files.readString(out));
	}

	@Test
	void writesTheEvolutionAHandWrittenFacadeGives(@TempDir Path dir) throws Exception {
		Path out = dir.resolve("library.evolution.json");
		assertEquals(WriteManifestMain.EXIT_OK, execute(testLoader(), HAND_WRITTEN, out.toString()), errors());
		assertEquals("{\"name\":\"HandWritten\"}", Files.readString(out));
	}

	@Test
	void saysSoWhenTheFacadeIsMissing(@TempDir Path dir) {
		assertEquals(WriteManifestMain.EXIT_ERROR, execute(testLoader(), "com.acme.NoSuchUpgrade", dir.resolve("m.json").toString()));
		assertTrue(errors().contains("com.acme.NoSuchUpgrade"), errors());
	}

	@Test
	void asksForSapwoodWhenItsWriterIsMissing(@TempDir Path dir) throws Exception {
		// The facade's classes without the stand-in writer: a project without sapwood-java.
		URL classes = WriteManifestTest.class.getProtectionDomain().getCodeSource().getLocation();
		try (URLClassLoader withoutWriter = new URLClassLoader(new URL[] { classes }, null) {
			@Override
			protected Class<?> findClass(String name) throws ClassNotFoundException {
				if (name.equals(WriteManifestMain.WRITER_CLASS)) {
					throw new ClassNotFoundException(name);
				}
				return super.findClass(name);
			}
		}) {
			assertEquals(WriteManifestMain.EXIT_ERROR, execute(withoutWriter, GENERATED, dir.resolve("m.json").toString()));
			assertTrue(errors().contains("com.humanfactor.sapwood:sapwood-java"), errors());
		}
	}

	@Test
	void rejectsAWrongNumberOfArguments() {
		assertEquals(WriteManifestMain.EXIT_USAGE, execute(testLoader(), GENERATED));
	}

	@Test
	void forksAJvmOverTheProjectsClasspath(@TempDir Path dir) throws Exception {
		String testClasses = new File(WriteManifestTest.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getPath();
		File out = dir.resolve("library.evolution.json").toFile();
		WriteManifestRunner.run(List.of(testClasses), HAND_WRITTEN, out);
		assertEquals("{\"name\":\"HandWritten\"}", Files.readString(out.toPath()));
		MojoExecutionException e = assertThrows(MojoExecutionException.class,
				() -> WriteManifestRunner.run(List.of(testClasses), "com.acme.NoSuchUpgrade", dir.resolve("m.json").toFile()));
		assertTrue(e.getMessage().contains("exit 1"), e.getMessage());
	}
}
