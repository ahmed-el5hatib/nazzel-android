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
    private static volatile long failedAt = 0L;
    private static volatile String version = null;

    private Engine() {}

    /**
     * The fingerprint of what was unpacked: the app version plus the size of the bundled
     * python library. The library itself unpacks once and remembers the size of that
     * library, so a new build with a different bundle unpacks once and a later launch
     * does not. This stamp is ours, so the log can say plainly which of the two happened.
     */
    private static String stamp(Context context) {
        try {
            java.io.File pythonLib = new java.io.File(
                    context.getApplicationInfo().nativeLibraryDir, "libpython.zip.so");
            long code;
            try {
                code = context.getPackageManager()
                        .getPackageInfo(context.getPackageName(), 0).getLongVersionCode();
            } catch (Throwable t) {
                code = 0L;
            }
            return code + ":" + pythonLib.length();
        } catch (Throwable t) {
            return "0:0";
        }
    }

    public static synchronized void ensureReady(Context context) throws YoutubeDLException {
        if (ready) return;
        // A failure is not permanent: the folder may have been full, or the unpack may
        // have been interrupted. Trying again after a pause is what a person would do,
        // and it means one bad start does not poison every download in the process.
        if (error != null && System.currentTimeMillis() - failedAt > 30_000L) {
            error = null;
        }
        if (error != null) throw new YoutubeDLException(error);
        Context app = context.getApplicationContext();
        try {
            YoutubeDL.getInstance().init(app);
        } catch (YoutubeDLException e) {
            error = e.getMessage() == null ? e.toString() : e.getMessage();
            failedAt = System.currentTimeMillis();
            throw e;
        } catch (Throwable t) {
            error = t.getMessage() == null ? t.toString() : t.getMessage();
            failedAt = System.currentTimeMillis();
            throw new YoutubeDLException(error);
        }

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
        String now = stamp(context);
        String before = Prefs.engineStamp(context);
        State.log(now.equals(before)
                ? "الأدوات جاهزة من قبل — مش محتاجة فك تاني"
                : "الأدوات اتفكت أول مرة للنسخة دي (" + now + ")");
        Prefs.setEngineStamp(context, now);
        State.log("yt-dlp " + (version == null ? "?" : version)
                + (hasFfmpeg() ? " · ffmpeg جاهز" : " · ffmpeg مش موجود"));
    }

    /**
     * yt-dlp is the part of this app that sites break, and a person should not have
     * to know that. Once a day, on its own and off the main thread, it refreshes
     * the engine; a failure is a line in the log, never a dialog, because a failed
     * silent update is not something he asked for. Never while a download runs.
     */
    public static void updateQuietly(Context context) {
        long day = 24L * 60L * 60L * 1000L;
        if (System.currentTimeMillis() - Prefs.engineUpdatedAt(context) < day) return;
        if (Updater.busy(context)) return;
        // Never while a download runs: the refresh replaces the yt-dlp binary, and a job
        // that is mid-extraction would be reading it at the time.
        if (State.status == State.RUNNING) return;
        Context app = context.getApplicationContext();
        new Thread(() -> {
            String line;
            try {
                ensureReady(app);
                YoutubeDL.UpdateStatus status =
                        YoutubeDL.getInstance().updateYoutubeDL(app, YoutubeDL.UpdateChannel._STABLE);
                version = YoutubeDL.getInstance().versionName(app);
                line = (status == YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE
                        ? "yt-dlp محدّث بالفعل" : "yt-dlp اتحدّث لوحده")
                        + " — الإصدار: " + (version == null ? "?" : version);
            } catch (Throwable t) {
                line = "تحديث yt-dlp التلقائي ما نجحش: "
                        + (t.getMessage() == null ? t.toString() : t.getMessage());
            }
            Prefs.setEngineUpdatedAt(app, System.currentTimeMillis());
            State.log(line);
        }, "nazzel-engine-silent").start();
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

    /**
     * The ffmpeg that actually exists on this phone: the one in the app's own bin
     * folder, or the one the bundled module unpacked into its private packages
     * folder. The layout inside that folder belongs to the library, so it is
     * searched rather than assumed.
     */
    public static File bundledFfmpeg(Context context) {
        File installed = ffmpegBinary(context);
        if (installed.isFile()) return installed;
        File root = new File(context.getApplicationContext().getNoBackupFilesDir(), "youtubedl-android");
        return findExecutable(root, "ffmpeg", 0);
    }

    private static File findExecutable(File dir, String name, int depth) {
        if (dir == null || depth > 5) return null;
        File[] children = dir.listFiles();
        if (children == null) return null;
        for (File child : children) {
            if (child.isFile() && name.equals(child.getName()) && child.canExecute()) return child;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                File found = findExecutable(child, name, depth + 1);
                if (found != null) return found;
            }
        }
        return null;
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
