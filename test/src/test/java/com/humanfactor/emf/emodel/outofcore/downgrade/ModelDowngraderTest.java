package com.humanfactor.emf.emodel.outofcore.downgrade;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.emf.common.util.BasicMonitor;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.humanfactor.emf.emodel.EModel;
import com.humanfactor.emf.emodel.downgrade.DowngradeLossException;
import com.humanfactor.emf.emodel.downgrade.DowngradeMode;
import com.humanfactor.emf.emodel.downgrade.DowngradePlan;
import com.humanfactor.emf.emodel.downgrade.DowngradeResult;
import com.humanfactor.emf.emodel.downgrade.InverseSteps;
import com.humanfactor.emf.emodel.downgrade.ModelDowngrader;
import com.humanfactor.emf.emodel.outofcore.ExtLibraryEvolution;
import com.humanfactor.emf.emodel.outofcore.ExtLibraryModels;
import com.humanfactor.emf.emodel.outofcore.downgrade.ExtLibraryInverseSteps.InverseV1_1_0;
import com.humanfactor.emf.emodel.outofcore.downgrade.ExtLibraryInverseSteps.InverseV2_1_0;
import com.humanfactor.emf.emodel.upgrade.EModelEvolutionModelUpgrader;
import com.humanfactor.emf.emodel.upgrade.copier.ValueLoss;
import com.humanfactor.emf.partitioning.workload.LibraryDataGenerator;
import com.humanfactor.emf.upgrade.ModelEvolutionException;

/**
 * Downgrading the ExtLibrary chain (1.0.0 to 2.1.0) with {@link ModelDowngrader}: the round-trip properties every
 * inverse step needs, the measured loss, a rollback refusing it, the generated inverse of a renaming step, and the
 * plan's refusals.
 */
public class ModelDowngraderTest {

	@Rule
	public TemporaryFolder folder = new TemporaryFolder();

	private final ExtLibraryEvolution extLibrary = ExtLibraryEvolution.get();
	private final EModelEvolutionModelUpgrader upgrader = new EModelEvolutionModelUpgrader(extLibrary.getEvolution());

	/** Older data comes back unchanged: a 1.0.0 model upgraded to 2.1.0 and taken back is the model it was. */
	@Test
	public void olderDataComesBackUnchanged() throws Exception {
		for (long seed = 1; seed <= 3; seed++) {
			byte[] original = monolith(seed);
			byte[] newest = upgrade(original, ExtLibraryEvolution.V1_0_0, ExtLibraryEvolution.V2_1_0);

			ModelDowngrader downgrader = new ModelDowngrader(upgrader, ExtLibraryInverseSteps.lossless());
			DowngradeResult back = downgrader.downgrade(new ByteArrayInputStream(newest), null,
					model(ExtLibraryEvolution.V2_1_0), model(ExtLibraryEvolution.V1_0_0), DowngradeMode.ROLLBACK,
					new BasicMonitor());

			assertEquals("nothing is lost: every dropped value is derived, and declared handled", List.of(),
					back.getLosses());
			assertEquals(3, back.getPlan().getSteps().size());
			assertEquals("seed " + seed, dump(original), dump(back.getBytes()));
		}
	}

	/**
	 * Newer data loses only what is measured: taken back to 1.1.0 by the generated inverse of the renaming step, a
	 * 2.0.0 model loses every loan's duration, each reported, and nothing else; upgraded again it is the same model,
	 * since the duration is computed from the loan's dates.
	 */
	@Test
	public void newerDataLosesOnlyWhatIsMeasured() throws Exception {
		byte[] v200 = upgrade(monolith(7), ExtLibraryEvolution.V1_0_0, ExtLibraryEvolution.V2_0_0);
		int loans = count(v200, "Loan");
		assertTrue("the model has loans", loans > 0);

		ModelDowngrader downgrader = new ModelDowngrader(upgrader, ExtLibraryInverseSteps.withGenerated2_0_0());
		DowngradeResult back = downgrader.downgrade(new ByteArrayInputStream(v200), null,
				model(ExtLibraryEvolution.V2_0_0), model(ExtLibraryEvolution.V1_1_0), DowngradeMode.EXPORT,
				new BasicMonitor());

		assertEquals("one loss per loan", loans, back.getLosses().size());
		for (ValueLoss loss : back.getLosses()) {
			assertEquals("Loan", loss.getSourceClass());
			assertEquals("durationDays", loss.getFeature());
			assertEquals(ValueLoss.Kind.NO_TARGET_FEATURE, loss.getKind());
			assertTrue("the loss names the loan", loss.getSourceId() != null);
		}
		assertTrue("the generated inverse turned the pages rename round",
				String.join("\n", dump(back.getBytes())).contains(" pages="));

		byte[] again = upgrade(back.getBytes(), ExtLibraryEvolution.V1_1_0, ExtLibraryEvolution.V2_0_0);
		assertEquals(dump(v200), dump(again));
	}

