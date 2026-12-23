<img src="docs/branding/cambium-wordmark.svg" alt="Cambium" width="360">

# Cambium

**Your EMF models grow; your data keeps up.**

Cambium evolves EMF models across Ecore versions and carries the persisted data with them: as a
model's schema changes, old instances are migrated up to the current version — on load, at build time,
or in bulk — so data written against yesterday's schema keeps opening today. A dependency-free engine
backs both a Maven toolchain and an Eclipse plug-in.

## Start here

| You want to… | Read |
|---|---|
| **Find your path** (start here — decision tree + paved journeys) | [**Golden Paths**](docs/GOLDEN-PATHS.md) |
| Get productive fast (goals, archetype, flow) | [Developer On-Ramp](docs/EModel-Developer-On-Ramp.md) |
| Learn the framework end to end | [Tutorial](docs/EModel-Tutorial.md) · [Live-Model Tutorial](docs/EModel-Live-Model-Tutorial.md) |
| Load & upgrade instances at runtime | [Runtime Integration — SE](docs/EModel-Runtime-Integration-SE-Tutorial.md) · [Eclipse](docs/EModel-Runtime-Integration-Eclipse-Tutorial.md) |
| Onboard an existing EMF model | [Brown-field Adoption](docs/EModel-Brownfield-Adoption-Tutorial.md) |
| Use the IDE tooling | [Eclipse Tooling](docs/EModel-Eclipse-Tooling.md) |
| Understand the design | [Framework Specification](docs/EModel-Framework-Specification.md) |
| Navigate the source (modules, layers) | [Architecture & Module Map](docs/EModel-Architecture.md) |
| Split the living model from legacy versions | [Living/Legacy Split Design](docs/EModel-Living-Legacy-Split-Design.md) |
| Learn the vocabulary (terms, object model) | [Glossary & Object Model](docs/EModel-Glossary.md) |
| Understand migration performance | [Migration Performance](docs/EModel-Migration-Performance.md) |
| Understand migration memory & leaks | [Migration Memory & Leaks](docs/EModel-Migration-Memory.md) |
| Align Java / EMF / OSGi / Tycho versions per Eclipse release | [Eclipse Version Alignment](docs/EMF-Eclipse-Version-Alignment.md) |

Brand assets and guidelines: [`docs/branding/`](docs/branding/README.md).

All of this, with every module's README, is also a searchable site:
**[sdybiec.github.io/Cambium](https://sdybiec.github.io/Cambium/)**.

## Build

**Requires JDK 17 or newer.** The whole reactor compiles with `maven.compiler.release=17`, so Maven
must run under a JDK ≥ 17 — check with `mvn -version` (the *Java version* line, not just `java
-version`). If it reports an older JDK, point `JAVA_HOME` at a 17+ install; otherwise the build fails
fast with an enforcer message (or, without it, the opaque `error: release version 17 not supported`).

```bash
mvn clean install                 # Central-only core reactor
mvn -Peclipse-ui install          # + the Eclipse tooling plug-in
mvn -Pemf-compare install         # + the EMF Compare rename detector (needs the p2 mirror)
```

The reactor is a CI-friendly `${revision}` version with a single source of truth — the
`release.version` property (root + releng poms). Dev builds are `${release.version}-SNAPSHOT`; the
`release` profile drops the `-SNAPSHOT`. **Bump every place the number lives (the property + the two
Tycho feature versions) with one cross-platform Maven command** (Windows too), then cut the release:

```bash
mvn -N -Pbump -Dnewversion=1.2.0 validate       # updates release.version + both feature.xml versions
#   then CHANGELOG.md: [Unreleased] -> [1.2.0] — <date>, a fresh [Unreleased], fix the compare links
java tools/ReleaseGate.java --tag v1.2.0        # prove every surface agrees, the changelog included
git commit -am "Release 1.2.0" && git tag -a v1.2.0 -m "Cambium 1.2.0"
mvn -Peclipse-ui -Prelease install             # release the framework + tooling bundles (…:1.2.0)
mvn -Prelease -f releng/pom.xml clean verify   # build the p2 site against those release bundles
```

This block builds a release locally; it does not publish one. A real release is cut by the **Cut a release**
workflow from the merged release commit, tag included: see [`RELEASING.md`](RELEASING.md). **Do not push the
local tag** — `git push origin v1.2.0` publishes to GitHub Packages and cannot be taken back. The gate is
[`RELEASING.md`](RELEASING.md)'s step 4 rather than an extra: the bump writes what it knows about, the gate is what knows whether that was
everything, and `v` is not optional because every `CHANGELOG.md` compare link is built as
`compare/vA...vB` and the workflow fires on `v*`.

`-Drelease.version=1.2.3` overrides the number for a one-off build without editing the poms. See
[`releng/README.md`](releng/README.md) for the full release flow.

> **Cambium** is the product name; the Maven artifacts and the `emodel:` goal prefix keep the
> `com.humanfactor.emf.emodel` library identity — brand on top, library underneath.

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md) — build requirements, the metamodel-regeneration workflow,
where authoring logic lives, and documentation expectations.
