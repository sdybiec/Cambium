package com.humanfactor.emf.tools.spec;

/**
 * The inputs for scaffolding a brand-new EModel project ({@link ProjectScaffold}) — the same
 * constants the Maven archetype collects. Fluent setters; all values are plain strings so the engine
 * stays JDK-only and UI-agnostic (the Eclipse New Project wizard and a headless caller populate the
 * same spec).
 */
public final class EModelProjectSpec {

	private String groupId = "com.example";
	private String artifactId = "my-model";
	private String basePackage = "com.example.mymodel";
	private String modelName = "MyModel";
	private String nsUriSegment; // null => the model name (green-field); the brown-field nsURI packageId otherwise
	private String initialVersion = "1.0.0";
	private String nsUriBase = "http://www.example.com";
	private String host = "www.example.com";
	private String modelFileBaseName = "model";
	private boolean generated = false;
	private boolean example = false;
	private boolean split = false;
	private PackagingStyle packaging = PackagingStyle.MAVEN;
	private String livingProjectName; // null => modelArtifactId; the preserved living project's name/bundle
	private String frameworkP2Repo; // null => the placeholder; the p2 site a Tycho .target resolves the framework from
	private String emodelVersion; // null => the tooling's own framework version (see getEmodelVersion)

	/**
	 * How the generated modules are packaged and built.
	 * <ul>
	 * <li>{@link #MAVEN} (default) — plain Java-SE Maven modules ({@code jar}/{@code bundle} via {@code
	 * maven-bundle-plugin}), resolving EMF from Maven Central.</li>
	 * <li>{@link #TYCHO} — PDE plug-in projects ({@code eclipse-plugin} packaging + a static {@code
	 * META-INF/MANIFEST.MF} + {@code build.properties}) built by a Tycho <em>Maven</em> reactor against a
	 * {@code .target} platform. See {@code TychoScaffold}.</li>
	 * <li>{@link #PDE} — <b>native</b> Eclipse PDE plug-in projects with <b>no {@code pom.xml}</b>: the
	 * canonical PDE layout ({@code src/} + {@code model/}), built by PDE's incremental builder in the IDE
	 * (or the Export wizard) against a self-contained {@code .target}. No Maven/Tycho. See {@code
	 * PdeScaffold}.</li>
	 * </ul>
	 */
	public enum PackagingStyle {
		MAVEN, TYCHO, PDE
	}

	public String getGroupId() {
		return groupId;
	}

	public EModelProjectSpec setGroupId(String groupId) {
		this.groupId = groupId;
		return this;
	}

	public String getArtifactId() {
		return artifactId;
	}

	public EModelProjectSpec setArtifactId(String artifactId) {
		this.artifactId = artifactId;
		return this;
	}

	public String getBasePackage() {
		return basePackage;
	}

	public EModelProjectSpec setBasePackage(String basePackage) {
		this.basePackage = basePackage;
		return this;
	}

	public String getModelName() {
		return modelName;
	}

	public EModelProjectSpec setModelName(String modelName) {
		this.modelName = modelName;
		return this;
	}

	/**
	 * The nsURI packageId segment the versioned corpus lives under ({@code <host>/<segment>/<version>/}). For a
	 * green-field model this equals the model name and is left {@code null}; a <b>brown-field</b> adopt records a
	 * segment that differs (e.g. {@code extlibrary} for model {@code EXTLibrary}) so the corpus is keyed off the
	 * nsURI, not the name — carrying it through a split keeps the living module's {@code NS_URI_SEGMENT}, without
	 * which a split's Lineage/read would look under {@code <host>/<modelName>/} and find no versions.
	 */
	public String getNsUriSegment() {
		return nsUriSegment;
	}

	public EModelProjectSpec setNsUriSegment(String nsUriSegment) {
		this.nsUriSegment = nsUriSegment;
		return this;
	}

	public String getInitialVersion() {
		return initialVersion;
	}

