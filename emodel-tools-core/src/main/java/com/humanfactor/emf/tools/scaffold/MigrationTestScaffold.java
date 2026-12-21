package com.humanfactor.emf.tools.scaffold;
import com.humanfactor.emf.tools.detect.SchemaDelta;
import com.humanfactor.emf.tools.identity.Version;

/**
 * Renders JUnit tests for a migration, driven through the generated {@code <Model>Upgrade} facade and
 * paired with fixtures from {@link SampleInstanceEngine}. Three archetypes:
 * <ul>
 * <li>{@link #render render} — the original red stub (fixture + guided TODOs + {@code fail()}), kept
 * for the "complete-the-stub" flow;</li>
 * <li>{@link #renderFunctional renderFunctional} — a <b>functional</b> test that asserts the
 * migration's structural invariants (validates, no dangling refs) and lists a <b>delta-derived</b>
 * per-change checklist to strengthen;</li>
 * <li>{@link #renderPerformance renderPerformance} / {@link #renderMemory renderMemory} — a
 * <b>performance</b> profile (cost vs model size) and a <b>memory</b>/leak profile
 * ({@code ResourceSetLeakWatch} + {@code HeapUsage}), over sized fixtures.</li>
 * </ul>
 */
public final class MigrationTestScaffold {

	private MigrationTestScaffold() {
	}

	/**
	 * @param modelName            the model (for class/method names).
	 * @param sourceVersion        the step's source version.
	 * @param targetVersion        the step's target version.
	 * @param testPackage          the Java package the test class lives in.
	 * @param fixtureResourcePath  the classpath resource path of the sample source instance.
	 * @return the test class source.
	 */
	public static String render(String modelName, Version sourceVersion, Version targetVersion, String testPackage,
			String fixtureResourcePath) {
		String srcSuffix = sourceVersion.classSuffix();
		String tgtSuffix = targetVersion.classSuffix();
		String className = modelName + "Migration" + srcSuffix + "To" + tgtSuffix + "Test";

		StringBuilder sb = new StringBuilder();
		sb.append("package ").append(testPackage).append(";\n\n");
		sb.append("import org.junit.jupiter.api.Test;\n");
		sb.append("import static org.junit.jupiter.api.Assertions.fail;\n\n");
		sb.append("/**\n");
		sb.append(" * Round-trip test for the ").append(modelName).append(" v").append(sourceVersion)
				.append(" -> v").append(targetVersion).append(" migration.\n");
		sb.append(" *\n");
		sb.append(" * <p>It loads the sample v").append(sourceVersion)
				.append(" instance fixture, upgrades it, and asserts the migrated result. Wire the upgrade\n");
		sb.append(" * one of two ways (see docs/EModel-Tutorial.md and the EModel corpus's\n");
		sb.append(" * ModelVersionUpgradeTest):\n");
		sb.append(" * <ul>\n");
		sb.append(" *   <li>through the app's {@code BatchUpgradeConfigurer} / {@code BatchUpgrader}, or\n");
		sb.append(" *   <li>by building the {@code EModelEvolution} from ").append(modelName)
				.append("EvolutionBuilder and running\n");
		sb.append(" *       the {@code UpgradingURIConverter} + {@code EModelEvolutionModelUpgrader} pipeline.\n");
		sb.append(" * </ul>\n");
		sb.append(" */\n");
		sb.append("class ").append(className).append(" {\n\n");
		sb.append("\t/** Sample v").append(sourceVersion).append(" instance on the test classpath. */\n");
		sb.append("\tprivate static final String FIXTURE = \"").append(fixtureResourcePath).append("\";\n\n");
		sb.append("\t@Test\n");
		sb.append("\tvoid upgrades").append(srcSuffix).append("To").append(tgtSuffix).append("() throws Exception {\n");
		sb.append("\t\t// TODO 1. load FIXTURE (a v").append(sourceVersion).append(" instance) into a ResourceSet\n");
		sb.append("\t\t// TODO 2. upgrade it to v").append(targetVersion)
				.append(" through your evolution's upgrade pipeline\n");
		sb.append("\t\t// TODO 3. assert the migrated model — e.g. a renamed/added feature has its expected value\n");
		sb.append("\t\tfail(\"implement the v").append(sourceVersion).append(" -> v").append(targetVersion)
				.append(" migration assertions\");\n");
		sb.append("\t}\n");
		sb.append("}\n");
		return sb.toString();
	}

