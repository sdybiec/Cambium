package com.humanfactor.emf.tools.maven;

import java.io.PrintStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Path;

/**
 * The {@code write-manifest} goal's entry point, run in a forked JVM whose classpath is the model
 * project's: {@code WriteManifestMain <facade-FQN> <output>}. It takes the evolution from the
 * model's {@code <Model>Upgrade} facade and hands it to Sapwood for Java's
 * {@code dev.sapwood.protocol.EvolutionManifest.write}. Both are on the project's classpath, so
 * they are found reflectively: this class depends on neither, nor on Maven.
 *
 * <p>The goal forks because Cambium's standalone project map finds model bundles by reading
 * {@code java.class.path}, which inside Maven is Maven's own.
 */
public final class WriteManifestMain {

	/** Sapwood for Java's manifest writer. */
	static final String WRITER_CLASS = "dev.sapwood.protocol.EvolutionManifest";

	public static final int EXIT_OK = 0;
	public static final int EXIT_ERROR = 1;
	public static final int EXIT_USAGE = 2;

	private WriteManifestMain() {
	}

	public static void main(String[] args) {
		System.exit(execute(args, Thread.currentThread().getContextClassLoader(), System.err));
	}

	/** Writes the manifest and returns the exit code, without exiting. */
	static int execute(String[] args, ClassLoader loader, PrintStream err) {
		if (args.length != 2) {
			err.println("usage: WriteManifestMain <Model>Upgrade-FQN <output.evolution.json>");
			return EXIT_USAGE;
		}
		String facadeFqn = args[0];
		Path output = Path.of(args[1]);
		try {
			Class<?> facade;
			try {
				facade = Class.forName(facadeFqn, true, loader);
			} catch (ClassNotFoundException e) {
				err.println("could not find the facade " + facadeFqn + " on the project's classpath; build the project first");
				return EXIT_ERROR;
			}
			Object evolution = evolution(facade);
			if (evolution == null) {
				err.println("the facade " + facadeFqn + " has neither a static evolution() nor, "
						+ "with a no-argument constructor, getEvolution()");
				return EXIT_ERROR;
			}
			Class<?> writer;
			try {
				writer = Class.forName(WRITER_CLASS, true, loader);
			} catch (ClassNotFoundException e) {
				err.println("could not find " + WRITER_CLASS + " on the project's classpath; "
						+ "add a dependency on com.humanfactor.sapwood:sapwood-java");
				return EXIT_ERROR;
			}
			Method write = null;
			for (Method method : writer.getMethods()) {
				if (method.getName().equals("write") && Modifier.isStatic(method.getModifiers())
						&& method.getParameterCount() == 2 && method.getParameterTypes()[1] == Path.class
						&& method.getParameterTypes()[0].isInstance(evolution)) {
					write = method;
				}
			}
			if (write == null) {
				err.println(WRITER_CLASS + " has no write(EModelEvolution, Path); "
						+ "the project's sapwood-java is older than this plugin expects");
				return EXIT_ERROR;
			}
			Path parent = output.toAbsolutePath().getParent();
			if (parent != null) {
				java.nio.file.Files.createDirectories(parent);
			}
			write.invoke(null, evolution, output);
			return EXIT_OK;
		} catch (InvocationTargetException e) {
			Throwable cause = e.getCause() != null ? e.getCause() : e;
			err.println("write-manifest failed: " + cause);
			cause.printStackTrace(err);
			return EXIT_ERROR;
		} catch (Exception e) {
			err.println("write-manifest failed: " + e);
			e.printStackTrace(err);
			return EXIT_ERROR;
		}
	}

	/** The facade's evolution: a static {@code evolution()}, or {@code getEvolution()} on a new instance; null if neither. */
	private static Object evolution(Class<?> facade) throws ReflectiveOperationException {
		try {
			Method method = facade.getMethod("evolution");
			if (Modifier.isStatic(method.getModifiers())) {
				return method.invoke(null);
			}
		} catch (NoSuchMethodException e) {
			// A hand-written facade: an instance's getEvolution(), below.
		}
		try {
			Object instance = facade.getConstructor().newInstance();
			return facade.getMethod("getEvolution").invoke(instance);
		} catch (NoSuchMethodException e) {
			return null;
		}
	}
}