	/** A rollback that would lose a value is refused, naming the values, unless loss is accepted. */
	@Test
	public void aRollbackThatLosesValuesIsRefusedUnlessAccepted() throws Exception {
		byte[] v200 = upgrade(monolith(5), ExtLibraryEvolution.V1_0_0, ExtLibraryEvolution.V2_0_0);
		ModelDowngrader downgrader = new ModelDowngrader(upgrader, ExtLibraryInverseSteps.withGenerated2_0_0());
		try {
			downgrader.downgrade(new ByteArrayInputStream(v200), null, model(ExtLibraryEvolution.V2_0_0),
					model(ExtLibraryEvolution.V1_1_0), DowngradeMode.ROLLBACK, new BasicMonitor());
			fail("a rollback losing durations must be refused");
		} catch (DowngradeLossException expected) {
			assertEquals(count(v200, "Loan"), expected.getLosses().size());
			assertTrue(expected.getMessage(), expected.getMessage().contains("durationDays"));
		}

		downgrader.setAcceptLoss(true);
		DowngradeResult accepted = downgrader.downgrade(new ByteArrayInputStream(v200), null,
				model(ExtLibraryEvolution.V2_0_0), model(ExtLibraryEvolution.V1_1_0), DowngradeMode.ROLLBACK,
				new BasicMonitor());
		assertTrue("an accepted loss is still reported", accepted.hasLoss());
	}

	/** A loaded model is downgraded as a document is, and left as it was. */
	@Test
	public void aLoadedModelIsDowngradedAndLeftAsItWas() throws Exception {
		byte[] v210 = upgrade(monolith(2), ExtLibraryEvolution.V1_0_0, ExtLibraryEvolution.V2_1_0);
		Resource resource = load(v210);
		EObject root = resource.getContents().get(0);
		List<String> before = ExtLibraryModels.dump(all(root));

		DowngradeResult back = new ModelDowngrader(upgrader, ExtLibraryInverseSteps.lossless()).downgrade(root,
				model(ExtLibraryEvolution.V2_1_0), model(ExtLibraryEvolution.V2_0_0), DowngradeMode.ROLLBACK,
				new BasicMonitor());

		assertEquals(ExtLibraryEvolution.V2_0_0, back.getRoot().eClass().getEPackage().getNsURI());
		assertEquals("the source is untouched", before, ExtLibraryModels.dump(all(root)));
		assertNotEquals(before, ExtLibraryModels.dump(all(back.getRoot())));
		assertTrue(back.getBytes() == null);
	}

	/**
	 * The plan names what each step can lose, leaving out what a step declares it handles: 2.0.0 added
	 * {@code Book.recommendedBy}, which 1.1.0 cannot hold, and the generated inverse also drops the duration.
	 */
	@Test
	public void thePlanNamesWhatEachStepCanLose() throws Exception {
		String recommendedBy = "2.0.0 -> 1.1.0: Book.recommendedBy: 1.1.0 has no feature for it";
		DowngradePlan generated = new ModelDowngrader(upgrader, ExtLibraryInverseSteps.withGenerated2_0_0())
				.plan(model(ExtLibraryEvolution.V2_1_0), model(ExtLibraryEvolution.V1_0_0));
		assertEquals(List.of(recommendedBy, "2.0.0 -> 1.1.0: Loan.durationDays: 1.1.0 has no feature for it"),
				generated.getKnownLoss());
		assertTrue(generated.render(), generated.render().contains("can lose Loan.durationDays"));

		DowngradePlan lossless = new ModelDowngrader(upgrader, ExtLibraryInverseSteps.lossless())
				.plan(model(ExtLibraryEvolution.V2_1_0), model(ExtLibraryEvolution.V1_0_0));
		assertEquals(List.of(recommendedBy), lossless.getKnownLoss());
	}

	/**
	 * What counts is what is set: a feature only the newer version has loses nothing while no one sets it (the
	 * round trips above), but once a user sets it after the upgrade, a rollback is refused, naming the object, and an
	 * export drops it and reports it.
	 */
	@Test
	public void anEditMadeAfterTheUpgradeBlocksARollback() throws Exception {
		byte[] v200 = upgrade(monolith(4), ExtLibraryEvolution.V1_0_0, ExtLibraryEvolution.V2_0_0);
		Resource resource = load(v200);
		EObject book = null;
		EObject borrower = null;
		for (EObject object : all(resource.getContents().get(0))) {
			if (book == null && "Book".equals(object.eClass().getName())) {
				book = object;
			}
			if (borrower == null && "Borrower".equals(object.eClass().getName())) {
				borrower = object;
			}
		}
		book.eSet(book.eClass().getEStructuralFeature("recommendedBy"), borrower);
		String bookId = ((org.eclipse.emf.ecore.xmi.XMLResource) resource).getID(book);
		java.io.ByteArrayOutputStream edited = new java.io.ByteArrayOutputStream();
		resource.save(edited, null);

		ModelDowngrader downgrader = new ModelDowngrader(upgrader, ExtLibraryInverseSteps.lossless());
		try {
			downgrader.downgrade(new ByteArrayInputStream(edited.toByteArray()), null, model(ExtLibraryEvolution.V2_0_0),
					model(ExtLibraryEvolution.V1_1_0), DowngradeMode.ROLLBACK, new BasicMonitor());
			fail("the recommendation would be lost");
		} catch (DowngradeLossException expected) {
			assertEquals(1, expected.getLosses().size());
			ValueLoss loss = expected.getLosses().get(0);
			assertEquals("Book", loss.getSourceClass());
			assertEquals("recommendedBy", loss.getFeature());
			assertEquals(bookId, loss.getSourceId());
		}
		DowngradeResult export = downgrader.downgrade(new ByteArrayInputStream(edited.toByteArray()), null,
				model(ExtLibraryEvolution.V2_0_0), model(ExtLibraryEvolution.V1_1_0), DowngradeMode.EXPORT,
				new BasicMonitor());
		assertEquals(1, export.getLosses().size());
	}

