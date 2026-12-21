package com.humanfactor.emf.tools.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The goals find a project's living Ecore and plugin.xml when they are not told. */
class ModelLocationsTest {

	private static final File MODELS = new File("src/main/resources/model");

	@TempDir
	Path project;

	@Test
	void findsTheNewestVersionInANewProjectsLayout() throws IOException {
		Path lineage = project.resolve("src/main/resources/model/www.acme.com/Widget");
		for (String version : new String[] { "1.0.0", "1.10.0", "1.9.0" }) {
			touch(lineage.resolve(version).resolve("widget.ecore"));
		}
		Files.createDirectories(lineage.resolve("notes"));
		touch(lineage.resolve("2.0.0").resolve("other.ecore"));

		File living = ModelLocations.livingEcore(project.toFile(), MODELS, "Widget", "http://www.acme.com", null);

		assertEquals(lineage.resolve("1.10.0").resolve("widget.ecore").toFile(), living,
				"the newest version that holds the model's file, compared as versions, not as text");
	}

	@Test
	void prefersALivingEcoreAtTheTopOfTheModelDirectory() throws IOException {
		Path models = project.resolve("src/main/resources/model");
		touch(models.resolve("widget.ecore"));
		touch(models.resolve("www.acme.com/Widget/1.0.0/widget.ecore"));

		assertEquals(models.resolve("widget.ecore").toFile(),
				ModelLocations.livingEcore(project.toFile(), MODELS, "Widget", "http://www.acme.com", "widget"));
	}

	@Test
	void findsNothingWithoutAModelNameOrAModel() {
		assertNull(ModelLocations.livingEcore(project.toFile(), MODELS, null, "http://www.acme.com", null));
		assertNull(ModelLocations.livingEcore(project.toFile(), MODELS, "Widget", "http://www.acme.com", null));
	}

	@Test
	void findsTheProjectsPluginXml() throws IOException {
		assertNull(ModelLocations.pluginXml(project.toFile()));
		touch(project.resolve("plugin.xml"));
		assertEquals(project.resolve("plugin.xml").toFile(), ModelLocations.pluginXml(project.toFile()));
		touch(project.resolve("src/main/resources/plugin.xml"));
		assertEquals(project.resolve("src/main/resources/plugin.xml").toFile(),
				ModelLocations.pluginXml(project.toFile()), "a Maven-built bundle's plugin.xml comes first");
	}

	private static void touch(Path file) throws IOException {
		Files.createDirectories(file.getParent());
		Files.write(file, new byte[0]);
	}
}
