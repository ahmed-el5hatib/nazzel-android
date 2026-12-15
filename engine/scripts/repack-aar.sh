#!/usr/bin/env bash
# Put our Python bundle into the upstream AAR. One file per ABI changes; nothing else does.
#
#   ./scripts/repack-aar.sh <bundle-arm64> <bundle-armv7|-> <out-aar>
#
# Pass "-" for armv7 to keep upstream's own 32-bit bundle. That is the honest choice
# while there is no 32-bit curl_cffi wheel: 64-bit phones get impersonation, 32-bit
# phones keep exactly what they have today.
set -euo pipefail
UPSTREAM_VERSION=0.18.1
ARM64="${1:?arm64 bundle}"; ARM32="${2:?armv7 bundle}"; OUT="${3:?out aar}"

URL="https://repo1.maven.org/maven2/io/github/junkfood02/youtubedl-android/library/${UPSTREAM_VERSION}/library-${UPSTREAM_VERSION}.aar"
WORK="$(mktemp -d)"
curl -fsSL "${URL}" -o "${WORK}/upstream.aar"
cd "${WORK}"
unzip -q upstream.aar -d aar

cp "${ARM64}" aar/jni/arm64-v8a/libpython.zip.so
if [ "${ARM32}" = "-" ]; then
  echo "keeping upstream armeabi-v7a bundle"
else
  cp "${ARM32}" aar/jni/armeabi-v7a/libpython.zip.so
fi

cd aar
zip -q -X -r "${OUT}" .
cd - > /dev/null
echo "wrote ${OUT}"
unzip -l "${OUT}" | grep -E 'libpython|classes.jar' || true
