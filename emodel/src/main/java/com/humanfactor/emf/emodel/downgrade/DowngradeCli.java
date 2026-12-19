package com.humanfactor.emf.emodel.downgrade;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.emf.common.util.BasicMonitor;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.resource.ContentHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.humanfactor.emf.emodel.EModel;
import com.humanfactor.emf.emodel.upgrade.EModelEvolutionModelUpgrader;
import com.humanfactor.emf.emodel.upgrade.copier.ValueLoss;
import com.humanfactor.emf.upgrade.BackupManifest;
import com.humanfactor.emf.upgrade.IModelUpgrader;
import com.humanfactor.emf.upgrade.UpgradingURIConverter;
import com.humanfactor.emf.upgrade.ValidationPolicy;
import com.humanfactor.emf.upgrade.VersionIdentifier;

/**
 * Takes a directory of models back to an older version: <b>exporting</b> copies into another directory
 * ({@code --output}), or <b>rolling back</b> the files in place (no {@code --output}). Each file's version is found
 * from its content, as an upgrade finds it, and it is taken back with the inverse steps of the application's
 * {@link DowngradeConfigurer}.
 * <p>
 * An export writes every file it could downgrade, values the older version cannot hold dropped and reported, and
 * copies the files already at or older than the version asked for as they are. A
 * rollback is all or nothing: every file is downgraded in memory first, and if any one fails, or would lose a value
 * without {@code --accept-loss}, nothing is written. A rollback needs {@code --backup}: each original is copied there
 * and checked before it is overwritten, with the manifest {@code RestoreCli} reads, so the rollback can be undone.
 */
public final class DowngradeCli {

	private static final Logger logger = LoggerFactory.getLogger(DowngradeCli.class);

	public static final int EXIT_OK = 0;
	public static final int EXIT_FAILURES = 1;
	public static final int EXIT_USAGE = 2;

	/** How many lost values a report lists per file before it summarises the rest. */
	private static final int LOSSES_SHOWN = 10;

	private DowngradeCli() {
	}

	/** Parsed arguments. */
	public static class Args {
		public String configurerClassName;
		public File inputDir;
		public File outputDir; // null -> roll back in place
		public String toVersion;
		public String extension; // null -> the configurer's
		public File backupDir; // required for a rollback that writes
		public boolean acceptLoss;
		public boolean dryRun;
		public boolean strict;

		/** Whether this run rolls back in place rather than exporting. */
		public boolean isRollback() {
			return outputDir == null;
		}
	}

	/** One file's outcome. */
	public static final class FileOutcome {
		/** The file's name. */
		public final String name;
		/** Its version before, or null if it could not be read. */
		public final String from;
		/** Its version after; null if it was not downgraded. */
		public final String to;
		/** The values the downgrade could not carry back. */
		public final List<ValueLoss> losses;
		/** Why it was not downgraded, or null. */
		public final String failure;
		/** Whether it was already at or older than the version asked for, so left as it is. */
		public final boolean unchanged;

		FileOutcome(String name, String from, String to, List<ValueLoss> losses, String failure, boolean unchanged) {
			this.name = name;
			this.from = from;
			this.to = to;
			this.losses = losses;
			this.failure = failure;
			this.unchanged = unchanged;
		}
	}

	/** A run's outcome: each file's, whether anything was written, and the exit code. */
	public static final class Result {
		public final List<FileOutcome> files;
		public final boolean written;
		public final int exitCode;

		Result(List<FileOutcome> files, boolean written, int exitCode) {
			this.files = files;
			this.written = written;
			this.exitCode = exitCode;
		}
	}

	public static void main(String[] args) {
		System.exit(execute(args, System.out, System.err));
	}

	/** As {@link #execute(String[], PrintStream, PrintStream)}, reporting and erring to {@code out}. */
	public static int execute(String[] argv, PrintStream out) {
		return execute(argv, out, out);
	}

	/** Parses {@code argv} and runs, printing to {@code out} and {@code err}; returns the exit code. */
	public static int execute(String[] argv, PrintStream out, PrintStream err) {
		Args parsed;
		try {
			parsed = parse(argv);
		} catch (HelpRequested e) {
			printUsage(out);
			return EXIT_OK;
		} catch (IllegalArgumentException e) {
			err.println("error: " + e.getMessage());
			err.println();
			printUsage(err);
			return EXIT_USAGE;
		}
		return run(parsed, out, err).exitCode;
	}

