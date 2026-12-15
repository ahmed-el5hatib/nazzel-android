package app.nazzel.android;

import android.app.Application;
import android.app.NotificationChannel;
import android.app.NotificationManager;

/**
 * The process-wide start: one notification channel, and the yt-dlp engine
 * warming up in the background so the first download does not pay for it.
 */
public class NazzelApp extends Application {

    public static final String CHANNEL_ID = "downloads";

    /** Where the last fatal error is kept, so the next launch can show it. */
    static final String CRASH_FILE = "crash-last.txt";

    @Override
    public void onCreate() {
        super.onCreate();
        catchCrashes();
        createChannel();
        UpdateCheckReceiver.arm(this);
        Engine.noteInstalledFfmpeg(this);
        new Thread(() -> {
            try {
                Engine.ensureReady(this);
            } catch (Throwable ignored) {
                // The reason is kept in Engine.error and shown on the screen;
                // a failure here must not take the window down with it.
            }
        }, "nazzel-engine-init").start();
    }

    /**
     * A crash leaves its stack trace behind.
     *
     * Nothing here is clever: the handler writes the trace to a file in the app's own
     * storage and then lets the platform do what it was going to do anyway. The next
     * launch reads the file and puts the first lines on screen, so a crash he sees can
     * become a crash I can read.
     */
    private void catchCrashes() {
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                java.io.StringWriter buffer = new java.io.StringWriter();
                error.printStackTrace(new java.io.PrintWriter(buffer));
                String version = "";
                try {
                    version = Updater.currentVersion(this);
                } catch (Throwable ignored) {
                    // The version is a nicety; the trace is the point.
                }
                String text = "version " + version + "\n" + buffer;
                try (java.io.FileOutputStream out =
                             new java.io.FileOutputStream(new java.io.File(getFilesDir(), CRASH_FILE))) {
                    out.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
            } catch (Throwable ignored) {
                // A handler that throws would hide the real crash.
            }
            if (previous != null) previous.uncaughtException(thread, error);
        });
    }

    private void createChannel() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) return;
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                getString(R.string.channel_name),
                NotificationManager.IMPORTANCE_LOW);
        channel.setDescription(getString(R.string.tagline));
        channel.setShowBadge(false);
        nm.createNotificationChannel(channel);
    }
}