	/** A version with no inverse step cannot be gone back past, and the plan says which. */
	@Test
	public void aMissingInverseStepIsNamed() throws Exception {
		InverseSteps partial = new InverseSteps().add(new InverseV2_1_0()).add(new InverseV1_1_0());
		ModelDowngrader downgrader = new ModelDowngrader(upgrader, partial);
		assertEquals(1, downgrader.plan(model(ExtLibraryEvolution.V2_1_0), model(ExtLibraryEvolution.V2_0_0))
				.getSteps().size());
		try {
			downgrader.plan(model(ExtLibraryEvolution.V2_1_0), model(ExtLibraryEvolution.V1_0_0));
			fail("2.0.0 has no inverse step");
		} catch (ModelEvolutionException expected) {
			assertTrue(expected.getMessage(), expected.getMessage().contains("Version 2.0.0")
					&& expected.getMessage().contains("has no inverse step"));
		}
	}

	/** Going "back" to a newer version is refused, and a plan to the same version is empty. */
	@Test
	public void anUpgradeIsNotADowngrade() throws Exception {
		ModelDowngrader downgrader = new ModelDowngrader(upgrader, ExtLibraryInverseSteps.lossless());
		try {
			downgrader.plan(model(ExtLibraryEvolution.V2_0_0), model(ExtLibraryEvolution.V2_1_0));
			fail("2.1.0 is newer");
		} catch (ModelEvolutionException expected) {
			assertTrue(expected.getMessage(), expected.getMessage().contains("that is an upgrade"));
		}
		assertTrue(downgrader.plan(model(ExtLibraryEvolution.V2_0_0), model(ExtLibraryEvolution.V2_0_0)).getSteps()
				.isEmpty());
	}

	/** Two inverse steps back from one version are refused, and a moving step has no generated inverse. */
	@Test
	public void theRegistryRefusesWhatCannotWork() {
		try {
			new InverseSteps().add(new InverseV2_1_0()).add(new InverseV2_1_0());
			fail("two steps back from 2.1.0");
		} catch (IllegalArgumentException expected) {
			assertTrue(expected.getMessage(), expected.getMessage().contains("Two inverse steps"));
		}
		try {
			new InverseSteps().addReversed(new com.humanfactor.emf.emodel.outofcore.migrator.ExtLibraryMigratorV2_1_0());
			fail("2.1.0 -> 2.2.0 moves loans between branches");
		} catch (IllegalArgumentException expected) {
			assertTrue(expected.getMessage(), expected.getMessage().contains("moves objects"));
		}
		assertFalse(ExtLibraryInverseSteps.lossless().isEmpty());
	}

	// --- helpers -------------------------------------------------------------------------------------------------

	private EModel model(String nsURI) {
		return extLibrary.getEModel(nsURI);
	}

	private byte[] monolith(long seed) throws IOException {
		Path file = folder.newFolder().toPath().resolve("library.xmi");
		ExtLibraryModels.writeMonolith(file, LibraryDataGenerator.Config.scale(seed, 2));
		return Files.readAllBytes(file);
	}

	private byte[] upgrade(byte[] document, String from, String to) throws Exception {
		try (InputStream in = upgrader.upgradeModel(new ByteArrayInputStream(document), from, to,
				new BasicMonitor())) {
			return in.readAllBytes();
		}
	}

	static Resource load(byte[] document) throws IOException {
		ResourceSet set = new ResourceSetImpl();
		set.getResourceFactoryRegistry().getExtensionToFactoryMap().put("*", new XMIResourceFactoryImpl());
		Resource resource = set.createResource(URI.createURI("model.xmi"));
		resource.load(new ByteArrayInputStream(document), null);
		return resource;
	}

	static List<EObject> all(EObject root) {
		List<EObject> objects = new ArrayList<EObject>();
		objects.add(root);
		EcoreUtil.getAllProperContents(root, false).forEachRemaining(o -> objects.add((EObject) o));
		return objects;
	}

	static List<String> dump(byte[] document) throws IOException {
		return ExtLibraryModels.dump(all(load(document).getContents().get(0)));
	}

	private static int count(byte[] document, String eClassName) throws IOException {
		int count = 0;
		for (EObject object : all(load(document).getContents().get(0))) {
			if (eClassName.equals(object.eClass().getName())) {
				count++;
			}
		}
		return count;
	}
}
