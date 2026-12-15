#!/usr/bin/env bash
# Put our Python bundle into the upstream AAR. One file per ABI changes; nothing else does.
#
#   ./scripts/repack-aar.sh <bundle-arm64> <bundle-armv7> <out-aar>
set -euo pipefail
UPSTREAM_VERSION=0.18.1
ARM64="${1:?arm64 bundle}"; ARM32="${2:?armv7 bundle}"; OUT="${3:?out aar}"

URL="https://repo1.maven.org/maven2/io/github/junkfood02/youtubedl-android/library/${UPSTREAM_VERSION}/library-${UPSTREAM_VERSION}.aar"
WORK="$(mktemp -d)"
curl -fsSL "${URL}" -o "${WORK}/upstream.aar"
cd "${WORK}"
unzip -q upstream.aar -d aar

cp "${ARM64}" aar/jni/arm64-v8a/libpython.zip.so
cp "${ARM32}" aar/jni/armeabi-v7a/libpython.zip.so

cd aar
zip -q -X -r "${OUT}" .
cd - > /dev/null
echo "wrote ${OUT}"
unzip -l "${OUT}" | grep -E 'libpython|classes.jar' || true