	/**
	 * The <b>functional</b> archetype: drives the upgrade through the generated {@code <Model>Upgrade}
	 * facade (load the fixture on an upgrading ResourceSet), asserts the structural invariants that
	 * hold for <em>any</em> correct migration (the root upgraded, the result validates, no reference
	 * dangles), and appends a <b>delta-derived checklist</b> — one line per change from the schema
	 * diff — for the value-specific assertions only the author can write. Unlike the stub above it is
	 * green from the start (the structural checks are real), then the developer strengthens it.
	 */
	public static String renderFunctional(String modelName, Version sourceVersion, Version targetVersion,
			String testPackage, String facadeFqn, String fixtureResourcePath, SchemaDelta delta) {
		String srcSuffix = sourceVersion.classSuffix();
		String tgtSuffix = targetVersion.classSuffix();
		String facade = simpleName(facadeFqn);
		String className = modelName + "Migration" + srcSuffix + "To" + tgtSuffix + "Test";

		StringBuilder sb = new StringBuilder();
		sb.append("package ").append(testPackage).append(";\n\n");
		for (String imp : new String[] {
				"org.eclipse.emf.common.util.Diagnostic", "org.eclipse.emf.common.util.URI",
				"org.eclipse.emf.ecore.EObject", "org.eclipse.emf.ecore.resource.Resource",
				"org.eclipse.emf.ecore.resource.ResourceSet", "org.eclipse.emf.ecore.util.Diagnostician",
				"org.eclipse.emf.ecore.util.EcoreUtil", "org.junit.jupiter.api.Test" }) {
			sb.append("import ").append(imp).append(";\n");
		}
		sb.append("import ").append(facadeFqn).append(";\n");
		sb.append("import static org.junit.jupiter.api.Assertions.assertEquals;\n");
		sb.append("import static org.junit.jupiter.api.Assertions.assertNotNull;\n");
		sb.append("import static org.junit.jupiter.api.Assertions.assertTrue;\n\n");
		sb.append("/** Functional round-trip test for the ").append(modelName).append(" v").append(sourceVersion)
				.append(" -> v").append(targetVersion).append(" migration. */\n");
		sb.append("class ").append(className).append(" {\n\n");
		sb.append("\tprivate static final String FIXTURE = \"/").append(fixtureResourcePath).append("\";\n\n");
		sb.append("\t@Test\n");
		sb.append("\tvoid upgrades").append(srcSuffix).append("To").append(tgtSuffix).append("() throws Exception {\n");
		sb.append("\t\tResourceSet resourceSet = ").append(facade).append(".upgradingResourceSet();\n");
		sb.append("\t\tURI uri = URI.createURI(getClass().getResource(FIXTURE).toString());\n");
		sb.append("\t\tResource resource = resourceSet.getResource(uri, true);\n");
		sb.append("\t\tEObject migrated = resource.getContents().get(0);\n\n");
		sb.append("\t\t// Structural invariants of any correct migration:\n");
		sb.append("\t\tassertNotNull(migrated, \"the instance upgraded to a non-null root\");\n");
		sb.append("\t\tassertEquals(").append(facade).append(".targetContentType(), migrated.eClass().getEPackage().getNsURI(),\n");
		sb.append("\t\t\t\t\"the instance was upgraded to the newest version\");\n");
		sb.append("\t\tDiagnostic diagnostic = Diagnostician.INSTANCE.validate(migrated);\n");
		sb.append("\t\tassertTrue(diagnostic.getSeverity() < Diagnostic.ERROR,\n");
		sb.append("\t\t\t\t\"migrated model validates: \" + diagnostic.getMessage());\n");
		sb.append("\t\tassertTrue(EcoreUtil.UnresolvedProxyCrossReferencer.find(migrated).isEmpty(),\n");
		sb.append("\t\t\t\t\"no dangling cross-references after migration\");\n\n");
		sb.append("\t\t// Delta checklist — assert the value your migration should carry for each change\n");
		sb.append("\t\t// of v").append(sourceVersion).append(" -> v").append(targetVersion).append(":\n");
		if (delta == null || delta.getChanges().isEmpty()) {
			sb.append("\t\t//   (no schema changes detected — name-matching carries everything.)\n");
		} else {
			for (SchemaDelta.Change change : delta.getChanges()) {
				sb.append("\t\t//   ").append(change.getKind().label()).append(' ')
						.append(location(change));
				if (change.getDetail() != null && !change.getDetail().isEmpty()) {
					sb.append(" (").append(change.getDetail()).append(')');
				}
				sb.append('\n');
			}
		}
		sb.append("\t}\n");
		sb.append("}\n");
		return sb.toString();
	}

