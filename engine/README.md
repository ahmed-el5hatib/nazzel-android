# nazzel-engine

A build of [youtubedl-android](https://github.com/yausername/youtubedl-android) with one
addition: `curl_cffi` inside the bundled Python, so yt-dlp's `--impersonate` works and sites
that gate on the TLS fingerprint can be extracted.

Pinned upstream: **youtubedl-android 0.18.1** (`io.github.junkfood02.youtubedl-android`).
Pinned addition: **curl_cffi 0.17.1**, Android wheel `cp314-cp314-android_24_arm64_v8a`.

## What is actually different

Exactly one file inside the AAR: `jni/<abi>/libpython.zip.so`, the zipped Python
distribution. Ours is Python 3.14 built the way upstream documents, with curl_cffi's wheel
unpacked into `usr/lib/python3.14/site-packages/`. Nothing else in the AAR is touched, so the
Java API, the ffmpeg module and the yt-dlp updater all behave exactly as before.

Why 3.14 and not the 3.12 the upstream 0.18.1 bundle carries: curl_cffi publishes Android
wheels only for CPython 3.13 and 3.14. There is no 3.12 Android wheel at any curl_cffi
version, so the interpreter has to move.

Why `armeabi-v7a` has no curl_cffi: there is no 32-bit Android wheel. On a 32-bit device the
build behaves exactly like upstream (impersonation unavailable, and the app says so).

## How it is built

`.github/workflows/build.yml`, on a tag or by hand:

1. **Python** — clones `termux/termux-packages` at a pinned commit and builds the `python`
   package in Docker with `TERMUX_PREFIX=/data/youtubedl-android/usr`, for `aarch64` and
   `arm`, the way upstream's `BUILD_PYTHON.md` describes. The prefix matters: a prebuilt
   Termux `.deb` carries `/data/data/com.termux/files/usr` inside the interpreter.
2. **Bundle** — unpacks the dependency debs into a prefix tree, adds the curl_cffi wheel
   (arm64 only), and zips `usr/lib` and `usr/etc` into `libpython.zip.so`.
3. **AAR** — downloads the pinned upstream AAR from Maven Central, replaces the two
   `libpython.zip.so` entries, repacks, and attaches the result to the release.

## Syncing a new upstream

    ./scripts/sync-upstream.sh 0.19.0

That rewrites the pinned version where it is written down and prints the entry list of the new
AAR, so the one-file difference can be checked by eye. No upstream source is patched: the only
thing this repository owns is the Python bundle.

## Using it

The app takes the AAR from the release asset instead of Maven:

    implementation files('libs/nazzel-engine-0.18.1.aar')

Nothing in the app changes for this: it already loads ffmpeg reflectively and calls the same
`YoutubeDL` API.

## Status

Written, not yet proven. The first successful run of the workflow is the milestone that
matters, and this section will say so until it happens.
