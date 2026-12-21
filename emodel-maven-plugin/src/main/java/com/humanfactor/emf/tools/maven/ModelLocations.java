package com.humanfactor.emf.tools.maven;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import com.humanfactor.emf.tools.ScaffoldException;
import com.humanfactor.emf.tools.identity.Version;
import com.humanfactor.emf.tools.spec.VersionSpec;

/**
 * Where a model project keeps its model, for the goals that would otherwise have to be told: the Ecore that is
 * edited, and the {@code plugin.xml} that registers the model's versions. Each is found only when it is not given.
 */
final class ModelLocations {

	/** The value of {@code -Demf.pluginXml} that turns off updating a {@code plugin.xml}. */
	static final String NO_PLUGIN_XML = "none";

	private ModelLocations() {
	}

	/**
	 * The model's living Ecore under {@code modelDirectory}: {@code <base>.ecore} at its top, the layout an adopted
	 * or hand-made project uses; otherwise, in a project that keeps every version at
	 * {@code <host>/<Model>/<version>/<base>.ecore}, as a new project does, the newest version's. Null if neither
	 * exists, or the model name is not known.
	 */
	static File livingEcore(File projectBase, File modelDirectory, String modelName, String nsUriBase,
			String modelFileBaseName) {
		if (modelName == null || modelName.trim().isEmpty()) {
			return null;
		}
		VersionSpec conventions = new VersionSpec().setModelName(modelName).setNsUriBase(nsUriBase)
				.setModelFileBaseName(modelFileBaseName);
		String fileName = conventions.getModelFileBaseName() + ".ecore";
		Path models = resolve(projectBase, modelDirectory).toPath();
		Path living = models.resolve(fileName);
		if (Files.isRegularFile(living)) {
			return living.toFile();
		}
		String host = conventions.getHost();
		if (host == null) {
			return null;
		}
		Path lineage = models.resolve(host).resolve(modelName);
		if (!Files.isDirectory(lineage)) {
			return null;
		}
		Version newest = null;
		try (Stream<Path> entries = Files.list(lineage)) {
			for (Path entry : (Iterable<Path>) entries::iterator) {
				if (!Files.isRegularFile(entry.resolve(fileName))) {
					continue;
				}
				try {
					Version version = Version.parse(entry.getFileName().toString());
					if (newest == null || version.compareTo(newest) > 0) {
						newest = version;
					}
				} catch (ScaffoldException notAVersion) {
					// a directory that is not a version
				}
			}
		} catch (IOException e) {
			return null;
		}
		return newest == null ? null : lineage.resolve(newest.toString()).resolve(fileName).toFile();
	}

	/**
	 * The project's {@code plugin.xml}: {@code src/main/resources/plugin.xml}, where a Maven-built bundle keeps it,
	 * or else one at the project's root, a PDE project's. Null if there is neither.
	 */
	static File pluginXml(File projectBase) {
		File resources = new File(projectBase, "src/main/resources/plugin.xml");
		if (resources.isFile()) {
			return resources;
		}
		File root = new File(projectBase, "plugin.xml");
		return root.isFile() ? root : null;
	}

	private static File resolve(File projectBase, File file) {
		return file.isAbsolute() || projectBase == null ? file : new File(projectBase, file.getPath());
	}
}