	/**
	 * The <b>performance</b> archetype: upgrades committed fixtures of increasing size through the
	 * facade and reports time-vs-object-count, so a copier that turns the migration superlinear shows
	 * up. {@code sizedFixtures} is {@code {sizeLabel, classpath-resource-path}} pairs, smallest first.
	 * (For a per-step breakdown, build the upgrader from {@code <Model>Upgrade.evolution()} and read
	 * {@code getLastRunMetrics()} — see docs/EModel-Migration-Performance.md.)
	 */
	public static String renderPerformance(String modelName, String testPackage, String facadeFqn,
			java.util.List<String[]> sizedFixtures) {
		String facade = simpleName(facadeFqn);
		String className = modelName + "MigrationPerformanceTest";
		StringBuilder sb = new StringBuilder();
		sb.append("package ").append(testPackage).append(";\n\n");
		for (String imp : new String[] {
				"org.eclipse.emf.common.util.URI", "org.eclipse.emf.ecore.EObject",
				"org.eclipse.emf.ecore.resource.Resource", "org.eclipse.emf.ecore.resource.ResourceSet",
				"org.junit.jupiter.api.Test" }) {
			sb.append("import ").append(imp).append(";\n");
		}
		sb.append("import ").append(facadeFqn).append(";\n");
		sb.append("import static org.junit.jupiter.api.Assertions.assertNotNull;\n\n");
		sb.append("/** Performance profile for the ").append(modelName)
				.append(" migration: upgrade cost vs model size (report-only; host-dependent). */\n");
		sb.append("class ").append(className).append(" {\n\n");
		sb.append("\tprivate static final String[][] FIXTURES = {\n");
		for (String[] fixture : sizedFixtures) {
			sb.append("\t\t\t{ \"").append(fixture[0]).append("\", \"/").append(fixture[1]).append("\" },\n");
		}
		sb.append("\t};\n\n");
		sb.append("\t@Test\n");
		sb.append("\tvoid migrationCostVsModelSize() throws Exception {\n");
		sb.append("\t\tSystem.out.println(\"=== ").append(modelName).append(" migration cost vs model size ===\");\n");
		sb.append("\t\tfor (String[] fixture : FIXTURES) {\n");
		sb.append("\t\t\tResourceSet resourceSet = ").append(facade).append(".upgradingResourceSet();\n");
		sb.append("\t\t\tURI uri = URI.createURI(getClass().getResource(fixture[1]).toString());\n");
		sb.append("\t\t\tlong start = System.nanoTime();\n");
		sb.append("\t\t\tResource resource = resourceSet.getResource(uri, true);\n");
		sb.append("\t\t\tEObject migrated = resource.getContents().get(0);\n");
		sb.append("\t\t\tassertNotNull(migrated);\n");
		sb.append("\t\t\tdouble ms = (System.nanoTime() - start) / 1_000_000.0;\n");
		sb.append("\t\t\tSystem.out.printf(\"  %-8s %6d objects  %8.1f ms%n\", fixture[0], countObjects(migrated), ms);\n");
		sb.append("\t\t}\n");
		sb.append("\t}\n\n");
		sb.append("\tprivate static int countObjects(EObject root) {\n");
		sb.append("\t\tint count = 1;\n");
		sb.append("\t\tfor (java.util.Iterator<EObject> it = root.eAllContents(); it.hasNext(); it.next()) {\n");
		sb.append("\t\t\tcount++;\n");
		sb.append("\t\t}\n");
		sb.append("\t\treturn count;\n");
		sb.append("\t}\n");
		sb.append("}\n");
		return sb.toString();
	}