	public EModelProjectSpec setInitialVersion(String initialVersion) {
		this.initialVersion = initialVersion;
		return this;
	}

	public String getNsUriBase() {
		return nsUriBase;
	}

	public EModelProjectSpec setNsUriBase(String nsUriBase) {
		this.nsUriBase = nsUriBase;
		return this;
	}

	public String getHost() {
		return host;
	}

	public EModelProjectSpec setHost(String host) {
		this.host = host;
		return this;
	}

	/** The Ecore file base name, also the instance file extension by convention (e.g. {@code model}). */
	public String getModelFileBaseName() {
		return modelFileBaseName;
	}

	public EModelProjectSpec setModelFileBaseName(String modelFileBaseName) {
		this.modelFileBaseName = modelFileBaseName;
		return this;
	}

	/** Whether the initial version ships a genmodel (a generated model) or is dynamic ({@code .ecore}-only). */
	public boolean isGenerated() {
		return generated;
	}

	public EModelProjectSpec setGenerated(boolean generated) {
		this.generated = generated;
		return this;
	}

	/**
	 * Whether to pre-populate a small runnable example instead of the bare skeleton: a concrete
	 * {@code <Model>} containing {@code Item}s, a second version that adds {@code Item.quantity}, and the
	 * generated migrator for that step. The example is always a dynamic ({@code .ecore}-only) model, so
	 * it compiles as-is without codegen.
	 */
	public boolean isExample() {
		return example;
	}

	public EModelProjectSpec setExample(boolean example) {
		this.example = example;
		return this;
	}

	/**
	 * Whether to scaffold the Option B <b>living/legacy/migration</b> split: a three-module reactor whose
	 * {@code model/} module is the living tip, with sibling {@code legacy/} (frozen versions + their
	 * generated code) and {@code migration/} (copiers, migrators, the evolution builder) modules that
	 * {@code freeze-and-bump} populates going forward. A fresh split project starts with the living tip and
	 * empty legacy/migration modules. Off (default) keeps the single-project layout. See
	 * {@code docs/EModel-Living-Legacy-Split-Design.md}.
	 */
	public boolean isSplit() {
		return split;
	}

	public EModelProjectSpec setSplit(boolean split) {
		this.split = split;
		return this;
	}

	/** How the generated modules are packaged/built — {@link PackagingStyle#MAVEN} (default) or Tycho PDE. */
	public PackagingStyle getPackaging() {
		return packaging;
	}

	public EModelProjectSpec setPackaging(PackagingStyle packaging) {
		this.packaging = packaging != null ? packaging : PackagingStyle.MAVEN;
		return this;
	}

	/** Whether the generated modules are Tycho {@code eclipse-plugin} PDE projects (vs plain Maven). */
	public boolean isTycho() {
		return packaging == PackagingStyle.TYCHO;
	}

	/** Whether the generated modules are <b>native</b> (pom-less) Eclipse PDE plug-in projects. */
	public boolean isPde() {
		return packaging == PackagingStyle.PDE;
	}

	/**
	 * The project/OSGi bundle name of the <b>living</b> module the runtime scan aggregates the tip's
	 * packages from. In the standard split reactor this is the generated {@code <artifactId>-model} module;
	 * in a <em>preserve-original</em> split it is the untouched original project (whose name is set here so
	 * the migration builder and the living settings reference the real living bundle). Defaults to the
	 * {@code -model} module name when unset.
	 */
	public String getLivingProjectName() {
		return livingProjectName;
	}

	public EModelProjectSpec setLivingProjectName(String livingProjectName) {
		this.livingProjectName = livingProjectName;
		return this;
	}

	/** The documented placeholder a Tycho {@code .target} carries until the developer points it at their site. */
	public static final String FRAMEWORK_P2_REPO_PLACEHOLDER = "https://REPLACE-WITH-YOUR-HOST/emodel/p2";

