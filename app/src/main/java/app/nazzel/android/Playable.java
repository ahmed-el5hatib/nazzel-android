package app.nazzel.android;

import android.media.MediaMetadataRetriever;

import java.io.File;

/**
 * Does the file we are about to call finished actually play?
 *
 * A download can end with the right name, a plausible size, and no playable
 * tracks at all: sites like Facebook serve the picture and the sound as separate
 * streams, and if the merge did not happen the result is a file that opens and
 * then does nothing. The check below is the same metadata stack Android's own
 * players use, so a file that passes it is a file they can open.
 *
 * It runs before publishing, never after: a broken file is never handed to the
 * download folder as a finished download.
 */
final class Playable {

    private Playable() {}

    /** Null when the file is sound, otherwise what is wrong with it, in plain Arabic. */
    static String problem(File file, boolean expectVideo) {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(file.getAbsolutePath());
            String duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            String hasVideo = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO);
            String hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO);
            long millis = 0L;
            try {
                millis = duration == null ? 0L : Long.parseLong(duration);
            } catch (NumberFormatException ignored) {
                millis = 0L;
            }
            if (millis <= 0L) {
                return "الملف نزل بس مش مقروء — مدته صفر، يعني ناقص.";
            }
            if (expectVideo && !"yes".equals(hasVideo)) {
                return "الملف نزل من غير صورة — غالبًا دمج الصوت والصورة ما تمّش.";
            }
            if (!"yes".equals(hasAudio)) {
                return "الملف نزل من غير صوت — غالبًا دمج الصوت والصورة ما تمّش.";
            }
            return null;
        } catch (Throwable t) {
            return "الملف نزل بس مش بيتقرأ كملف سليم.";
        } finally {
            try {
                retriever.release();
            } catch (Throwable ignored) {
                // Nothing to do about a failed release.
            }
        }
    }

    /** What the file actually holds, for the log a bug report needs. */
    static String describe(File file) {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(file.getAbsolutePath());
            String duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            String hasVideo = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO);
            String hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO);
            String width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
            String height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
            String mime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE);
            return file.getName() + " · " + (file.length() / 1024) + " KB"
                    + " · " + (duration == null ? "?" : duration) + " ms"
                    + " · صورة " + hasVideo + (width == null ? "" : " " + width + "x" + height)
                    + " · صوت " + hasAudio
                    + (mime == null ? "" : " · " + mime);
        } catch (Throwable t) {
            return file.getName() + " · مش مقروء";
        } finally {
            try {
                retriever.release();
            } catch (Throwable ignored) {
                // Nothing to do about a failed release.
            }
        }
    }

    /** Media worth checking; a pdf or a zip is not a video and is not judged as one. */
    static boolean isMedia(String lowerCaseName) {
        String[] extensions = {".mp4", ".webm", ".mkv", ".m4a", ".mp3", ".aac", ".ogg",
                ".opus", ".flac", ".ts", ".flv", ".3gp", ".mov"};
        for (String extension : extensions) {
            if (lowerCaseName.endsWith(extension)) return true;
        }
        return false;
    }

    /**
     * A leftover piece of a merge that did not happen: yt-dlp names the streams
     * it fetched separately as name.f137.mp4, name.f140.m4a and removes them when
     * the merge succeeds.
     */
    static boolean isStreamFragment(String lowerCaseName) {
        return lowerCaseName.matches(".*\\.f\\d+\\.[a-z0-9]{2,5}$");
    }
}
