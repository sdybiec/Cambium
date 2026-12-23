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

You merge the release pull request and start one workflow. (Once [releasing on
merge](#releasing-when-the-release-pull-request-merges) is on, the merge starts it.) Everything after that is
**Cut a release** (`.github/workflows/cut-release.yml`).

1. **Green main.** `mvn clean verify` passes (including `examples/`).
2. **Set the version, if it changes.** `main` already builds the next patch, so a fixes-only release needs
   nothing here. Otherwise `mvn -N -Pbump -Dnewversion=X.Y.Z validate`, which updates every place the version is
   stated. Pick the number per semver (see the policy): breaking API → MAJOR, additions → MINOR, fixes → PATCH.
3. **Update the changelog.** In `CHANGELOG.md`, rename `[Unreleased]` to `[X.Y.Z] — <date>`, add a fresh
   empty `[Unreleased]`, and fix the compare/tag links at the bottom. The section becomes the GitHub release's
   notes, its relative links made absolute, so write it for that reader.
4. **Prove every surface agrees.** `java tools/ReleaseGate.java --tag vX.Y.Z` — it checks every place that
   states the version, the changelog section and links you just edited, and that the tag names this commit's
   `release.version`. It needs only a JDK (no Python, no install), runs on every CI build as well, and
   `--self-test` injects each drift it claims to catch. **Do not skip it on the grounds that step 2 reported
   success:** the bump writes what it knows about, and the gate is what knows whether that was everything.
5. **Merge the release commit.** Commit it as `Release X.Y.Z` on a branch, open a pull request, and merge it
   once CI is green. Do not create the tag or the GitHub release: the workflow does.
6. **Run the workflow.** Actions → **Cut a release** → Run workflow, on `main`, with **publish** ticked (or
   `gh workflow run cut-release.yml --ref main -f publish=true`). It:
   1. runs the gate, and refuses unless it is on `main`, the changelog section is dated, and the tag is new;
   2. builds and tests the release commit in full, because CI does not build a commit that changes only
      `CHANGELOG.md`;
   3. creates the annotated tag `vX.Y.Z` on that commit;
   4. publishes to [GitHub Packages](#publishing-to-github-packages) and [Maven
      Central](#publish-to-maven-central), with no click in the Central Portal;
   5. publishes the GitHub release, with the notes and [the p2 update site](#the-p2-update-site) attached.
7. **Back to development.** `mvn -N -Pbump -Dnewversion=X.Y.(Z+1) validate`, so `main` builds
   `X.Y.(Z+1)-SNAPSHOT` again; merge it in a pull request. Only after the tag exists: merged earlier, `main`
   would no longer be the release commit.

**Step 6.4 cannot be undone.** Nothing is published before the tag, and the tag is not created until the full
build has passed, but a version on Maven Central is permanent.

### Rehearse a release

Run **Cut a release** with **publish** unticked, on any branch. It runs the gate, the full build, the p2 build and
the Central bundle, signed with the real key, and publishes nothing: no tag, no upload, no release. The notes are
in the run's summary, and the p2 site is among its artifacts. Between releases, when the changelog has no section
for the version yet, it uses `[Unreleased]` for the notes. Rehearse whenever the release process itself has changed.

### Releasing when the release pull request merges

Set the repository variable **`RELEASE_ON_MERGE`** to `true` (Settings → Secrets and variables → Actions →
Variables), and step 5 starts step 6: a push to `main` that changes `CHANGELOG.md` is a release when the file has a
dated section for `release.version` and that version has no tag. Any other push does nothing. It is off until a
release has gone through by hand. **Once it is on, merging a dated section publishes it permanently.** Unset the
variable to turn it off.

### If a release stops half way

Open the run and choose **Re-run failed jobs**. The jobs that publish ask each registry what it already has and
publish only the rest, and the tag step accepts its own tag. If the run can no longer be repeated, or the fix has to
come from a newer commit:

- **GitHub Packages:** run **Release to GitHub Packages** on the tag.
- **Maven Central:** run **Publish to Maven Central** on the tag, with *auto_publish* ticked.
- **The GitHub release:** draft it on the existing tag, with the changelog section as its notes.

### The p2 update site

The release carries the Eclipse update site as `cambium-p2-X.Y.Z.zip`. In Eclipse: **Help → Install New Software →
Add → Archive**, and choose the zip. If its build failed, the release goes out without it and the run says so. Build
it by hand, with JDK 25 and the `MAVEN_OPTS` in `cut-release.yml`, and attach it to the release:

```sh
git checkout vX.Y.Z
mvn -Prelease -Peclipse-ui install -DskipTests
mvn -Prelease -f releng/pom.xml clean verify
tools/release/p2-zip.sh X.Y.Z cambium-p2-X.Y.Z.zip
```

### A tag on the wrong commit

This can happen only when a tag or a GitHub release is made by hand; **Cut a release** tags the commit it checked.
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
3. Merge the release commit, if it is not merged yet, and run **Cut a release** as in step 6.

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

### Publishing a tag by hand

**Cut a release** does this for you. Run the workflow yourself only to finish a release that stopped half way.

1. The release's tag must exist, on its release commit. The tag's commit must contain the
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

**Publish (CI).** **Cut a release** runs the **“Release to GitHub Packages”** workflow
(`.github/workflows/release.yml`). To run it alone, `workflow_dispatch` it on the release's tag, or push a `v*` tag. It deploys everything above as
a release (`-Prelease` drops `-SNAPSHOT`) using the built-in `GITHUB_TOKEN` (`packages: write`). GitHub
Packages rejects re-publishing an existing release version, so bump
(`mvn -N -Pbump -Dnewversion=X.Y.Z validate`) and commit before publishing anew; a run publishes only the
artifacts that are missing at the version, so a repeated run finishes a partial publish.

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
