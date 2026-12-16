package dev.sapwood.protocol;

import java.nio.file.Files;
import java.nio.file.Path;
import com.humanfactor.emf.tools.maven.manifest.FakeEvolution;

/**
 * Stands in for Sapwood for Java's manifest writer in {@code WriteManifestTest}: Cambium's
 * build does not depend on Sapwood, so the test checks that the goal finds the writer on the
 * project's classpath and hands it the facade's evolution.
 */
public final class EvolutionManifest {
	private EvolutionManifest() {
	}

	public static void write(FakeEvolution evolution, Path out) throws java.io.IOException {
		Files.writeString(out, "{\"name\":\"" + evolution.name + "\"}");
	}
}
