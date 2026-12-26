# Changelog

## 0.8.1 - 2026-12-26

- **Search matches the link as well as the name and the title.** A row whose title the site
  rewrote, or a file renamed after download, is still found by the address it came from - the
  desktop app matches title, host and URL, and this closes the gap.

## 0.8.0 - 2026-12-24

- **The search folds Arabic.** A title saved as "محاضرة" is found by "محاضره", "أحمد" by "احمد",
  and "احمد" also finds "أحمد". Alef with hamza or madda becomes a plain alef, alef maqsura and
  yeh with hamza become yeh, teh marbuta becomes heh, waw with hamza becomes waw, vowel marks and
  the letter-stretching dash are dropped, and Arabic-Indic digits read as plain ones. English is
  only lowercased. This is the rule the desktop app got in 0.1.54, now on the phone.
- **A link that is already queued is not added twice.** The same rule the desktop app got in
  0.1.56: pressing the button twice used to start a second copy of the same file, or a job that
  trips over the partial file the first one is still writing. The app says the link is already on
  its way instead. In a multi-link paste the duplicates are counted and left out, and the count
  that is reported is the number actually queued.
- This build carries everything up to desktop 0.1.58 that applies to a phone. The desktop's other
  three changes in that release are desktop-only by nature: the backup file has been here since
  0.5, the disk-room check is the desktop downloader's (Android writes through MediaStore and
  yt-dlp, which report their own failures), and the "download again" action on a finished row is
  the desktop row's arrow.

Installs over 0.7.3: same signing key, so the update replaces the app instead of sitting beside it.
