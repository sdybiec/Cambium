package com.humanfactor.emf.emodel.outofcore.downgrade;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.eclipse.emf.common.util.BasicMonitor;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.humanfactor.emf.emodel.downgrade.DowngradeCli;
import com.humanfactor.emf.emodel.outofcore.ExtLibraryEvolution;
import com.humanfactor.emf.emodel.outofcore.ExtLibraryModels;
import com.humanfactor.emf.emodel.upgrade.EModelEvolutionModelUpgrader;
import com.humanfactor.emf.partitioning.workload.LibraryDataGenerator;
import com.humanfactor.emf.upgrade.BackupManifest;
import com.humanfactor.emf.upgrade.RestoreCli;

/**
 * {@link DowngradeCli} end to end on a directory of ExtLibrary models: an export, a rollback that goes ahead, one
 * that is refused and writes nothing, its undoing with {@link RestoreCli}, and the usage errors.
 */
public class DowngradeCliTest {

	private static final String LOSSLESS = ExtLibraryDowngradeConfigurer.class.getName();
	private static final String LOSSY = ExtLibraryDowngradeConfigurer.Lossy.class.getName();

	@Rule
	public TemporaryFolder folder = new TemporaryFolder();

	private final EModelEvolutionModelUpgrader upgrader = new EModelEvolutionModelUpgrader(
			ExtLibraryEvolution.get().getEvolution());

	private File models;
	private byte[] a100;
	private byte[] a210;
	private byte[] b200;
	private byte[] c100;

	/** Three models: one at 2.1.0, one at 2.0.0, one still at 1.0.0. */
	@Before
	public void writeModels() throws Exception {
		models = folder.newFolder("models");
		a100 = monolith(1);
		a210 = upgrade(a100, ExtLibraryEvolution.V2_1_0);
		b200 = upgrade(monolith(2), ExtLibraryEvolution.V2_0_0);
		c100 = monolith(3);
		Files.write(models.toPath().resolve("a.xmi"), a210);
		Files.write(models.toPath().resolve("b.xmi"), b200);
		Files.write(models.toPath().resolve("c.xmi"), c100);
	}

	/** An export writes every model at the version asked for, and leaves the originals as they were. */
	@Test
	public void anExportWritesCopiesAtTheOlderVersion() throws Exception {
		File out = new File(folder.getRoot(), "export");
		String report = run(0, "--configurer", LOSSLESS, "--input", models.getPath(), "--to", "1.1.0", "--output",
				out.getPath());

		assertTrue(report, report.contains("ok         a.xmi: 2.1.0 -> 1.1.0, nothing lost"));
		assertTrue(report, report.contains("ok         b.xmi: 2.0.0 -> 1.1.0, nothing lost"));
		assertTrue(report, report.contains("unchanged  c.xmi: already at 1.0.0"));
		for (String name : new String[] { "a.xmi", "b.xmi" }) {
			assertTrue(name, new String(Files.readAllBytes(out.toPath().resolve(name)), StandardCharsets.UTF_8)
					.contains(ExtLibraryEvolution.V1_1_0));
		}
		assertArrayEquals("a model already older goes into the export as it is", c100,
				Files.readAllBytes(out.toPath().resolve("c.xmi")));
		assertArrayEquals("the originals are untouched", a210, Files.readAllBytes(models.toPath().resolve("a.xmi")));
	}

	/** An export goes ahead when values are lost, and reports them. */
	@Test
	public void anExportReportsWhatItLoses() throws Exception {
		File out = new File(folder.getRoot(), "export");
		String report = run(0, "--configurer", LOSSY, "--input", models.getPath(), "--to", "1.1.0", "--output",
				out.getPath());
		assertTrue(report, report.contains("LOSES      a.xmi: 2.1.0 -> 1.1.0"));
		assertTrue(report, report.contains("Loan.durationDays"));
		assertTrue(Files.exists(out.toPath().resolve("a.xmi")));
	}

	/** A rollback that would lose values writes nothing, not even a backup, and exits with failure. */
	@Test
	public void aRollbackThatWouldLoseValuesWritesNothing() throws Exception {
		File backup = new File(folder.getRoot(), "backup");
		String report = run(1, "--configurer", LOSSY, "--input", models.getPath(), "--to", "1.1.0", "--backup",
				backup.getPath());
		assertTrue(report, report.contains("Nothing was written: the rollback would lose the values above"));
		assertArrayEquals(a210, Files.readAllBytes(models.toPath().resolve("a.xmi")));
		assertArrayEquals(b200, Files.readAllBytes(models.toPath().resolve("b.xmi")));
		assertFalse("no backup is taken for a refused rollback", backup.exists());
	}

