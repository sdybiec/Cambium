#!/usr/bin/env bash
# Prints the GitHub release notes for a version: its CHANGELOG.md section, or [Unreleased] when it has none yet (a
# rehearsal). Relative links are made absolute, at the version's tag, because a release page has no repository
# directory to resolve them against. Usage, from the repository root: notes.sh X.Y.Z
set -euo pipefail

VERSION="$1"
SECTION="$VERSION"
if ! grep -qF "## [$VERSION]" CHANGELOG.md; then SECTION="Unreleased"; fi

awk -v heading="## [$SECTION]" '
  index($0, heading) == 1 { inside = 1; next }
  inside && (/^## \[/ || /^\[[^]]+\]: /) { exit }
  inside && (started || NF) { started = 1; print }
' CHANGELOG.md |
  BASE="https://github.com/${GITHUB_REPOSITORY:-sdybiec/Cambium}/blob/v$VERSION/" \
  perl -pe 's{\]\((?![a-z][a-z0-9+.-]*:|#)(?:\./)?([^)\s]+)\)}{]($ENV{BASE}$1)}g'
