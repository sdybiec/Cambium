# Releasing Cambium

The release process for both channels Cambium ships on: **Maven artifacts** (the runtime + tooling
jars) and the **p2 update site** (the Eclipse feature). Versioning and the compatibility contract are
defined in [`docs/EModel-Versioning-and-API-Policy.md`](docs/EModel-Versioning-and-API-Policy.md).

The version is a single source of truth (`release.version` in the root POM); every module is
`${revision}` and flatten-maven-plugin resolves it in the deployed POMs. Dev builds are
`X.Y.Z-SNAPSHOT`; the `release` profile drops the `-SNAPSHOT`.

## One-time prerequisites

- **JDK 17+** (the build enforces it).
- **For Maven Central**: the one-time setup in [Publish to Maven Central](#publish-to-maven-central) (a Central
  Portal account with the `com.humanfactor` namespace, a Portal user token, a GPG key, and four repository
  secrets). Credentials never go in the POM.
- **For a workstation deploy to GitHub Packages** (or a private Nexus/Artifactory, by overriding the
  `publish.*` properties): a `<server>` in `~/.m2/settings.xml` whose `<id>` matches `publish.releases.id`
  (default `github`).

## Cut a release

1. **Green main.** `mvn clean verify` passes (including `examples/`).
2. **Bump the version.** `mvn -N -Pbump -Dnewversion=X.Y.Z validate` — updates `release.version` in the
   root and releng POMs and the two Tycho targets in lockstep. Pick the number per semver (see the
   policy): breaking API → MAJOR, additions → MINOR, fixes → PATCH.
3. **Update the changelog.** In `CHANGELOG.md`, rename `[Unreleased]` to `[X.Y.Z] — <date>`, add a fresh
   empty `[Unreleased]`, and fix the compare/tag links at the bottom.
4. **Prove every surface agrees.** `java tools/ReleaseGate.java --tag vX.Y.Z` — it checks the five
   version surfaces the bump writes, the changelog section and links you just edited, and that the tag
   names this commit's `release.version`. It needs only a JDK (no Python, no install), runs on every CI
   build as well, and `--self-test` injects each drift it claims to catch. **Do not skip it on the
   grounds that step 2 reported success:** the bump writes what it knows about, and the gate is what
   knows whether that was everything.
5. **Merge the release commit.** Commit the changelog as `Release X.Y.Z` on a branch, open a pull request,
   and merge it once CI is green. **No tag exists yet, and none may until this is merged:** the tag must
   land on the commit that holds the dated `[X.Y.Z]` section.
6. **Create the GitHub release, which creates the tag.** On GitHub: Releases → Draft a new release, tag
   `vX.Y.Z` (new), and as the target pick **the release commit's SHA** (Recent commits), not `main`: a
   branch moves, and the tag is made from wherever it points when you publish. Paste the changelog section
   as the notes, in the Write tab, as raw Markdown, with links to `docs/` made absolute
   (`https://github.com/sdybiec/Cambium/blob/vX.Y.Z/docs/…`). Publishing it creates the tag.
   The `v` prefix is not optional — every compare link in `CHANGELOG.md` is built as `compare/vA...vB`
   and the release workflow fires on `v*`. The gate refuses a bare tag for that reason. (Locally, the same
   is `git tag -a vX.Y.Z -m "Cambium X.Y.Z" <release commit>` and pushing the tag.)
