package app.nazzel.android;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.IBinder;

import java.util.ArrayList;
import java.util.List;

/**
 * The periodic look at what he follows.
 *
 * It reads each channel or playlist the same way the chooser does, compares the
 * ids against the ones already taken, and queues only what is genuinely new. The
 * Wi-Fi-only rule is the same rule as everywhere else: on mobile data a check
 * waits rather than spending his data. Nothing is ever queued twice, because the
 * ids are written back with the watch.
 */
public class WatchService extends Service {

    static final String ACTION_CHECK = "app.nazzel.android.action.WATCH_CHECK";
    static final String EXTRA_ID = "app.nazzel.android.extra.WATCH_ID";
    private static final int NOTIF = 1003;
    private static final int MAX_PER_CHECK = 40;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String onlyId = intent == null ? null : intent.getStringExtra(EXTRA_ID);
        startForeground(NOTIF, notification(getString(R.string.watch_checking)));
        new Thread(() -> {
            try {
                run(onlyId);
            } finally {
                Scheduler.armWatches(this);
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf();
            }
        }, "nazzel-watch").start();
        return START_NOT_STICKY;
    }

    private void run(String onlyId) {
        if (Prefs.wifiOnly(this) && !onWifi()) {
            State.log("واي فاي مش متاح — فحص المتابعات استنى.");
            return;
        }
        WatchStore store = WatchStore.get(this);
        int total = 0;
        for (Watch watch : store.all()) {
            if (onlyId != null && !watch.id.equals(onlyId)) continue;
            if (!watch.enabled) continue;
            total += check(watch, store);
        }
        if (total > 0) {
            Intent queue = new Intent(this, DownloadService.class);
            queue.setAction(DownloadService.ACTION_START);
            startForegroundService(queue);
            notifyDone(getString(R.string.watch_found, total));
        }
    }

    /** One watch: what is new since last time, queued oldest first so it arrives in order. */
    private int check(Watch watch, WatchStore store) {
        Playlist.Listing listing = Playlist.read(this, watch.url);
        watch.lastCheck = System.currentTimeMillis();
        if (listing.error != null) {
            watch.lastError = listing.error;
            watch.lastNew = 0;
            store.save();
            return 0;
        }
        if (watch.title == null || watch.title.isEmpty()) watch.title = listing.title;

        List<Playlist.Item> fresh = new ArrayList<>();
        for (Playlist.Item item : listing.items) {
            if (!watch.isSeen(item.id)) fresh.add(item);
        }

        int queued = 0;
        for (int i = fresh.size() - 1; i >= 0; i -= 1) {
            if (queued >= MAX_PER_CHECK) {
                State.log("أكتر من " + MAX_PER_CHECK + " جديد — الباقي هيتخطى.");
                break;
            }
            Playlist.Item item = fresh.get(i);
            String url = queueUrl(item);
            if (url == null) continue;
            Job job = new Job("job-" + System.currentTimeMillis() + "-" + queued, url);
            job.quality = watch.quality;
            job.subtitles = watch.subtitles;
            job.transcript = watch.transcript;
            JobStore.get(this).add(job);
            queued += 1;
            State.log("جديد في " + (watch.title.isEmpty() ? watch.url : watch.title) + ": " + item.title);
        }
        // Everything the list shows now counts as handled, so nothing comes twice.
        for (Playlist.Item item : listing.items) watch.markSeen(item.id);
        watch.lastNew = queued;
        watch.lastError = "";
        store.save();
        return queued;
    }

    /**
     * A flat listing gives an id and sometimes a page address. A YouTube id is
     * turned into a watch address; anything else must already be a full URL.
     */
    private static String queueUrl(Playlist.Item item) {
        if (item.url != null && item.url.startsWith("http")) return item.url;
        if (item.id != null && item.id.matches("[A-Za-z0-9_-]{11}")) {
            return "https://www.youtube.com/watch?v=" + item.id;
        }
        return null;
    }

    private boolean onWifi() {
        ConnectivityManager manager = getSystemService(ConnectivityManager.class);
        if (manager == null) return true;
        Network active = manager.getActiveNetwork();
        if (active == null) return false;
        NetworkCapabilities capabilities = manager.getNetworkCapabilities(active);
        return capabilities != null && capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
    }

    private Notification notification(String text) {
        return new Notification.Builder(this, NazzelApp.CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle(getString(R.string.app_name) + " — " + getString(R.string.nav_watch))
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build();
    }

    private void notifyDone(String text) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager == null) return;
        Notification done = new Notification.Builder(this, NazzelApp.CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(getString(R.string.app_name) + " — " + getString(R.string.nav_watch))
                .setContentText(text)
                .setAutoCancel(true)
                .build();
        manager.notify(NOTIF + 1, done);
    }

    static void checkNow(Context context, String watchId) {
        Intent intent = new Intent(context, WatchService.class).setAction(ACTION_CHECK);
        if (watchId != null) intent.putExtra(EXTRA_ID, watchId);
        context.startForegroundService(intent);
    }
}
