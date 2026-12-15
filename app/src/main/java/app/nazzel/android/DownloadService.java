package app.nazzel.android;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Environment;
import android.os.IBinder;
import android.util.Log;


import com.yausername.youtubedl_android.YoutubeDL;
import com.yausername.youtubedl_android.YoutubeDLRequest;
import com.yausername.youtubedl_android.YoutubeDLResponse;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import kotlin.Unit;
import kotlin.jvm.functions.Function3;

/**
 * One download, run in the foreground so the phone does not freeze it the
 * moment the screen goes off.
 *
 * The shape follows the desktop engine's video path: yt-dlp fetches into a
 * working folder, and only a finished file is moved out of it. On a phone that
 * working folder is the app's own storage and the finished file is published to
 * Download/Nazzel, because a partial file cannot live in MediaStore.
 */
public class DownloadService extends Service {

    private static final String TAG = "NazzelService";
    public static final String ACTION_START = "app.nazzel.android.action.START";
    public static final String ACTION_CANCEL = "app.nazzel.android.action.CANCEL";
    public static final String EXTRA_URL = "app.nazzel.android.extra.URL";

    private static final String PROCESS_ID = "nazzel-job";
    private static final int PROGRESS_NOTIFICATION = 1001;
    private static final int RESULT_NOTIFICATION = 1002;
    private static final long NOTIFY_EVERY_MS = 400;