7. **Publish Maven artifacts.** The tag starts the **Release to GitHub Packages** workflow, which publishes it
   there ([below](#publishing-to-github-packages)). Then run **Publish to Maven Central** on the tag and click
   *Publish* in the Central Portal ([below](#publish-to-maven-central)). Both run the gate on the tag first,
   so a tag on the wrong commit publishes nothing ([below](#a-tag-on-the-wrong-commit)).
8. **Publish the p2 update site.** Build the Tycho releng module (`releng/`), which assembles the
   feature + update site under `releng/…/repository/target/repository`. Host that directory as the p2
   site (e.g. GitHub Pages or a static server) and record the URL in the release notes.
9. **Back to development.** `mvn -N -Pbump -Dnewversion=X.Y.(Z+1) validate`, and by hand
   `EModelProjectSpec`'s last-resort version, so `main` builds `X.Y.(Z+1)-SNAPSHOT` again; merge it in a
   pull request. Only after the tag exists: merged earlier, it would move `main` past the release commit.

### A tag on the wrong commit

GitHub creates a release's tag when the release is published, from its target. If the target was `main`
before the release commit was merged (as happened with 1.2.0), the tag names a commit whose changelog still
says `[Unreleased]`. The release workflows then stop at the gate, publish nothing, and say so:

```
The tag vX.Y.Z is on a commit whose CHANGELOG.md has no [X.Y.Z] section, so it is not the release commit.
```

To fix it:

1. Delete the GitHub release (its page → Delete). The tag stays.
2. Delete the tag: Releases → Tags → `vX.Y.Z` → Delete tag. GitHub offers this only once no release uses
   the tag; locally, `git push origin :refs/tags/vX.Y.Z`.
3. Merge the release commit, if it is not merged yet, and create the release again as in step 6, targeting
   its SHA.
4. Run **Publish to Maven Central** on the new tag. The GitHub Packages workflow runs on its own.

Nothing reached either registry while the tag was wrong, so there is nothing to withdraw.

## Publish to Maven Central

Cambium's groupId is `com.humanfactor.emf`, so Central publishes it under the **`com.humanfactor`** namespace,
the one ModelForge (`com.humanfactor.modelforge`) and Tessera (`com.humanfactor.emf:partitioning`) already publish
under. Publishing goes through the Central Portal (<https://central.sonatype.com>) with
`central-publishing-maven-plugin`, from the root POM's `central` profile, which adds javadoc jars and GPG
signatures. It publishes the same ten artifacts as GitHub Packages (listed
[below](#publishing-to-github-packages)), each with its sources and javadoc jars. Central versions are
**permanent**: a published version can never be changed or deleted.

### One-time setup

1. **Portal account and namespace.** Sign in at <https://central.sonatype.com>. The `com.humanfactor` namespace
   must show as verified under Publishing → Namespaces. It already is, for ModelForge and Tessera; on a new
   account, add it and verify it with the DNS **TXT** record the Portal shows, on `humanfactor.com`.
2. **Four repository secrets** in this repository (Settings → Secrets and variables → Actions, or `gh secret set
   NAME --repo sdybiec/Cambium`). Secrets are per repository, so ModelForge's are not visible here,
   but the same token and key can be used:
   - `CENTRAL_TOKEN_USERNAME` and `CENTRAL_TOKEN_PASSWORD`: a Portal user token (Account → *Generate User
     Token*), not the Portal login;
   - `GPG_PRIVATE_KEY`: the ASCII-armoured private signing key
     (`gpg --armor --export-secret-keys KEY_ID | gh secret set GPG_PRIVATE_KEY --repo sdybiec/Cambium`),
     whose public half is on a keyserver Central reads (`gpg --keyserver keyserver.ubuntu.com --send-keys KEY_ID`);
   - `GPG_PASSPHRASE`: its passphrase.

The workflow checks all four first and names any that are missing.

### Each release

1. Cut the release as above, through step 6: the release commit merged, and the GitHub release, and so the tag,
   created on it. The tag's commit must contain the
   `central` profile and `.github/workflows/central.yml`, so the first release Central can get is the first one
   tagged after they were added.
2. Run **Publish to Maven Central** on the release's **tag**: Actions → Publish to Maven Central → Run workflow,
   and under *Use workflow from* pick Tags → `vX.Y.Z` (or `gh workflow run central.yml --ref vX.Y.Z`). Leave the
   version blank: the tagged commit's `release.version` is the released version, and on a tag the workflow runs
   the release gate with `--tag`, so the tag, the POM and the changelog must agree. (Do not enter an older
   version on a newer commit: Central would keep newer code under it, permanently.) **1.0.0 is the exception:** its tag
   holds a workflow that sends GitHub's credentials instead of the Portal token, so it is published by running the
   workflow from `main` before the bump to 1.0.1, with the version blank. `main` then differs from the tag only in
   that workflow.
3. With *auto_publish* off (the default), the deployment is uploaded and validated, then waits: open
   <https://central.sonatype.com/publishing/deployments>, check *Cambium X.Y.Z*, and click **Publish**. With it
   on, it is published as soon as it validates.
4. It reaches `repo1.maven.org` within about 30 minutes, and search a little later. A re-run for a version
   already on Central skips instead of failing.

**Check the bundle without uploading**, with your own key:

```sh
MAVEN_GPG_PASSPHRASE=… mvn -Prelease,central -DskipTests -DskipUpload=true deploy \
    -pl emodel,emodel-partitioning,emodel-tools-core,emodel-maven-plugin,evolutionbuilder,evolutionbuilder.projectmap,projectmap,projectmap.standalone,emodel-archetype -am
```

It writes `target/central-publishing/central-bundle.zip`: for each artifact its POM, jar, sources and javadoc
jars, each signed (`.asc`) and checksummed. (The archetype has no Java API; its javadoc jar holds a README saying
so, which is what Central accepts for an archetype.)

**After the first Central release**, the install instructions can drop the GitHub Packages `<repository>` and
token: Central needs neither.

## Publishing to GitHub Packages

The EModel framework's Maven artifacts are also published to this repository's **GitHub Packages** registry,
so other projects depend on them instead of vendoring. This is independent of the Maven Central / p2 flow
above: it uses the `github-packages` profile (which retargets `distributionManagement` at
`https://maven.pkg.github.com/sdybiec/Cambium`) and **no GPG** — GitHub Packages does not
require signed artifacts. The framework's EMF runtime dependencies resolve from Maven Central.

**What is published** (all `com.humanfactor.emf:*`, at `release.version`): `emodel`, `emodel-partitioning`
(since 1.1.0), `emodel-tools-core`,
`emodel-maven-plugin`, `com.humanfactor.emf.emodel.evolutionbuilder`,
`com.humanfactor.emf.emodel.evolutionbuilder.projectmap`, `com.humanfactor.emf.util.projectmap`,
`com.humanfactor.emf.util.projectmap.standalone`, `emodel-archetype`, and the `emodel-parent` POM. The
test-fixture, harness, and `examples/` demo modules are **not** published. The EMF code generator is no
longer one of these modules: it is [ModelForge](https://github.com/sdybiec/ModelForge)
(`com.humanfactor.modelforge:modelforge-maven-plugin`), released from its own repository.

**Publish (CI).** Run the **“Release to GitHub Packages”** workflow (`.github/workflows/release.yml`):
`workflow_dispatch` it (optionally entering a version), or push a `v*` tag. It deploys everything above as
a release (`-Prelease` drops `-SNAPSHOT`) using the built-in `GITHUB_TOKEN` (`packages: write`). GitHub
Packages rejects re-publishing an existing release version, so bump
(`mvn -N -Pbump -Dnewversion=X.Y.Z validate`) and commit before publishing anew; a run for a version that is
already published (such as the tag push after a dispatch release) skips the deploy.

**Publish (local).** With a `<server id="github">` in `settings.xml` (username = your GitHub login,
password = a PAT with `write:packages`):

```sh
mvn -Prelease,github-packages -DskipTests deploy \
    -pl emodel,emodel-partitioning,emodel-tools-core,emodel-maven-plugin,evolutionbuilder,evolutionbuilder.projectmap,projectmap,projectmap.standalone,emodel-archetype -am
```

**Consume it (retire the vendored copies).** In the downstream project:

1. `settings.xml` — a token to read the registry (a PAT with `read:packages`; GitHub Packages requires
   auth even for reads):
   ```xml
   <server>
     <id>github-emodel</id>
     <username>YOUR_GITHUB_LOGIN</username>
     <password>${env.GITHUB_TOKEN}</password>
   </server>
   ```
2. `pom.xml` — point resolution at the registry. `<repository>` covers the runtime/tooling **jars**;
   `<pluginRepository>` covers the **Maven plugin** (`emodel-maven-plugin`). Add only the one(s) you need.
   The framework's EMF deps come from Central, and so does the code generator, ModelForge (from 1.0.4).
   ```xml
   <repositories>
     <repository>
       <id>github-emodel</id>
       <url>https://maven.pkg.github.com/sdybiec/Cambium</url>
     </repository>
   </repositories>
   <pluginRepositories>
     <pluginRepository>
       <id>github-emodel</id>
       <url>https://maven.pkg.github.com/sdybiec/Cambium</url>
     </pluginRepository>
   </pluginRepositories>
   ```
3. Depend on the framework and/or use a plugin at the current release — `release.version` in the root
   POM, which `java tools/ReleaseGate.java` prints — rather than a number written down here, which said
   `4.2.0` for three patch releases after that stopped being true. For example:
   `com.humanfactor.emf:emodel` as a dependency, or `com.humanfactor.emf:emodel-maven-plugin` as a
   `<plugin>`.

The `<repository>` / `<pluginRepository>` `<id>` must match the `settings.xml` `<server>` `<id>`.


## Notes

- **`central` is opt-in.** Javadoc generation and GPG signing run only under `-Pcentral`, so ordinary
  `build`/`test`/`install` and CI never sign or generate javadoc. Javadoc is lenient (doclint off) so
  the large generated-EMF sources can't block a release.
- **`distributionManagement`** in the root POM is inert except during a plain `deploy` (GitHub Packages, or what
  the `publish.*` properties point it at); the `central` profile does not use it.
- **Dry run.** See *Check the bundle without uploading* under [Publish to Maven Central](#publish-to-maven-central).
