# Nazzel · نزّل — Android

The download manager, on a phone. Same name, same mark, same typefaces, same palette as
[Nazzel for desktop](https://github.com/ahmed-el5hatib/nazzel).

## Status

Early. This build installs and downloads one video from a pasted link, end to end. Everything the
desktop app does is on the way; the roadmap at the bottom is the order it arrives in.

## What is in this build

- A pasted link goes through yt-dlp (bundled, with its own Python runtime) and comes out as one
  file in `Download/Nazzel`, published through MediaStore so any file manager sees it.
- Without ffmpeg the best single progressive stream is fetched (720p on YouTube). ffmpeg installs
  on demand in the next build, the same way the desktop app installs its helpers.
- A foreground service with a progress notification, so a download survives the screen going off.
- yt-dlp can be updated from inside the app, because the sites change and a bundled build ages.
- Arabic and English, dark and light following the system theme, the Nazzel mark, Cairo for the
  interface and Aref Ruqaa on the wordmark.

## Install

Download the APK from the latest release and open it. Android will warn about an unknown source:
allow it for that app, then install. There is no store involved.

Builds are signed with a project key. Keep installing from the releases page so an update replaces
the app instead of sitting beside it.

## Build

JDK 17 and the Android SDK with compileSdk 34.

    node scripts/sync-from-desktop.mjs   # brand assets, fonts and palette, from the desktop repo
    gradle assembleRelease               # or ./gradlew assembleRelease

`local.properties` needs `sdk.dir`. The release key is `nazzel-release.jks` and its passwords are in
`gradle.properties`, which is what a personal build does rather than a store app.

`app/build.gradle` can take the ffmpeg module back
(`io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1`) for a build with merged best video+audio;
that adds about 35 MB per ABI, which is why it is not in the shipped APK.

## Identity

Nothing visual is invented here. `scripts/sync-from-desktop.mjs` copies the icon, the mark and the
three typefaces out of the desktop repository and generates both colour sets from its `styles.css`
tokens, so the desktop stays the source of truth and one command pulls a change forward. It also
collects every `t('عربي', 'English')` pair in the desktop window into
`brand/strings-from-desktop.json` and reports what is new or reworded, because the desktop strings
carry no keys to join on and cannot be generated into `strings.xml` automatically.

## Roadmap

1. Paste a link, download it, save it. This build.
2. Share target, clipboard watcher, a real queue with its states, settings, the updater.
3. Playlists as a folder, the optional zip, transcripts.
4. The in-app browser and the media sniffer.

## Licence

GPL-3.0. The app links [youtubedl-android](https://github.com/yausername/youtubedl-android), which is
GPL-3.0, so this build carries that licence even though the desktop app is MIT.
