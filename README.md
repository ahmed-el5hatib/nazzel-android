# Nazzel · نزّل — Android

The download manager, on a phone. Same name, same mark, same typefaces, same palette as
[Nazzel for desktop](https://github.com/ahmed-el5hatib/nazzel).

## Status

Feature-complete against the desktop app's list, and shipped as an APK from this repository's
releases. It has not yet been tested on a phone by a person: every screen here compiles and every
release is built from `main` by CI, but the honest status of anything you have to touch is
"unproven until you run it".

## What is in this build

**Downloading**
- A pasted link goes through yt-dlp (bundled, with its own Python runtime) and lands in
  `Download/Nazzel` through MediaStore, so any file manager and the Downloads app both see it.
- A queue that survives the process: jobs live on disk, the notification carries pause, resume and
  cancel, and a job interrupted by a network drop or a killed process resumes from its partial file.
- Quality per download, audio-only MP3, Wi-Fi-only with a job that waits instead of spending data,
  and several links in the field queueing as several jobs.
- A playlist is a menu before it is a download: the list is read first, with each video's still,
  title and length, checkboxes, select-all and a from-to range. Nothing queues until you confirm,
  and only the positions you kept are fetched. The folder is named after the playlist, optionally
  zipped.
- A link can wait for a time you pick. The phone's alarm clock owns the wait, so a closed app or a
  restarted phone still runs it.
- Subtitles: none, Arabic, English or both, embedded when ffmpeg is there and beside the video when
  it is not. A transcript option keeps the words as a readable text file instead of the track.
- The in-app browser listens to what a page actually fetches and offers the media it finds, for the
  file a page will not give you as a link.

**Afterwards**
- A real player: Media3, plays what you downloaded, remembers the position, keeps playing in the
  background with controls in the notification.
- A library you can work in: search by name or title, rename through MediaStore, delete the file,
  or drop the row.
- Usage stats kept as its own ledger, and a measured line saying how much room is left and how much
  the app is holding as temporary files.

**Getting to it**
- Share a link from another app and it lands in the field, waiting for your tap.
- A home-screen widget and a quick-settings tile that open the app ready to paste and go.
- A fingerprint lock, off by default, with the device PIN as the way back in.

**Keeping itself current**
- The app updates itself from these releases: newest tag, download, SHA-256 check against the
  published checksum, then Android's own installer. Never while a download is running.
- yt-dlp refreshes itself once a day in the background, because the sites are what break.

Arabic and English, dark and light following the system theme, the Nazzel mark, Cairo for the
interface and Aref Ruqaa on the wordmark.

## Install

    https://github.com/ahmed-el5hatib/nazzel-android/releases/latest/download/nazzel-android.apk

That address always serves the newest build, so it is the one to keep. Open the APK and allow the
unknown source for that one install; there is no store involved. Builds are signed with a project
key, so install from this releases page only, and an update replaces the app instead of sitting
beside it.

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

Done: the queue and its states, the player, playlists and their selection, the share target, the
updater, the browser and its sniffer, transcripts, the widget, the tile, the lock, and the stats.

Next, in order: a real test on a phone, fixing whatever that turns up, and drag-and-drop reordering
of the queue (today it is "bring to the front" and "send to the back" from a long press).

## Licence

GPL-3.0. The app links [youtubedl-android](https://github.com/yausername/youtubedl-android), which is
GPL-3.0, so this build carries that licence even though the desktop app is MIT.