	/**
	 * The p2 repository a Tycho {@code .target} resolves the <b>framework runtime bundles</b> from (the
	 * {@code com.humanfactor.emf.emodel.runtime.feature} the {@code releng/} build publishes). Defaults to
	 * {@link #FRAMEWORK_P2_REPO_PLACEHOLDER} — the generated {@code .target} is authored with it and the
	 * developer edits it to their published site (or a local {@code file:} URL of the releng repository
	 * output). Only used for a Tycho split. SLF4J stays an external Maven prerequisite (as {@code releng/}
	 * itself treats it), so it is not resolved from this site.
	 */
	public String getFrameworkP2Repo() {
		return frameworkP2Repo != null && !frameworkP2Repo.trim().isEmpty() ? frameworkP2Repo.trim()
				: FRAMEWORK_P2_REPO_PLACEHOLDER;
	}

	public EModelProjectSpec setFrameworkP2Repo(String frameworkP2Repo) {
		this.frameworkP2Repo = frameworkP2Repo;
		return this;
	}

	/**
	 * The framework version a scaffolded project depends on ({@code emodel}, the evolution builders, …).
	 * Defaults to <b>this tooling's own version</b> — so a generated project depends on the same framework
	 * release that produced it, rather than a stale hard-coded number. The version is read from the
	 * {@code emodel-tools-core} jar's Maven descriptor ({@code META-INF/maven/…/pom.properties}), which
	 * carries the real coordinate version ({@code 1.6.0-SNAPSHOT} in a dev build, {@code 1.6.0} released).
	 */
	public String getEmodelVersion() {
		return emodelVersion != null ? emodelVersion : TOOLING_VERSION;
	}

	public EModelProjectSpec setEmodelVersion(String emodelVersion) {
		this.emodelVersion = emodelVersion;
		return this;
	}

	/** This tooling's framework version, resolved once (see {@link #getEmodelVersion()}). */
	private static final String TOOLING_VERSION = detectToolingVersion();

	private static String detectToolingVersion() {
		// The Maven-filtered resource is present in BOTH the jar and target/classes, so it resolves whether
		// the bundle is loaded from its jar or from a workspace project's output folder (m2e self-hosting).
		String version = readVersionResource("/com/humanfactor/emf/tools/emodel-tooling.properties", "emodelVersion");
		if (isConcreteVersion(version)) {
			return version;
		}
		// The Maven coordinate descriptor — present only in the jar, but a reliable second source there.
		version = readVersionResource("/META-INF/maven/com.humanfactor.emf/emodel-tools-core/pom.properties", "version");
		if (isConcreteVersion(version)) {
			return version;
		}
		// Only reached when neither resource is present or filtered (e.g. running straight from raw .class
		// files with no resources); keep it in step with the reactor's release.version.
		return "2.3.1-SNAPSHOT";
	}

	private static String readVersionResource(String path, String key) {
		try (java.io.InputStream in = EModelProjectSpec.class.getResourceAsStream(path)) {
			if (in != null) {
				java.util.Properties props = new java.util.Properties();
				props.load(in);
				return props.getProperty(key);
			}
		} catch (java.io.IOException ignored) {
			// treated as absent
		}
		return null;
	}

	/** A resolved version — non-blank and not a still-unfiltered {@code ${...}} placeholder. */
	private static boolean isConcreteVersion(String version) {
		return version != null && !version.trim().isEmpty() && !version.contains("${");
	}

	/** The nsURI shared by every version, minus the version segment: {@code <nsUriBase>/<modelName>}. */
	public String nsUriVersionPrefix() {
		String base = nsUriBase.endsWith("/") ? nsUriBase.substring(0, nsUriBase.length() - 1) : nsUriBase;
		return base + "/" + modelName;
	}

	/** The initial version's nsURI: {@code <nsUriBase>/<modelName>/<initialVersion>}. */
	public String initialNsUri() {
		return nsUriVersionPrefix() + "/" + initialVersion;
	}
}
