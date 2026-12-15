package app.nazzel.android;

import android.content.Context;

import com.yausername.youtubedl_android.YoutubeDL;
import com.yausername.youtubedl_android.YoutubeDLException;

import java.io.File;

/**
 * The two binaries the desktop app also leans on, started once for the process.
 *
 * youtubedl-android carries a Python runtime and the yt-dlp build; the ffmpeg
 * module carries ffmpeg itself. Both are unpacked into the app's private storage
 * on first use. Nothing here talks to the network.
 *
 * ffmpeg is found two ways on purpose. The full build links the module, and the
 * small build does not, so the module is loaded by name rather than by import:
 * the same source then produces both APKs. A build without the module still picks
 * up an ffmpeg that was installed into the app's own folder.
 */
public final class Engine {

    private static volatile boolean ready = false;
    private static volatile boolean bundledFfmpeg = false;
    private static volatile String error = null;
    private static volatile String version = null;

    private Engine() {}

    public static synchronized void ensureReady(Context context) throws YoutubeDLException {
        if (ready) return;
        if (error != null) throw new YoutubeDLException(error);
        Context app = context.getApplicationContext();
        YoutubeDL.getInstance().init(app);

        bundledFfmpeg = false;
        try {
            Class<?> ffmpeg = Class.forName("com.yausername.ffmpeg.FFmpeg");
            Object instance = ffmpeg.getMethod("getInstance").invoke(null);
            ffmpeg.getMethod("init", Context.class).invoke(instance, app);
            bundledFfmpeg = true;
        } catch (Throwable t) {
            // No module in this build: an installed binary still counts.
            bundledFfmpeg = false;
        }

        try {
            version = YoutubeDL.getInstance().versionName(app);
        } catch (Throwable t) {
            version = null;
        }
        ready = true;
        error = null;
        State.log("yt-dlp " + (version == null ? "?" : version)
                + (hasFfmpeg() ? " · ffmpeg جاهز" : " · ffmpeg مش موجود"));
    }

    public static boolean isReady() {
        return ready;
    }

    /** ffmpeg that can merge: the linked module, or a binary dropped in the app's folder. */
    public static boolean hasFfmpeg() {
        return bundledFfmpeg || installedFfmpeg != null;
    }

    /** True when yt-dlp has to be told where ffmpeg is, which is only for an installed binary. */
    public static boolean ffmpegNeedsPath() {
        return !bundledFfmpeg && installedFfmpeg != null;
    }

    private static volatile File installedFfmpeg = null;

    public static void noteInstalledFfmpeg(Context context) {
        File binary = ffmpegBinary(context);
        installedFfmpeg = binary.isFile() ? binary : null;
    }

    public static File ffmpegBinary(Context context) {
        return new File(new File(context.getApplicationContext().getFilesDir(), "bin"), "ffmpeg");
    }

    public static String version() {
        return version;
    }

    public static String error() {
        return error;
    }

    public static void setVersion(String value) {
        version = value;
    }
}
