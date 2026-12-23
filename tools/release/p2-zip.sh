#!/usr/bin/env bash
# Zips the p2 update site that releng/ built, after checking it holds this release: every Cambium feature at the
# version, and no -SNAPSHOT bundle. Usage, from the repository root: p2-zip.sh X.Y.Z OUTPUT.zip
set -euo pipefail

VERSION="$1"
OUTPUT="$PWD/$2"
SITE=releng/com.humanfactor.emf.emodel.repository/target/repository

for FEATURE in feature runtime.feature partitioning.feature; do
  if [ ! -f "$SITE/features/com.humanfactor.emf.emodel.${FEATURE}_$VERSION.jar" ]; then
    echo "::error::The update site has no com.humanfactor.emf.emodel.$FEATURE at $VERSION. It has:"
    ls "$SITE/features" || true
    exit 1
  fi
done
if ls "$SITE/plugins" | grep -i snapshot; then
  echo "::error::The update site holds -SNAPSHOT bundles; build it with -Prelease."
  exit 1
fi
rm -f "$OUTPUT"
(cd "$SITE" && zip -qr "$OUTPUT" .)
ls -l "$OUTPUT"
