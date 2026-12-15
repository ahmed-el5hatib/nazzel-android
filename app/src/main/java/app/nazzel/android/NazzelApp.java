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

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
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
