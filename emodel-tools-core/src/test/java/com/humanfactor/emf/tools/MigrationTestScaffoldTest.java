package com.humanfactor.emf.tools;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;

import org.junit.jupiter.api.Test;
import com.humanfactor.emf.tools.detect.SchemaDelta;
import com.humanfactor.emf.tools.identity.Version;
import com.humanfactor.emf.tools.scaffold.MigrationTestScaffold;

class MigrationTestScaffoldTest {

	private static final String FACADE = "com.acme.model.runtime.WidgetUpgrade";

	@Test
	void rendersARedRoundTripSkeletonNamingTheFixtureAndStep() throws Exception {
		String src = MigrationTestScaffold.render("Widget", Version.parse("1.0.0"), Version.parse("2.0.0"),
				"com.acme.model.upgrade", "fixtures/widget-1.0.0.widget");

		assertTrue(src.contains("package com.acme.model.upgrade;"), "declared in the given package");
		assertTrue(src.contains("class WidgetMigrationV1_0_0ToV2_0_0Test"), "named for the step");
		assertTrue(src.contains("void upgradesV1_0_0ToV2_0_0()"), "test method named for the step");
		assertTrue(src.contains("\"fixtures/widget-1.0.0.widget\""), "wires the fixture path");
		assertTrue(src.contains("@Test"), "is a JUnit test");
		assertTrue(src.contains("fail("), "fails until implemented (red)");
		assertTrue(src.contains("TODO"), "leaves the upgrade + assertions as guided TODOs");
	}

	@Test
	void functionalArchetypeDrivesTheFacadeAssertsInvariantsAndListsTheDelta() throws Exception {
		SchemaDelta delta = new SchemaDelta("urn:w/1", "urn:w/2");
		delta.add(new SchemaDelta.Change(SchemaDelta.ChangeKind.FEATURE_RENAMED, "Book", "isbn", "-> isbnCode", null));
		delta.add(new SchemaDelta.Change(SchemaDelta.ChangeKind.FEATURE_ADDED, "Book", "pageCount", null, null));

		String src = MigrationTestScaffold.renderFunctional("Widget", Version.parse("1.0.0"), Version.parse("2.0.0"),
				"com.acme.model.upgrade", FACADE, "fixtures/widget-1.0.0.widget", delta);

		assertTrue(src.contains("import com.acme.model.runtime.WidgetUpgrade;"), "imports the facade");
		assertTrue(src.contains("WidgetUpgrade.upgradingResourceSet()"), "drives the upgrade through the facade");
		assertTrue(src.contains("WidgetUpgrade.targetContentType(), migrated.eClass().getEPackage().getNsURI()"),
				"asserts the instance was really upgraded, not loaded as it was");
		assertTrue(src.contains("Diagnostician.INSTANCE.validate(migrated)"), "asserts the migrated model validates");
		assertTrue(src.contains("UnresolvedProxyCrossReferencer.find(migrated)"), "asserts no dangling references");
		assertTrue(src.contains("Book.isbn"), "lists the renamed feature from the delta");
		assertTrue(src.contains("-> isbnCode"), "includes the change detail");
		assertTrue(src.contains("Book.pageCount"), "lists the added feature from the delta");
		assertFalse(src.contains("fail("), "the structural assertions are real — not a red stub");
	}

	@Test
	void performanceArchetypeReportsCostVsSizeAcrossFixtures() {
		String src = MigrationTestScaffold.renderPerformance("Widget", "com.acme.model.upgrade", FACADE,
				Arrays.asList(new String[] { "20", "fixtures/widget-1.0.0-20.widget" },
						new String[] { "200", "fixtures/widget-1.0.0-200.widget" }));

		assertTrue(src.contains("class WidgetMigrationPerformanceTest"), "named performance test");
		assertTrue(src.contains("\"/fixtures/widget-1.0.0-20.widget\""), "wires the small fixture");
		assertTrue(src.contains("\"/fixtures/widget-1.0.0-200.widget\""), "wires the large fixture");
		assertTrue(src.contains("System.nanoTime()"), "times the upgrade");
		assertTrue(src.contains("countObjects("), "reports object count");
		assertTrue(src.contains("WidgetUpgrade.upgradingResourceSet()"), "upgrades through the facade");
	}

	@Test
	void memoryArchetypeGuardsAgainstAccumulation() {
		String src = MigrationTestScaffold.renderMemory("Widget", "com.acme.model.upgrade", FACADE,
				"fixtures/widget-1.0.0-200.widget");

		assertTrue(src.contains("class WidgetMigrationMemoryTest"), "named memory test");
		assertTrue(src.contains("ResourceSetLeakWatch.install(resourceSet, 50)"), "installs the leak watch");
		assertTrue(src.contains("IMigrator.Registry.INSTANCE.size()"), "checks the migrator registry");
		assertTrue(src.contains("HeapUsage.formatBytes"), "reports heap via HeapUsage");
		assertTrue(src.contains("assertEquals(0, watch.getWarningCount()"), "asserts no resource accumulation");
		assertTrue(src.contains("no runaway heap growth"), "has the heap backstop");
	}
}