    private NotificationManager notifications;
    private volatile Thread worker;
    private volatile boolean canceled;
    private volatile long lastNotifyAt;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        notifications = getSystemService(NotificationManager.class);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) return START_NOT_STICKY;
        String action = intent.getAction();

        if (ACTION_CANCEL.equals(action)) {
            cancelJob();
            return START_NOT_STICKY;
        }

        String url = intent.getStringExtra(EXTRA_URL);
        if (url == null || url.trim().isEmpty()) {
            stopSelf();
            return START_NOT_STICKY;
        }

        startForeground(PROGRESS_NOTIFICATION, progressNotification(getString(R.string.notif_starting), -1, ""));

        if (worker != null && worker.isAlive()) {
            State.log("تنزيل شغال بالفعل — استنى لحد ما يخلص أو الغيه.");
            return START_NOT_STICKY;
        }

        canceled = false;
        State.resetForNewJob(url.trim());
        State.message = getString(R.string.status_preparing);
        worker = new Thread(() -> run(url.trim()), "nazzel-download");
        worker.start();
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        cancelJob();
        super.onDestroy();
    }

    private void cancelJob() {
        canceled = true;
        try {
            YoutubeDL.getInstance().destroyProcessById(PROCESS_ID);
        } catch (Throwable t) {
            Log.w(TAG, "cancel: " + t.getMessage());
        }
    }

    private void run(String url) {
        File work = workDir(this);
        try {
            Engine.ensureReady(this);

            State.message = getString(R.string.status_starting);
            notifyProgress(getString(R.string.notif_starting), -1, "");
            Map<String, Long> before = snapshot(work);


            Function3<Float, Long, String, Unit> callback = (progress, etaSeconds, line) -> {
                if (line != null) State.log(line);
                if (progress != null && progress >= 0) State.percent = progress;
                if (etaSeconds != null) State.etaSeconds = etaSeconds;
                State.message = getString(R.string.status_running);
                notifyProgress(getString(R.string.status_running), progress == null ? -1 : progress.intValue(), line);
                return Unit.INSTANCE;
            };

            // Ask for the best; if that ask cannot be met, come back with one file
            // rather than surfacing a format error. A 720p download that works beats
            // a best-quality download that does not.
            YoutubeDLResponse response;
            try {
                response = YoutubeDL.getInstance().execute(requestFor(url, work, Engine.hasFfmpeg()), PROCESS_ID, callback);
                if (response.getExitCode() != 0) {
                    throw new IllegalStateException(cleanError(response.getErr(), response.getOut()));
                }
            } catch (Throwable first) {
                String reason = first.getMessage() == null ? first.toString() : first.getMessage();
                if (!wantsSingleStream(reason)) throw first;
                State.log("أعلى جودة مش متاحة للرابط ده — بنزل أفضل ملف واحد بدالها.");
                State.log(reason.trim());
                State.percent = -1f;
                response = YoutubeDL.getInstance().execute(requestFor(url, work, false), PROCESS_ID, callback);
                if (response.getExitCode() != 0) {
                    throw new IllegalStateException(cleanError(response.getErr(), response.getOut()));
                }
            }

            List<File> produced = newFiles(work, before);
            if (produced.isEmpty()) {
                throw new IllegalStateException("مفيش ملف نزل — يمكن الرابط مش فيديو أو الموقع رفض الطلب.");
            }

            State.status = State.RUNNING;
            State.message = getString(R.string.status_publishing);
            State.percent = 100f;
            notifyProgress(getString(R.string.status_publishing), 100, "");

            int published = 0;
            String firstUri = null;
            for (File file : produced) {
                Uri uri = MediaPublisher.publish(this, file);
                History.add(this, file.getName(), uri.toString(), file.length());
                if (firstUri == null) firstUri = uri.toString();
                published += 1;
                // The published copy is the one that matters; the working copy
                // is what would fill the phone with duplicates.
                if (!file.delete()) State.log("مش قادر أمسح الملف المؤقت: " + file.getName());
            }

            State.fileCount = published;
            State.status = State.DONE;
            State.message = published == 1
                    ? getString(R.string.status_done)
                    : getString(R.string.files, published);
            finishNotification(getString(R.string.notif_done),
                    getString(R.string.notif_done_text, produced.get(0).getName()));

        } catch (InterruptedException | YoutubeDL.CanceledException e) {
            State.status = State.CANCELED;
            State.message = getString(R.string.status_canceled);
        } catch (Throwable t) {
            if (canceled) {
                State.status = State.CANCELED;
                State.message = getString(R.string.status_canceled);
            } else {
                State.status = State.ERROR;
                State.error = friendly(t);
                State.message = State.error;
                State.log(State.error);
                finishNotification(getString(R.string.notif_failed), State.error);
            }
        } finally {
            worker = null;
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        }
    }


    /**
     * What yt-dlp is asked for. Two shapes only: merge video and audio into one
     * file when ffmpeg is there, or take the best single file that already has
     * both when it is not. Both chains end in a plain fallback so a site that
     * names its formats differently still resolves to something.
     */
    private YoutubeDLRequest requestFor(String url, File work, boolean merge) {
        YoutubeDLRequest request = new YoutubeDLRequest(url);
        request.addOption("-o", new File(work, "%(title)s.%(ext)s").getAbsolutePath());
        request.addOption("--no-playlist");
        request.addOption("--no-mtime");
        request.addOption("--newline");
        request.addOption("-N", "4");
        if (merge) {
            request.addOption("-f", "bv*+ba/b[ext=mp4]/b/best");
            request.addOption("--merge-output-format", "mp4");
            if (Engine.ffmpegNeedsPath()) {
                request.addOption("--ffmpeg-location", Engine.ffmpegBinary(this).getAbsolutePath());
            }
        } else {
            request.addOption("-f", "b[ext=mp4]/b/best");
        }
        return request;
    }

    /** yt-dlp could not give what was asked for: worth one more try as a single file. */
    private static boolean wantsSingleStream(String reason) {
        if (reason == null) return false;
        String lower = reason.toLowerCase();
        return lower.contains("requested format is not available")
                || lower.contains("requested format not available")
                || lower.contains("no video formats found")
                || lower.contains("ffmpeg")
                || lower.contains("merging");
    }

    /** yt-dlp's own words are the useful ones; keep the last line that says what broke. */
    private String cleanError(String err, String out) {
        String source = (err == null || err.trim().isEmpty()) ? out : err;
        if (source == null) return "التنزيل فشل من غير رسالة.";
        String[] lines = source.trim().split("\n");
        for (int i = lines.length - 1; i >= 0; i -= 1) {
            String line = lines[i].trim();
            if (line.startsWith("ERROR:")) return line.substring(6).trim();
        }
        return lines[lines.length - 1].trim();
    }

    private String friendly(Throwable t) {
        String message = t.getMessage() == null ? t.toString() : t.getMessage();
        if (message.contains("Unable to extract") || message.contains("Unsupported URL")) {
            return "الموقع ده مش مدعوم أو الصفحة اتغيّرت: " + message;
        }
        if (message.contains("Sign in to confirm") || message.contains("bot")) {
            return "يوتيوب طلب تأكيد إنك مش بوت. جرّب تحديث yt-dlp، ولو كمل يبقى محتاج كوكيز.";
        }
        if (message.contains("ENOSPC") || message.contains("No space left")) {
            return "مفيش مساحة كفاية على الجهاز.";
        }
        return message;
    }

    private Map<String, Long> snapshot(File dir) {
        Map<String, Long> before = new HashMap<>();
        File[] files = dir.listFiles();
        if (files == null) return before;
        for (File file : files) before.put(file.getName(), file.length());
        return before;
    }

    private List<File> newFiles(File dir, Map<String, Long> before) {
        List<File> produced = new ArrayList<>();
        File[] files = dir.listFiles();
        if (files == null) return produced;
        for (File file : files) {
            String name = file.getName();
            if (!file.isFile()) continue;
            if (name.endsWith(".part") || name.endsWith(".ytdl") || name.endsWith(".temp")) continue;
            Long old = before.get(name);
            if (old == null || old != file.length()) {
                if (file.length() > 0) produced.add(file);
            }
        }
        return produced;
    }

    static File workDir(Context context) {
        File base = context.getExternalFilesDir(null);
        if (base == null) base = context.getFilesDir();
        File dir = new File(base, "tmp");
        if (!dir.exists() && !dir.mkdirs()) {
            Log.w(TAG, "could not create " + dir.getAbsolutePath());
        }
        return dir;
    }

    private void notifyProgress(String title, int percent, String line) {
        long now = System.currentTimeMillis();
        boolean last = percent < 0 || percent >= 100;
        if (!last && now - lastNotifyAt < NOTIFY_EVERY_MS) return;
        lastNotifyAt = now;
        if (notifications != null) {
            notifications.notify(PROGRESS_NOTIFICATION, progressNotification(title, percent, line));
        }
    }

    private Notification progressNotification(String title, int percent, String line) {
        Notification.Builder builder = new Notification.Builder(this, NazzelApp.CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(getString(R.string.app_name) + " — " + title)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(openApp());

        if (percent >= 0) {
            builder.setProgress(100, Math.min(100, percent), false);
            builder.setContentText(percent + "%");
        } else {
            builder.setProgress(0, 0, true);
        }
        if (line != null && !line.trim().isEmpty()) builder.setSubText(trim(line));
        return builder.build();
    }

    private void finishNotification(String title, String text) {
        Notification notification = new Notification.Builder(this, NazzelApp.CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(getString(R.string.app_name) + " — " + title)
                .setContentText(text)
                .setAutoCancel(true)
                .setContentIntent(openDownloads())
                .build();
        if (notifications != null) notifications.notify(RESULT_NOTIFICATION, notification);
    }

    private PendingIntent openApp() {
        Intent intent = new Intent(this, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(this, 1, intent, PendingIntent.FLAG_IMMUTABLE);
    }

    private PendingIntent openDownloads() {
        Intent intent = new Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(this, 2, intent, PendingIntent.FLAG_IMMUTABLE);
    }

    private static String trim(String line) {
        String clean = line.trim();
        return clean.length() <= 90 ? clean : clean.substring(0, 90) + "…";
    }
}