	/** Runs a parsed invocation. Never throws for an expected error: it is reported and reflected in the exit code. */
	public static Result run(Args args, PrintStream out, PrintStream err) {
		DowngradeConfigurer configurer;
		ModelDowngrader downgrader;
		UpgradingURIConverter converter;
		VersionIdentifier to;
		try {
			configurer = loadConfigurer(args.configurerClassName);
			converter = configurer.createConverter(args.strict ? ValidationPolicy.STRICT : ValidationPolicy.WARN);
			IModelUpgrader upgrader = converter.getModelUpgrader();
			if (!(upgrader instanceof EModelEvolutionModelUpgrader evolutionUpgrader)) {
				throw new IllegalArgumentException("the configurer's converter has no EModel evolution upgrader");
			}
			InverseSteps steps = new InverseSteps();
			configurer.registerInverseSteps(steps);
			downgrader = new ModelDowngrader(evolutionUpgrader, steps);
			to = ModelDowngrader.version(args.toVersion);
		} catch (Exception e) {
			err.println("error: could not set up the downgrade: " + rootCauseMessage(e));
			logger.error("Could not set up the downgrade", e);
			return new Result(List.of(), false, EXIT_USAGE);
		}
		String extension = args.extension != null ? args.extension : configurer.getFileExtension();
		List<File> files;
		try {
			files = listFiles(args.inputDir, extension);
		} catch (IOException e) {
			err.println("error: " + e.getMessage());
			return new Result(List.of(), false, EXIT_USAGE);
		}

		DowngradeMode mode = args.isRollback() ? DowngradeMode.ROLLBACK : DowngradeMode.EXPORT;
		List<FileOutcome> outcomes = new ArrayList<FileOutcome>();
		Map<File, byte[]> downgraded = new LinkedHashMap<File, byte[]>();
		for (File file : files) {
			outcomes.add(downgradeOne(file, to, converter, downgrader, downgraded));
		}

		boolean anyFailure = false;
		boolean anyLoss = false;
		for (FileOutcome outcome : outcomes) {
			anyFailure |= outcome.failure != null;
			anyLoss |= !outcome.losses.isEmpty();
		}
		out.println((mode == DowngradeMode.ROLLBACK ? "Rollback" : "Export") + " to " + to + ": " + files.size()
				+ " file(s) in " + args.inputDir);
		for (FileOutcome outcome : outcomes) {
			print(outcome, out);
		}

		boolean refused = false;
		if (mode == DowngradeMode.ROLLBACK) {
			if (anyFailure) {
				out.println("Nothing was written: a rollback is all or nothing, and some files could not be taken back.");
				refused = true;
			} else if (anyLoss && !args.acceptLoss) {
				out.println("Nothing was written: the rollback would lose the values above. Carry them in the inverse"
						+ " steps, export instead (--output), or accept the loss (--accept-loss).");
				refused = true;
			}
		}
		if (args.dryRun) {
			out.println("(dry run: nothing was written)");
			return new Result(outcomes, false, anyFailure || refused ? EXIT_FAILURES : EXIT_OK);
		}
		if (refused) {
			return new Result(outcomes, false, EXIT_FAILURES);
		}
		try {
			if (mode == DowngradeMode.ROLLBACK) {
				writeRollback(downgraded, args.backupDir);
			} else {
				Files.createDirectories(args.outputDir.toPath());
				for (Map.Entry<File, byte[]> entry : downgraded.entrySet()) {
					writeAtomically(entry.getValue(), new File(args.outputDir, entry.getKey().getName()));
				}
				// A file already at or older than the version asked for goes into the export as it is.
				for (FileOutcome outcome : outcomes) {
					if (outcome.unchanged) {
						File file = new File(args.inputDir, outcome.name);
						writeAtomically(Files.readAllBytes(file.toPath()), new File(args.outputDir, outcome.name));
					}
				}
			}
		} catch (IOException e) {
			err.println("error: writing failed: " + rootCauseMessage(e));
			logger.error("Writing the downgraded files failed", e);
			return new Result(outcomes, false, EXIT_FAILURES);
		}
		out.println("Wrote " + downgraded.size() + " file(s)"
				+ (mode == DowngradeMode.ROLLBACK ? " in place; originals backed up in " + args.backupDir
						: " to " + args.outputDir)
				+ ".");
		return new Result(outcomes, !downgraded.isEmpty(), anyFailure ? EXIT_FAILURES : EXIT_OK);
	}

