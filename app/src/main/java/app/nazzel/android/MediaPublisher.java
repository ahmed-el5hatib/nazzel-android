package app.nazzel.android;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileInputStream;
import java.io.OutputStream;

/**
 * Put a finished file where a person can find it: Download/Nazzel, through
 * MediaStore, so it shows up in the Downloads app and in any file manager
 * without the app asking for a storage permission it does not need.
 *
 * The desktop version writes straight into the download folder. On Android the
 * download itself happens in the app's own storage and the finished file is
 * published here, which is the equivalent that survives scoped storage.
 */
public final class MediaPublisher {

    private static final String FOLDER = Environment.DIRECTORY_DOWNLOADS + "/Nazzel";

    private MediaPublisher() {}

    public static Uri publish(Context context, File source) throws Exception {
        return publish(context, source, null);
    }

    /** A playlist publishes into its own folder under Download/Nazzel. */
    public static Uri publish(Context context, File source, String folder) throws Exception {
        ContentResolver resolver = context.getContentResolver();
        String name = uniqueName(resolver, source.getName(), folder);
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        values.put(MediaStore.MediaColumns.MIME_TYPE, mimeOf(name));
        values.put(MediaStore.MediaColumns.RELATIVE_PATH,
                folder == null || folder.isEmpty() ? FOLDER : FOLDER + "/" + folder);
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);

        Uri target = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (target == null) throw new IllegalStateException("MediaStore refused the file");

        try (FileInputStream in = new FileInputStream(source);
             OutputStream out = resolver.openOutputStream(target)) {
            if (out == null) throw new IllegalStateException("could not open the destination");
            byte[] buffer = new byte[256 * 1024];
            int read;
            while ((read = in.read(buffer)) > 0) out.write(buffer, 0, read);
            out.flush();
        } catch (Exception e) {
            resolver.delete(target, null, null);
            throw e;
        }

        ContentValues done = new ContentValues();
        done.put(MediaStore.MediaColumns.IS_PENDING, 0);
        resolver.update(target, done, null, null);
        return target;
    }

    /**
     * The desktop app never overwrites: report.pdf becomes report (1).pdf. The
     * same rule here, checked against what is already in the folder.
     */
    private static String uniqueName(ContentResolver resolver, String rawName, String folder) {
        String name = rawName == null || rawName.trim().isEmpty() ? "download" : rawName.trim();
        String stem = name;
        String ext = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            stem = name.substring(0, dot);
            ext = name.substring(dot);
        }
        // A video title can be a whole sentence with Arabic, dots, pipes and hashes in
        // it. MediaStore is happier with a name it can store whole, and a name that
        // keeps its extension is a name that opens.
        int maxStem = 90;
        if (stem.length() > maxStem) {
            stem = stem.substring(0, maxStem).trim();
            name = stem + ext;
        }
        String candidate = name;
        int n = 1;
        while (exists(resolver, candidate, folder) && n < 1000) {
            candidate = stem + " (" + n + ")" + ext;
            n += 1;
        }
        return candidate;
    }

    private static boolean exists(ContentResolver resolver, String displayName, String folder) {
        String[] projection = {MediaStore.MediaColumns._ID};
        String selection = MediaStore.MediaColumns.DISPLAY_NAME + "=? AND "
                + MediaStore.MediaColumns.RELATIVE_PATH + "=?";
        String[] args = {displayName,
                (folder == null || folder.isEmpty() ? FOLDER : FOLDER + "/" + folder) + "/"};
        try (Cursor cursor = resolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI, projection, selection, args, null)) {
            return cursor != null && cursor.getCount() > 0;
        } catch (Exception e) {
            return false;
        }
    }

    /** Pack a playlist folder into one zip, the way the desktop app can. */
    public static File zipFolder(File folder, File target) throws Exception {
        try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(
                new java.io.BufferedOutputStream(new java.io.FileOutputStream(target)))) {
            File[] files = folder.listFiles();
            if (files == null) return target;
            byte[] buffer = new byte[256 * 1024];
            for (File file : files) {
                if (!file.isFile()) continue;
                zip.putNextEntry(new java.util.zip.ZipEntry(file.getName()));
                try (java.io.FileInputStream in = new java.io.FileInputStream(file)) {
                    int read;
                    while ((read = in.read(buffer)) > 0) zip.write(buffer, 0, read);
                }
                zip.closeEntry();
            }
        }
        return target;
    }

    private static String mimeOf(String name) {
        String lower = name.toLowerCase();
        if (lower.endsWith(".mp4") || lower.endsWith(".m4v")) return "video/mp4";
        if (lower.endsWith(".mkv")) return "video/x-matroska";
        if (lower.endsWith(".webm")) return "video/webm";
        if (lower.endsWith(".mp3")) return "audio/mpeg";
        if (lower.endsWith(".m4a")) return "audio/mp4";
        if (lower.endsWith(".opus") || lower.endsWith(".ogg")) return "audio/ogg";
        if (lower.endsWith(".flac")) return "audio/flac";
        if (lower.endsWith(".wav")) return "audio/wav";
        if (lower.endsWith(".srt")) return "application/x-subrip";
        if (lower.endsWith(".vtt")) return "text/vtt";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".pdf")) return "application/pdf";
        if (lower.endsWith(".zip")) return "application/zip";
        return "application/octet-stream";
    }
}
