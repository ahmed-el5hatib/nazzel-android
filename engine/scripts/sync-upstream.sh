#!/usr/bin/env bash
# Point this repository at a different upstream youtubedl-android version.
#
#   ./scripts/sync-upstream.sh 0.19.0
#
# It rewrites the version where it is written down and prints the entry list of the new AAR, so
# the one-file difference (libpython.zip.so) can be checked by eye.
set -euo pipefail
VERSION="${1:?usage: sync-upstream.sh <version>}"

sed -i.bak "s/^UPSTREAM_VERSION=.*/UPSTREAM_VERSION=${VERSION}/" scripts/repack-aar.sh
sed -i.bak "s/youtubedl-android 0\.[0-9.]*/youtubedl-android ${VERSION}/g" README.md
rm -f scripts/repack-aar.sh.bak README.md.bak

URL="https://repo1.maven.org/maven2/io/github/junkfood02/youtubedl-android/library/${VERSION}/library-${VERSION}.aar"
echo "fetching ${URL}"
curl -fsSL "${URL}" -o /tmp/upstream.aar
unzip -l /tmp/upstream.aar | grep -E 'libpython|classes.jar' || true
echo "pinned ${VERSION}: now rebuild the bundles and repack."