	/** Downgrades one file in memory, in export mode so that every loss is measured; the caller decides. */
	private static FileOutcome downgradeOne(File file, VersionIdentifier to, UpgradingURIConverter converter,
			ModelDowngrader downgrader, Map<File, byte[]> downgraded) {
		String name = file.getName();
		String from = null;
		try {
			URI uri = URI.createFileURI(file.getAbsolutePath());
			Object contentType = converter.contentDescription(uri, null).get(ContentHandler.CONTENT_TYPE_PROPERTY);
			EModel source = downgrader.findEModel(contentType instanceof String text ? text : null);
			if (source == null) {
				// No content handler knows the file: go by the namespace of its model's root element.
				contentType = rootNamespace(file);
				source = downgrader.findEModel((String) contentType);
			}
			if (source == null) {
				return new FileOutcome(name, null, null, List.of(), "not a version of this evolution"
						+ (contentType != null ? " (content type " + contentType + ")" : ""), false);
			}
			from = source.getVersionId().toString();
			if (!source.getVersionId().isGreaterThan(to)) {
				return new FileOutcome(name, from, null, List.of(), null, true);
			}
			DowngradePlan plan = downgrader.plan(source, to);
			DowngradeResult result;
			try (InputStream in = Files.newInputStream(file.toPath())) {
				result = downgrader.downgrade(in, uri, source, plan.getTo(), DowngradeMode.EXPORT, new BasicMonitor());
			}
			downgraded.put(file, result.getBytes());
			return new FileOutcome(name, from, plan.getTo().getVersionId().toString(), result.getLosses(), null, false);
		} catch (Exception e) {
			logger.warn("Could not downgrade " + name, e);
			return new FileOutcome(name, from, null, List.of(), rootCauseMessage(e), false);
		}
	}

	/**
	 * The namespace of the model's root element in {@code file}: the document element's, or for an {@code xmi:XMI}
	 * wrapper its first child's. It reads no DTD and resolves no entity. Null if there is none.
	 */
	static String rootNamespace(File file) throws IOException {
		javax.xml.stream.XMLInputFactory factory = javax.xml.stream.XMLInputFactory.newFactory();
		factory.setProperty(javax.xml.stream.XMLInputFactory.SUPPORT_DTD, false);
		factory.setProperty(javax.xml.stream.XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
		factory.setProperty(javax.xml.stream.XMLInputFactory.IS_NAMESPACE_AWARE, true);
		try (InputStream in = Files.newInputStream(file.toPath())) {
			javax.xml.stream.XMLStreamReader reader = factory.createXMLStreamReader(in);
			try {
				while (reader.hasNext()) {
					if (reader.next() == javax.xml.stream.XMLStreamConstants.START_ELEMENT) {
						String namespace = reader.getNamespaceURI();
						if (!"http://www.omg.org/XMI".equals(namespace)) {
							return namespace;
						}
					}
				}
			} finally {
				reader.close();
			}
		} catch (javax.xml.stream.XMLStreamException e) {
			throw new IOException("not readable as XML: " + e.getMessage(), e);
		}
		return null;
	}

	private static void print(FileOutcome outcome, PrintStream out) {
		if (outcome.failure != null) {
			out.println("  FAILED     " + outcome.name + (outcome.from != null ? " (" + outcome.from + ")" : "") + ": "
					+ outcome.failure);
		} else if (outcome.unchanged) {
			out.println("  unchanged  " + outcome.name + ": already at " + outcome.from);
		} else if (outcome.losses.isEmpty()) {
			out.println("  ok         " + outcome.name + ": " + outcome.from + " -> " + outcome.to + ", nothing lost");
		} else {
			out.println("  LOSES      " + outcome.name + ": " + outcome.from + " -> " + outcome.to + ", "
					+ outcome.losses.size() + " value(s) lost:");
			for (int i = 0; i < Math.min(LOSSES_SHOWN, outcome.losses.size()); i++) {
				out.println("               " + outcome.losses.get(i));
			}
			if (outcome.losses.size() > LOSSES_SHOWN) {
				out.println("               ... and " + (outcome.losses.size() - LOSSES_SHOWN) + " more");
			}
		}
	}

	/** Backs every original up and checks the copy, writes the manifest, then overwrites the originals. */
	private static void writeRollback(Map<File, byte[]> downgraded, File backupDir) throws IOException {
		if (downgraded.isEmpty()) {
			return;
		}
		Files.createDirectories(backupDir.toPath());
		Map<String, String> hashes = new LinkedHashMap<String, String>();
		for (File file : downgraded.keySet()) {
			File backup = new File(backupDir, file.getName());
			Files.copy(file.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING,
					StandardCopyOption.COPY_ATTRIBUTES);
			String original = BackupManifest.sha256(file.toPath());
			if (!original.equals(BackupManifest.sha256(backup.toPath()))) {
				throw new IOException("the backup of " + file.getName() + " does not match the original");
			}
			hashes.put(file.getName(), original);
		}
		BackupManifest.write(backupDir.toPath(), hashes);
		for (Map.Entry<File, byte[]> entry : downgraded.entrySet()) {
			writeAtomically(entry.getValue(), entry.getKey());
		}
	}

	/** Writes {@code bytes} to a temporary file beside {@code target}, then moves it onto {@code target}. */
	private static void writeAtomically(byte[] bytes, File target) throws IOException {
		File temp = File.createTempFile(target.getName() + ".", ".tmp", target.getAbsoluteFile().getParentFile());
		try {
			Files.copy(new ByteArrayInputStream(bytes), temp.toPath(), StandardCopyOption.REPLACE_EXISTING);
			try {
				Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE,
						StandardCopyOption.REPLACE_EXISTING);
			} catch (AtomicMoveNotSupportedException e) {
				Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
			}
		} finally {
			Files.deleteIfExists(temp.toPath());
		}
	}