	/**
	 * The <b>memory</b> archetype: repeatedly upgrades one fixture through the facade and asserts the
	 * framework releases each migration's working set — the migrator registry and the ResourceSet do
	 * not grow (deterministic; {@code ResourceSetLeakWatch} stays silent) — with an approximate peak
	 * via {@code HeapUsage}. Mirrors the corpus memory profile.
	 */
	public static String renderMemory(String modelName, String testPackage, String facadeFqn,
			String fixtureResourcePath) {
		String facade = simpleName(facadeFqn);
		String className = modelName + "MigrationMemoryTest";
		StringBuilder sb = new StringBuilder();
		sb.append("package ").append(testPackage).append(";\n\n");
		for (String imp : new String[] {
				"org.eclipse.emf.common.util.URI", "org.eclipse.emf.ecore.resource.Resource",
				"org.eclipse.emf.ecore.resource.ResourceSet",
				"com.humanfactor.emf.emodel.registry.IMigrator", "com.humanfactor.emf.upgrade.HeapUsage",
				"com.humanfactor.emf.upgrade.ResourceSetLeakWatch", "org.junit.jupiter.api.Test" }) {
			sb.append("import ").append(imp).append(";\n");
		}
		sb.append("import ").append(facadeFqn).append(";\n");
		sb.append("import static org.junit.jupiter.api.Assertions.assertEquals;\n");
		sb.append("import static org.junit.jupiter.api.Assertions.assertTrue;\n\n");
		sb.append("/** Memory/leak profile for the ").append(modelName)
				.append(" migration: repeated upgrades must not accumulate. */\n");
		sb.append("class ").append(className).append(" {\n\n");
		sb.append("\tprivate static final String FIXTURE = \"/").append(fixtureResourcePath).append("\";\n\n");
		sb.append("\t@Test\n");
		sb.append("\tvoid migrationDoesNotLeakAcrossUpgrades() throws Exception {\n");
		sb.append("\t\tResourceSet resourceSet = ").append(facade).append(".upgradingResourceSet();\n");
		sb.append("\t\tResourceSetLeakWatch watch = ResourceSetLeakWatch.install(resourceSet, 50);\n");
		sb.append("\t\tURI uri = URI.createURI(getClass().getResource(FIXTURE).toString());\n");
		sb.append("\t\tint registryBefore = IMigrator.Registry.INSTANCE.size();\n\n");
		sb.append("\t\tfor (int i = 0; i < 3; i++) {\n");
		sb.append("\t\t\tupgradeOnce(resourceSet, uri); // warm up JIT / class loading\n");
		sb.append("\t\t}\n");
		sb.append("\t\tlong heapBefore = usedHeapAfterGc();\n");
		sb.append("\t\tfor (int i = 0; i < 20; i++) {\n");
		sb.append("\t\t\tupgradeOnce(resourceSet, uri);\n");
		sb.append("\t\t}\n");
		sb.append("\t\tlong heapAfter = usedHeapAfterGc();\n\n");
		sb.append("\t\tSystem.out.printf(\"Leak guard: registry %d->%d, heap %s -> %s%n\", registryBefore,\n");
		sb.append("\t\t\t\tIMigrator.Registry.INSTANCE.size(), HeapUsage.formatBytes(heapBefore),\n");
		sb.append("\t\t\t\tHeapUsage.formatBytes(heapAfter));\n");
		sb.append("\t\tassertEquals(registryBefore, IMigrator.Registry.INSTANCE.size(),\n");
		sb.append("\t\t\t\t\"no migrator accumulates in the registry across upgrades\");\n");
		sb.append("\t\tassertEquals(0, watch.getWarningCount(), \"the ResourceSet does not accumulate resources\");\n");
		sb.append("\t\tassertTrue(heapAfter - heapBefore < 128L * 1024 * 1024, \"no runaway heap growth\");\n");
		sb.append("\t}\n\n");
		sb.append("\tprivate static void upgradeOnce(ResourceSet resourceSet, URI uri) {\n");
		sb.append("\t\tResource resource = resourceSet.getResource(uri, true);\n");
		sb.append("\t\tresource.unload();\n");
		sb.append("\t\tresourceSet.getResources().remove(resource);\n");
		sb.append("\t}\n\n");
		sb.append("\tprivate static long usedHeapAfterGc() {\n");
		sb.append("\t\tfor (int i = 0; i < 4; i++) {\n");
		sb.append("\t\t\tSystem.gc();\n");
		sb.append("\t\t\ttry {\n");
		sb.append("\t\t\t\tThread.sleep(60);\n");
		sb.append("\t\t\t} catch (InterruptedException e) {\n");
		sb.append("\t\t\t\tThread.currentThread().interrupt();\n");
		sb.append("\t\t\t}\n");
		sb.append("\t\t}\n");
		sb.append("\t\treturn HeapUsage.usedBytes();\n");
		sb.append("\t}\n");
		sb.append("}\n");
		return sb.toString();
	}

	private static String location(SchemaDelta.Change change) {
		return change.getMember() == null || change.getMember().isEmpty() ? change.getClassifier()
				: change.getClassifier() + "." + change.getMember();
	}

	private static String simpleName(String fqn) {
		int dot = fqn.lastIndexOf('.');
		return dot < 0 ? fqn : fqn.substring(dot + 1);
	}
}
