# Nazzel · نزّل — Android

The download manager, on a phone. Same name, same mark, same typefaces, same palette as
[Nazzel for desktop](https://github.com/ahmed-el5hatib/nazzel).

Everything below is in the build. What a phone has actually been asked to do is a shorter list:
screens and paths are built and reviewed, the download engine is upstream's own, and the honest
status of anything you have to touch is "unproven until you run it".

## Contents

- [Install](#install)
- [Downloading](#downloading) · [A link](#a-link) · [Quality and sound](#quality-and-sound) ·
  [Several links](#several-links) · [Playlists](#playlists) · [Scheduling](#scheduling) ·
  [Subtitles and transcripts](#subtitles-and-transcripts) · [Sites that need a browser](#sites-that-need-a-browser) ·
  [The in-app browser](#the-in-app-browser)
- [After a download](#after-a-download) · [The player](#the-player) · [The library](#the-library) ·
  [Storage and usage](#storage-and-usage)
- [Getting to it](#getting-to-it) · [Sharing a link](#sharing-a-link) · [Widget and tile](#widget-and-tile) ·
  [Lock](#lock)
- [Watching a channel](#watching-a-channel)
- [Backup and restore](#backup-and-restore)
- [Tools](#tools) · [Format conversion](#format-conversion) · [Clearing space](#clearing-space)
- [Keeping itself current](#keeping-itself-current)
- [What it will not do](#what-it-will-not-do)
- [Build](#build) · [Identity](#identity) · [Licence](#licence)

## Install

    https://github.com/ahmed-el5hatib/nazzel-android/releases/latest/download/nazzel-android.apk

That address always serves the newest build, so it is the one to keep. Open the APK and allow the
unknown source for that one install; there is no store involved. Builds are signed with a project
key, so install from this releases page only, and an update replaces the app instead of sitting
beside it. The APK is about 113 MB because it carries a Python runtime and ffmpeg for both ABIs.

## Downloading

### A link

Paste a link into the field at the top and press the button. Anything that starts with `http://` or
`https://` is accepted; a link without a scheme is refused with a message rather than guessed at.

The job goes to a queue that lives on disk. It survives the app being closed, the phone being
restarted and the network dropping: a job that was interrupted resumes from the partial file it
already has, not from the beginning. The notification for a running job carries pause, resume and
cancel, and the queue itself is on the main screen with a row per job.

Files land in `Download/Nazzel` through MediaStore, so the Downloads app, any file manager and any
gallery all see them. Nothing is kept in a private folder you cannot reach.

### Quality and sound

The quality selector applies to the next download: best, 1080p, 720p, 480p, or audio only as MP3.
Best means the best video plus the best audio, merged with the bundled ffmpeg; if a site only
offers a single file, that file is taken instead and the app says so in the job log.

Audio only runs yt-dlp's extraction and converts to MP3 with ffmpeg. On a build without ffmpeg the
app falls back to the best single file and says that merging is unavailable.

Wi-Fi only is a switch, not a warning: with it on, a job added on mobile data waits for Wi-Fi and
the row says it is waiting, instead of spending data silently.

### Several links

Paste several links separated by spaces or newlines and each becomes its own job in one go. The
playlist chooser is skipped in that case, because it is about one list, not many links.

### Playlists

Tick the playlist switch before downloading and the list is read first, not downloaded. You get a
screen with every video's still, title and length, a checkbox per row, select-all, and a from-to
range for long lists. Nothing is queued until you confirm, and only the positions you kept are
fetched. The files go into a folder named after the playlist, which can optionally be zipped into
one archive when the playlist finishes.

### Scheduling

A link can wait for a time you choose. The wait is held by the phone's alarm clock, so closing the
app or restarting the phone does not lose it, and the job starts by itself at that time. Scheduled
jobs show their time on the row and can be started immediately instead.

### Subtitles and transcripts

Before a download you choose subtitles: none, Arabic, English, or both. When ffmpeg is present they
are embedded into the video; when it is not, they are written beside it as `.srt`/`.vtt` files with
the same base name.

The transcript switch is different: it keeps the words as a plain `.txt` — no timestamps, no cue
numbers, repeated lines collapsed — which is what you want if you are reading rather than watching.

### Sites that need a browser

Some sites refuse a plain request and only serve a video to a real browser. For those, the app
loads the page out of sight: a WebView the size of a stamp, almost transparent, in the corner of
the screen. The page's own player then asks for the file, the app catches that request, and the
download starts. You see a message, then a small sheet asking whether you want video at the best
quality or audio only, with the size when the server reports it.

If the page gives nothing up within twenty seconds, the app opens it in the in-app browser instead,
so the attempt never leaves you with nothing.

Sites that answer a plain request keep going straight to the engine; the out-of-sight capture is
for the ones that do not.

### The in-app browser

A browser inside the app that watches what a page fetches. Every media file the page requests, or
holds in a `video`/`audio` element, or offers as a download, is listed under the page as a row with
a take button. Tap it and the file joins the queue. This is the fallback for a page the app cannot
work out by itself, and the honest answer for a page that will only play, never download.

The address bar takes a link or a bare domain, and Back walks the page history before it closes the
screen.

## After a download

### The player

Tapping a finished row plays it in the app's own player, which is a Media3 player living in that
screen:

- play, pause and a scrub bar, with the file's length and current time;
- speed, cycling 1× → 1.25× → 1.5× → 2× → 0.75×;
- fullscreen, which turns the screen to landscape and hides the bars, and back;
- it resumes where you stopped, per file, even after the app is closed;
- next and previous move through every finished playable file in the library, in queue order;
- a subtitle file that came down beside the video is picked up automatically, with the language
  read from its name (`clip.ar.srt` is Arabic);
- the screen stays awake while it plays, and a failure shows the player's own error code and writes
  it to the log instead of a black screen.

### The library

The main screen is the queue and the library in one list. Search filters by file name or title. A
long press on a row offers rename (through MediaStore, so the file itself is renamed) and delete
(the file and the row), or dropping the row while keeping the file.

### Storage and usage

A measured line says how much room is left on the device and how much this app is holding as
temporary files — measured, not estimated. A usage ledger keeps its own count of files and bytes
for today, this week and in total, in a drawer row of its own.

## Getting to it

### Sharing a link

Share a link from any other app — YouTube, Facebook, Instagram, a browser — and pick Nazzel. The
first `http(s)` address in the shared text is taken (share text is usually a link plus a title), a
quality sheet appears, and the download starts from there. It works whether or not Nazzel was
already open, and it does not leave a browser screen behind.

### Widget and tile

A home-screen widget and a quick-settings tile both open the app with the clipboard already read,
so the usual flow is one tap and one confirm. The clipboard is read only when the app has focus,
which is why the widget hands over instead of reading it itself.

### Lock

An optional fingerprint lock, off by default. It uses the platform biometric prompt with the device
PIN as the way back in, and it guards the app's screen rather than the files.

## Watching a channel

A channel or a playlist can be followed: the app checks it on a schedule and queues whatever is
new since the last check. Watches are listed in their own screen with what was found and when they
last ran, and a watch can be paused or removed. Nothing downloads without the check finding
something new.

## Backup and restore

One file holds the settings, the queue and the followed channels. Export writes it wherever you
pick through the system file picker; import merges it — nothing already on the phone is deleted,
and importing the same file twice changes nothing. Downloads themselves, their files and the engine
are not in it, and a job that was mid-flight comes back as waiting, because its partial file lives
on the other phone.

## Tools

### Format conversion

A finished file can be turned into another shape: MP4, MKV, WebM, MP3, M4A, GIF. The conversion runs
through ffmpeg, writes a new file next to the original, and leaves the original alone.

### Clearing space

The storage line's action clears only what is disposable: the queue's leftovers and the app's
temporary files. Finished downloads, the library and the settings are untouched.

## Keeping itself current

The app updates itself from these releases: it reads the newest tag, downloads the APK, checks its
SHA-256 against the published checksum, and hands it to Android's installer. It never does that
while a download is running.

yt-dlp refreshes itself once a day in the background, because the sites are what break, and it
refuses to refresh while a job is running so it cannot swap the binary under an extraction.

The bundled Python is unpacked once per build into the app's own storage, keyed to a stamp, and the
job log says which of the two happened: first unpack for this build, or already unpacked.

## What it will not do

- It will not download from a site that demands a signed-in session it does not have. It says so
  instead of pretending.
- It will not claim a site works. A site that changes is a site that breaks, and the app reports
  what the engine said rather than a guess.
- It will not send anything anywhere. There is no account, no server and no telemetry; the only
  network traffic is the sites you asked for, the update check and the daily yt-dlp refresh.

## Build

JDK 17 and the Android SDK with compileSdk 34.

    node scripts/sync-from-desktop.mjs   # brand assets, fonts and palette, from the desktop repo
    gradle assembleRelease               # or ./gradlew assembleRelease

`local.properties` needs `sdk.dir`. The release key is `nazzel-release.jks` and its passwords are in
`gradle.properties`, which is what a personal build does rather than a store app.

`app/build.gradle` can take the ffmpeg module back
(`io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1`) for a build with merged best video+audio;
that adds about 35 MB per ABI, which is why it is not in the shipped APK.

`engine/` holds an optional build of the engine with a newer Python that carries `curl_cffi`, so
yt-dlp can impersonate a browser; it is fetched as a release asset when `engine/ENABLED` names the
tag, and the default build uses upstream's library unchanged.

## Identity

Nothing visual is invented here. `scripts/sync-from-desktop.mjs` copies the icon, the mark and the
three typefaces out of the desktop repository and generates both colour sets from its `styles.css`,
so the two apps cannot drift apart. The launcher icon is the desktop mark, unchanged; the mascot
belongs to the empty state and appears nowhere else.

## Licence

GPL-3.0, the same as the desktop app and the engine it is built on.