	private static List<File> listFiles(File dir, String extension) throws IOException {
		if (dir == null || !dir.isDirectory()) {
			throw new IOException("input is not a directory: " + dir);
		}
		String suffix = "." + extension;
		List<File> files = new ArrayList<File>();
		File[] listing = dir.listFiles();
		if (listing != null) {
			for (File file : listing) {
				if (file.isFile() && file.getName().endsWith(suffix)) {
					files.add(file);
				}
			}
		}
		files.sort((a, b) -> a.getName().compareTo(b.getName()));
		return files;
	}

	static DowngradeConfigurer loadConfigurer(String className) throws Exception {
		Class<?> type = Class.forName(className, true, Thread.currentThread().getContextClassLoader() != null
				? Thread.currentThread().getContextClassLoader()
				: DowngradeCli.class.getClassLoader());
		if (!DowngradeConfigurer.class.isAssignableFrom(type)) {
			throw new IllegalArgumentException(className + " does not implement " + DowngradeConfigurer.class.getName()
					+ ": a downgrade needs the application's inverse steps");
		}
		return (DowngradeConfigurer) type.getDeclaredConstructor().newInstance();
	}

	/** Thrown by {@link #parse} for {@code --help}. */
	static final class HelpRequested extends IllegalArgumentException {
		private static final long serialVersionUID = 1L;
	}

	/** Parses {@code argv}; throws {@link IllegalArgumentException} for a usage error. */
	public static Args parse(String[] argv) {
		Args args = new Args();
		for (int i = 0; i < argv.length; i++) {
			String arg = argv[i];
			switch (arg) {
			case "--configurer" -> args.configurerClassName = value(argv, ++i, arg);
			case "--input" -> args.inputDir = new File(value(argv, ++i, arg));
			case "--output" -> args.outputDir = new File(value(argv, ++i, arg));
			case "--to" -> args.toVersion = value(argv, ++i, arg);
			case "--ext" -> args.extension = value(argv, ++i, arg);
			case "--backup" -> args.backupDir = new File(value(argv, ++i, arg));
			case "--accept-loss" -> args.acceptLoss = true;
			case "--dry-run" -> args.dryRun = true;
			case "--strict" -> args.strict = true;
			case "--help", "-h" -> throw new HelpRequested();
			default -> throw new IllegalArgumentException("unknown option: " + arg);
			}
		}
		if (args.configurerClassName == null) {
			throw new IllegalArgumentException("--configurer is required");
		}
		if (args.inputDir == null) {
			throw new IllegalArgumentException("--input is required");
		}
		if (args.toVersion == null) {
			throw new IllegalArgumentException("--to is required: the version to go back to");
		}
		if (args.isRollback() && args.backupDir == null && !args.dryRun) {
			throw new IllegalArgumentException(
					"a rollback (no --output) rewrites the files in place, so it needs --backup <dir>");
		}
		return args;
	}

	private static String value(String[] argv, int index, String option) {
		if (index >= argv.length) {
			throw new IllegalArgumentException(option + " requires a value");
		}
		return argv[index];
	}

	static void printUsage(PrintStream out) {
		out.println("Usage: DowngradeCli --configurer <FQN> --input <dir> --to <version>");
		out.println("                    [--output <dir> | --backup <dir>] [--accept-loss] [--dry-run] [--ext <ext>]");
		out.println();
		out.println("  --configurer   a DowngradeConfigurer the application provides (its inverse steps)");
		out.println("  --input        directory of models to take back");
		out.println("  --to           the version to take them back to");
		out.println("  --output       export: write copies here, leaving the originals as they are");
		out.println("  --backup       rollback (no --output): back each original up here, checked, before it is");
		out.println("                 overwritten; undo with RestoreCli --backup <dir> --output <input dir>");
		out.println("  --accept-loss  let a rollback go ahead when it loses values (an export always does)");
		out.println("  --dry-run      take every file back in memory and report, writing nothing");
		out.println("  --ext          file extension to match (default: the configurer's)");
		out.println("  --strict       fail a file whose downgraded model does not validate");
		out.println();
		out.println("A rollback is all or nothing: if any file fails, or would lose a value without --accept-loss,");
		out.println("nothing is written.");
	}

	private static String rootCauseMessage(Throwable t) {
		Throwable cause = t;
		while (cause.getCause() != null && cause.getCause() != cause) {
			cause = cause.getCause();
		}
		String message = cause.getMessage();
		return cause.getClass().getSimpleName() + (message != null ? ": " + message : "");
	}
}
