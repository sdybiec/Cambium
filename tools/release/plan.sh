#!/usr/bin/env bash
# Decides what a run of .github/workflows/cut-release.yml is: "release", "rehearse" or "none". Writes mode, version
# and tag to $GITHUB_OUTPUT. Reads EVENT (the GitHub event), PUBLISH (the dispatch checkbox), GITHUB_REF and
# GITHUB_SHA. Run it from the repository root.
set -euo pipefail

VERSION=$(sed -n 's:.*<release\.version>\([^<]*\)</release\.version>.*:\1:p' pom.xml | head -1)
if ! [[ "$VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
  echo "::error::pom.xml's release.version is '$VERSION', not X.Y.Z."
  exit 1
fi
TAG="v$VERSION"
TAGGED=$(git ls-remote origin "refs/tags/$TAG" "refs/tags/$TAG^{}" | tail -1 | cut -f1)
DATED=false
if grep -qE "^## \[${VERSION//./\\.}\].*[0-9]{4}-[0-9]{2}-[0-9]{2}" CHANGELOG.md; then DATED=true; fi

decide() {
  {
    echo "mode=$1"
    echo "version=$VERSION"
    echo "tag=$TAG"
  } >> "$GITHUB_OUTPUT"
  echo "::notice::$2"
}

if [ "$EVENT" != "workflow_dispatch" ]; then
  # A push to main. Most change nothing here: work in progress under [Unreleased], or the bump after a release.
  if [ "$DATED" != "true" ]; then
    decide none "CHANGELOG.md has no dated [$VERSION] section, so this push is not a release."
    exit 0
  elif [ -n "$TAGGED" ] && [ "$TAGGED" != "$GITHUB_SHA" ]; then
    # On this very commit it is this run's own tag, and the run is being repeated to finish the release.
    decide none "$TAG already exists, so this push is not a release."
    exit 0
  fi
elif [ "$PUBLISH" != "true" ]; then
  # Between releases the changelog rightly has no section for the version, so rehearse without the release-day checks.
  if [ "$DATED" = "true" ]; then java tools/ReleaseGate.java --tag "$TAG"; else java tools/ReleaseGate.java; fi
  decide rehearse "Rehearsing $VERSION on $GITHUB_REF: nothing will be published."
  exit 0
fi

if [ "$GITHUB_REF" != "refs/heads/main" ]; then
  echo "::error::A release must run on main, not $GITHUB_REF. Untick publish to rehearse on a branch."
  exit 1
fi
if [ -n "$TAGGED" ] && [ "$TAGGED" != "$GITHUB_SHA" ]; then
  echo "::error::$TAG already exists, on $TAGGED. A version is released once. To finish a release that stopped half way, re-run its failed jobs, or run the publishing workflows on the tag (RELEASING.md, \"If a release stops half way\")."
  exit 1
fi
java tools/ReleaseGate.java --tag "$TAG"
if [ "$DATED" != "true" ]; then
  echo "::error::CHANGELOG.md's [$VERSION] section has no date, so this is not the release commit."
  exit 1
fi
decide release "Releasing $VERSION from $GITHUB_SHA."