	/**
	 * A rollback rewrites the files in place after backing each up, and the backup undoes it: RestoreCli gives back
	 * the exact bytes.
	 */
	@Test
	public void aRollbackGoesAheadAndCanBeUndone() throws Exception {
		File backup = new File(folder.getRoot(), "backup");
		String report = run(0, "--configurer", LOSSLESS, "--input", models.getPath(), "--to", "1.0.0", "--backup",
				backup.getPath());
		assertTrue(report, report.contains("Wrote 2 file(s) in place"));
		assertEquals(ModelDowngraderTest.dump(a100),
				ModelDowngraderTest.dump(Files.readAllBytes(models.toPath().resolve("a.xmi"))));
		assertArrayEquals("a model already at 1.0.0 is left alone", c100,
				Files.readAllBytes(models.toPath().resolve("c.xmi")));
		assertEquals(2, BackupManifest.read(backup.toPath()).size());

		ByteArrayOutputStream restoreOut = new ByteArrayOutputStream();
		int restored = RestoreCli.execute(new String[] { "--backup", backup.getPath(), "--output", models.getPath() },
				new PrintStream(restoreOut, true, StandardCharsets.UTF_8));
		assertEquals(restoreOut.toString(StandardCharsets.UTF_8), 0, restored);
		assertArrayEquals(a210, Files.readAllBytes(models.toPath().resolve("a.xmi")));
		assertArrayEquals(b200, Files.readAllBytes(models.toPath().resolve("b.xmi")));
	}

	/** With --accept-loss a lossy rollback goes ahead, still reporting what it lost. */
	@Test
	public void anAcceptedLossLetsARollbackGoAhead() throws Exception {
		String report = run(0, "--configurer", LOSSY, "--input", models.getPath(), "--to", "1.1.0", "--backup",
				new File(folder.getRoot(), "backup").getPath(), "--accept-loss");
		assertTrue(report, report.contains("LOSES      a.xmi"));
		assertTrue(new String(Files.readAllBytes(models.toPath().resolve("a.xmi")), StandardCharsets.UTF_8)
				.contains(ExtLibraryEvolution.V1_1_0));
	}

	/** A dry run reports and writes nothing. */
	@Test
	public void aDryRunWritesNothing() throws Exception {
		String report = run(0, "--configurer", LOSSLESS, "--input", models.getPath(), "--to", "1.0.0", "--dry-run");
		assertTrue(report, report.contains("(dry run: nothing was written)"));
		assertArrayEquals(a210, Files.readAllBytes(models.toPath().resolve("a.xmi")));
	}

	/** A rollback without a backup, a missing --to, and a configurer with no inverse steps are usage errors. */
	@Test
	public void usageErrors() throws Exception {
		String noBackup = run(2, "--configurer", LOSSLESS, "--input", models.getPath(), "--to", "1.0.0");
		assertTrue(noBackup, noBackup.contains("needs --backup"));
		String noTo = run(2, "--configurer", LOSSLESS, "--input", models.getPath(), "--output", "x");
		assertTrue(noTo, noTo.contains("--to is required"));
		String notADowngradeConfigurer = run(2, "--configurer",
				com.humanfactor.emf.emodel.outofcore.ExtLibraryUpgradeConfigurer.class.getName(), "--input",
				models.getPath(), "--to", "1.0.0", "--output", "x");
		assertTrue(notADowngradeConfigurer, notADowngradeConfigurer.contains("does not implement"));
	}

	private String run(int expectedExit, String... argv) {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		PrintStream print = new PrintStream(out, true, StandardCharsets.UTF_8);
		int exit = DowngradeCli.execute(argv, print, print);
		String text = out.toString(StandardCharsets.UTF_8);
		assertEquals(text, expectedExit, exit);
		return text;
	}

	private byte[] monolith(long seed) throws Exception {
		Path file = folder.newFolder().toPath().resolve("library.xmi");
		ExtLibraryModels.writeMonolith(file, LibraryDataGenerator.Config.scale(seed, 2));
		return Files.readAllBytes(file);
	}

	private byte[] upgrade(byte[] document, String to) throws Exception {
		try (InputStream in = upgrader.upgradeModel(new ByteArrayInputStream(document), ExtLibraryEvolution.V1_0_0, to,
				new BasicMonitor())) {
			return in.readAllBytes();
		}
	}
}
