package app.nazzel.android;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * The quiet version check.
 *
 * Android's alarm clock wakes this a few times a day - inexact on purpose, so the
 * system is allowed to move it around and the app is not the reason a phone stays
 * awake. When the newest published version is newer than this build, one notification
 * appears, and only one: the version that was announced is remembered, so a check
 * every six hours cannot turn into a reminder every six hours.
 *
 * The version comes from the same Updater the in-app check uses, so the notification
 * and the app can never disagree about what the newest release is.
 */
public class UpdateCheckReceiver extends BroadcastReceiver {

    static final String CHANNEL_ID = "updates";
    private static final long EVERY_SIX_HOURS = 6L * 60L * 60L * 1000L;

    @Override
    public void onReceive(Context context, Intent intent) {
        Context app = context.getApplicationContext();
        new Thread(() -> {
            Updater.Info info = Updater.check(app);
            if (info.error != null || !info.newer || info.version.isEmpty()) return;
            if (info.version.equals(Prefs.updateNotified(app))) return;
            Prefs.setUpdateNotified(app, info.version);
            announce(app, info);
        }, "nazzel-update-notify").start();
    }

    /** Arms the repeating check. Called at launch and after a restart; arming twice is harmless. */
    static void arm(Context context) {
        AlarmManager alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarms == null) return;
        Intent intent = new Intent(context, UpdateCheckReceiver.class);
        PendingIntent pending = PendingIntent.getBroadcast(context, 71, intent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        // Inexact, so the system batches it with everything else instead of waking the
        // phone on its own account. First check a few minutes after the app is opened.
        alarms.setInexactRepeating(AlarmManager.ELAPSED_REALTIME,
                android.os.SystemClock.elapsedRealtime() + 10L * 60L * 1000L,
                EVERY_SIX_HOURS, pending);
    }

    private void announce(Context context, Updater.Info info) {
        NotificationManager manager =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, context.getString(R.string.channel_updates),
                    NotificationManager.IMPORTANCE_DEFAULT);
            channel.setDescription(context.getString(R.string.channel_updates_text));
            manager.createNotificationChannel(channel);
        }
        Intent open = new Intent(context, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        open.putExtra("checkUpdate", true);
        PendingIntent pending = PendingIntent.getActivity(context, 72, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification notification = new Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(context.getString(R.string.update_notif_title, info.version))
                .setContentText(context.getString(R.string.update_notif_text, info.current))
                .setAutoCancel(true)
                .setContentIntent(pending)
                .build();
        manager.notify(1101, notification);
    }
}
