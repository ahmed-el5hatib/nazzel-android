# Nazzel · نزّل — Android

The download manager, on a phone. Same name, same mark, same typefaces, same palette as
[Nazzel for desktop](https://github.com/ahmed-el5hatib/nazzel).

## Status

Early. This build installs and downloads one video from a pasted link, end to end. Everything the
desktop app does is on the way; the roadmap at the bottom is the order it arrives in.

## What is in this build

- A pasted link goes through yt-dlp (bundled, with its own Python runtime) and comes out as one
  file in `Download/Nazzel`, published through MediaStore so any file manager sees it.
- Best video + best audio merged to mp4 with the bundled ffmpeg, and a single progressive stream
  when ffmpeg is not available.
- A foreground service with a progress notification, so a download survives the screen going off.
- yt-dlp can be updated from inside the app, because the sites change and a bundled build ages.
- Arabic and English, dark and light following the system theme, the Nazzel mark, Cairo for the
  interface and Aref Ruqaa on the wordmark.

## Install

Download the APK from the [latest release](../../releases/latest) and open it. Android will warn
about an unknown source: allow it for that app, then install. There is no store involved.

Builds are signed with a project key. Keep installing from this releases page so an update replaces
the app instead of sitting beside it.

## Build

JDK 17 and the Android SDK with compileSdk 34.

    node scripts/sync-from-desktop.mjs   # brand assets, fonts and palette, from the desktop repo
    gradle assembleRelease               # or ./gradlew assembleRelease

`local.properties` needs `sdk.dir`. The release key is `nazzel-release.jks` and its passwords are in
`gradle.properties`, which is what a personal build does rather than a store app.

## Roadmap

1. Paste a link, download it, save it. This build.
2. Share target, clipboard watcher, a real queue with its states, settings.
3. Update checks against this repository's releases: check, download, verify, hand off to the installer.
4. Playlists as a folder, the optional zip, transcripts.
5. The in-app browser and the media sniffer.

## Licence

GPL-3.0. The app links [youtubedl-android](https://github.com/yausername/youtubedl-android), which is
GPL-3.0, so this build carries that licence even though the desktop app is MIT.
