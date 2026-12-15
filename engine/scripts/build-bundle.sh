#!/usr/bin/env bash
# Assemble libpython.zip.so from a Termux python build plus the curl_cffi wheel.
#
#   ./scripts/build-bundle.sh <arch> <debs-dir> <out-file>
#
# arch is aarch64 or arm. The Python interpreter in <debs-dir> was built by the workflow with
# TERMUX_PREFIX=/data/youtubedl-android/usr, which is the prefix the library expects at runtime.
set -euo pipefail
ARCH="${1:?arch}"; DEBS="${2:?debs dir}"; OUT="${3:?out file}"

CURL_CFFI_VERSION=0.17.1
PREFIX=/data/youtubedl-android/usr
ROOT="$(mktemp -d)"

# The interpreter and everything the 3.14 package declares it needs.
# Exactly what the python package declares it needs (packages/python/build.sh at the
# pinned commit), plus the interpreter itself. ca-certificates is not one of them: it is
# wanted for HTTPS at runtime but nothing builds it into the dependency set, so it is
# listed separately and its absence is a warning, not a stop.
DEPS=(python libandroid-posix-semaphore libandroid-support libbz2 libcrypt libexpat libffi
      liblzma libsqlite ncurses ncurses-ui-libs openssl readline zlib zstd)
OPTIONAL=(ca-certificates)

missing=()
for dep in "${DEPS[@]}" "${OPTIONAL[@]}"; do
  deb="$(ls "${DEBS}" | grep -E "^${dep}[_-]" | head -1 || true)"
  if [ -z "${deb}" ]; then
    case " ${OPTIONAL[*]} " in
      *" ${dep} "*) echo "optional deb not present: ${dep}" >&2; continue;;
    esac
    missing+=("${dep}")
    continue
  fi
  dpkg-deb -xv "${DEBS}/${deb}" "${ROOT}" > /dev/null
done

if [ "${#missing[@]}" -gt 0 ]; then
  echo "::error::missing debs: ${missing[*]}"
  echo "missing debs: ${missing[*]}" >&2
  echo "available in ${DEBS}:" >&2
  ls -1 "${DEBS}" >&2
  exit 1
fi

SITE="$(find "${ROOT}" -type d -name site-packages | head -1)"
if [ -z "${SITE}" ]; then
  # A deb does not carry empty directories, and site-packages is empty in a fresh
  # Termux python: it is created by the interpreter, not shipped. So the directory
  # the interpreter lives in is the thing to find, and site-packages is made in it.
  PYLIB="$(find "${ROOT}" -type d -name 'python3.*' | head -1)"
  if [ -n "${PYLIB}" ]; then
    mkdir -p "${PYLIB}/site-packages"
    SITE="${PYLIB}/site-packages"
    echo "made ${SITE} (the deb carries no empty site-packages)"
  fi
fi
if [ -z "${SITE}" ]; then
  echo "::error::no site-packages and no python3.* directory: $(find "${ROOT}" -maxdepth 5 -type d | head -25 | tr '\n' '|')"
  exit 1
fi

# curl_cffi ships Android wheels for arm64 only; a 32-bit bundle simply has no impersonation.
if [ "${ARCH}" = "aarch64" ]; then
  WHEEL="curl_cffi-${CURL_CFFI_VERSION}-cp314-cp314-android_24_arm64_v8a.whl"
  echo "fetching ${WHEEL}"
  REAL_URL="$(curl -fsSL "https://pypi.org/pypi/curl_cffi/${CURL_CFFI_VERSION}/json" \
    | python3 -c "import json,sys;d=json.load(sys.stdin);print([u['url'] for u in d['urls'] if u['filename']=='${WHEEL}'][0])")"
  curl -fsSL "${REAL_URL}" -o /tmp/curl_cffi.whl
  python3 -c "import zipfile,sys;zipfile.ZipFile('/tmp/curl_cffi.whl').extractall(sys.argv[1])" "${SITE}"
  echo "curl_cffi unpacked into ${SITE}"
fi

cd "${ROOT}${PREFIX}"
zip --symlinks -q -r "${OUT}" usr/lib usr/etc
echo "wrote ${OUT} ($(du -h "${OUT}" | cut -f1))"
