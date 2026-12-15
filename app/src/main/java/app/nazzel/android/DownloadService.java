package app.nazzel.android;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.Uri;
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
 * The queue, one job at a time, in the foreground so the phone does not freeze it.
 *
 * The desktop app owns a queue with a concurrency limit, pause, resume and a
 * queue file that survives a crash. This is that at phone size: jobs live in
 * JobStore on disk, the notification carries pause, resume and cancel, and a
 * job that was running when the process died comes back as waiting and yt-dlp
 * continues its own partial file.
 */
public class DownloadService extends Service {

    private static final String TAG = "NazzelService";
    public static final String ACTION_START = "app.nazzel.android.action.START";
    public static final String ACTION_PAUSE = "app.nazzel.android.action.PAUSE";
    public static final String ACTION_RESUME = "app.nazzel.android.action.RESUME";
    public static final String ACTION_CANCEL = "app.nazzel.android.action.CANCEL";
    public static final String ACTION_RETRY = "app.nazzel.android.action.RETRY";
    public static final String EXTRA_JOB = "app.nazzel.android.extra.JOB";
    public static final String EXTRA_URL = "app.nazzel.android.extra.URL";
    public static final String EXTRA_QUALITY = "app.nazzel.android.extra.QUALITY";
    public static final String EXTRA_PLAYLIST = "app.nazzel.android.extra.PLAYLIST";
    public static final String EXTRA_ITEMS = "app.nazzel.android.extra.ITEMS";
    public static final String EXTRA_SUBS = "app.nazzel.android.extra.SUBS";
    public static final String EXTRA_TRANSCRIPT = "app.nazzel.android.extra.TRANSCRIPT";
    public static final String EXTRA_SECTION = "app.nazzel.android.extra.SECTION";

    private static final int PROGRESS_NOTIFICATION = 1001;
    private static final int RESULT_NOTIFICATION = 1002;
    private static final long NOTIFY_EVERY_MS = 500;

    private NotificationManager notifications;
    private JobStore store;
    private volatile Thread worker;
    private volatile boolean paused;
    private volatile boolean canceled;
    private volatile String currentId;
    private volatile long lastNotifyAt;
    private ConnectivityManager connectivity;
    private ConnectivityManager.NetworkCallback wifiCallback;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        notifications = getSystemService(NotificationManager.class);
        store = JobStore.get(this);
        watchWifi();
        registerReceiver(powerReceiver, new android.content.IntentFilter(
                android.content.Intent.ACTION_POWER_CONNECTED));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) return START_NOT_STICKY;
        String action = intent.getAction();

        if (ACTION_PAUSE.equals(action)) {
            pauseCurrent();
            return START_NOT_STICKY;
        }
        if (ACTION_RESUME.equals(action)) {
            resumeCurrent();
            return START_NOT_STICKY;
        }
        if (ACTION_CANCEL.equals(action)) {
            cancelCurrent();
            return START_NOT_STICKY;
        }
        if (ACTION_RETRY.equals(action)) {
            String id = intent.getStringExtra(EXTRA_JOB);
            Job failed = id == null ? null : store.get(id);
            if (failed != null) {
                failed.status = Job.QUEUED;
                failed.error = null;
                failed.percent = -1f;
                store.save();
                startForeground(PROGRESS_NOTIFICATION,
                        progressNotification(getString(R.string.status_starting), -1, "", true));
                ensureWorker();
            }
            return START_NOT_STICKY;
        }

        if (Scheduler.ACTION_RUN.equals(action)) {
            startForeground(PROGRESS_NOTIFICATION,
                    progressNotification(getString(R.string.status_starting), -1, "", true));
            Scheduler.armNext(this);
            ensureWorker();
            return START_NOT_STICKY;
        }

        String url = intent.getStringExtra(EXTRA_URL);
        if (url != null && !url.trim().isEmpty()) {
            Job job = new Job("job-" + System.currentTimeMillis(), url.trim());
            String quality = intent.getStringExtra(EXTRA_QUALITY);
            job.quality = quality == null || quality.isEmpty() ? "best" : quality;
            job.playlist = intent.getBooleanExtra(EXTRA_PLAYLIST, false);
            String items = intent.getStringExtra(EXTRA_ITEMS);
            job.items = items == null ? "" : items.trim();
            String subs = intent.getStringExtra(EXTRA_SUBS);
            job.subtitles = subs == null ? "" : subs.trim();
            job.transcript = intent.getBooleanExtra(EXTRA_TRANSCRIPT, false);
            String section = intent.getStringExtra(EXTRA_SECTION);
            job.section = section == null ? "" : section.trim();
            store.add(job);
            State.log("اتضاف للطابور: " + url.trim());
        }

        startForeground(PROGRESS_NOTIFICATION, progressNotification(getString(R.string.status_starting), -1, "", true));
        ensureWorker();
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        try {
            unregisterReceiver(powerReceiver);
        } catch (Throwable ignored) {
            // Not registered, or already gone.
        }
        try {
            YoutubeDL.getInstance().destroyProcessById(processId());
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }

    private String processId() {
        return currentId == null ? "nazzel-job" : "nazzel-" + currentId;
    }

    private synchronized void ensureWorker() {
        if (worker != null && worker.isAlive()) return;
        paused = false;
        canceled = false;
        worker = new Thread(this::loop, "nazzel-queue");
        worker.start();
    }

    /** True when the phone is on a charger, which is the only thing this asks. */
    private boolean charging() {
        try {
            android.content.Intent battery = registerReceiver(null,
                    new android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED));
            if (battery == null) return true;
            int status = battery.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1);
            return status == android.os.BatteryManager.BATTERY_STATUS_CHARGING
                    || status == android.os.BatteryManager.BATTERY_STATUS_FULL;
        } catch (Throwable t) {
            return true;
        }
    }

    private final android.content.BroadcastReceiver powerReceiver = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(android.content.Context context, android.content.Intent intent) {
            if (Prefs.chargingOnly(DownloadService.this) && store != null && store.hasActive()) {
                ensureWorker();
            }
        }
    };

    private void loop() {
        try {
            while (!paused && !canceled) {
                Job job = store.nextQueued();
                if (job == null) break;
                if (Prefs.chargingOnly(this) && !charging()) {
                    // A condition he set, not a failure: it waits, and the charger being
                    // plugged in wakes it up again.
                    State.log("مستني الشاحن — التنزيل واقف.");
                    notifyProgress(getString(R.string.waiting_power), -1, "", false);
                    break;
                }
                if (Prefs.wifiOnly(this) && !onWifi()) {
                    // He asked for Wi-Fi only: the job waits, it is not failed and not
                    // quietly downloaded over his data. The callback below wakes us.
                    State.log("واي فاي مش متاح — التنزيل مستني.");
                    notifyProgress(getString(R.string.waiting_wifi), -1, "", false);
                    break;
                }
                runJob(job);
            }
        } finally {
            worker = null;
            currentId = null;
            // Whatever is still waiting for a time keeps its alarm.
            Scheduler.armNext(this);
            if (!store.hasActive()) {
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf();
            } else {
                stopForeground(STOP_FOREGROUND_REMOVE);
            }
        }
    }

    private void pauseCurrent() {
        paused = true;
        Job job = currentId == null ? null : store.get(currentId);
        if (job != null) {
            job.status = Job.PAUSED;
            job.percent = -1f;
            store.save();
        }
        try {
            YoutubeDL.getInstance().destroyProcessById(processId());
        } catch (Throwable t) {
            Log.w(TAG, "pause: " + t.getMessage());
        }
        State.status = State.IDLE;
        State.message = getString(R.string.status_paused);
        notifications.notify(PROGRESS_NOTIFICATION,
                progressNotification(getString(R.string.status_paused), -1, "", false));
    }

    private void resumeCurrent() {
        Job job = null;
        for (Job candidate : store.all()) {
            if (Job.PAUSED.equals(candidate.status)) {
                job = candidate;
                break;
            }
        }
        if (job == null) return;
        job.status = Job.QUEUED;
        store.save();
        ensureWorker();
    }

    private void cancelCurrent() {
        canceled = true;
        Job job = currentId == null ? null : store.get(currentId);
        try {
            YoutubeDL.getInstance().destroyProcessById(processId());
        } catch (Throwable ignored) {
        }
        if (job != null) {
            job.status = Job.CANCELED;
            store.save();
        }
        State.status = State.IDLE;
        State.message = getString(R.string.status_canceled);
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private void runJob(Job job) {
        currentId = job.id;
        File work = workDir(this);
        job.status = Job.RUNNING;
        job.percent = -1f;
        job.error = null;
        store.save();
        State.resetForNewJob(job.url);
        State.message = getString(R.string.status_preparing);
        notifyProgress(getString(R.string.status_preparing), -1, "", true);

        try {
            if (!Engine.isReady()) {
                // The one-time unpack, said out loud instead of a silent pause.
                State.message = getString(R.string.tools_first_time);
                notifyProgress(getString(R.string.tools_first_time), -1, "", true);
            }
            Engine.ensureReady(this);
            Map<String, Long> before = snapshot(work);
            // The next bug report about a file that will not play needs these two lines.
            State.log("الجودة المطلوبة: " + job.quality + " · ffmpeg: "
                    + (Engine.hasFfmpeg() ? "جاهز" : "مش موجود") + " · الدمج: "
                    + (Engine.hasFfmpeg() ? "بيدمج" : "ملف واحد"));

            YoutubeDLResponse response;
            try {
                response = YoutubeDL.getInstance().execute(
                        requestFor(job.url, work, Engine.hasFfmpeg(), job), processId(), callback(job));
                if (response.getExitCode() != 0) {
                    throw new IllegalStateException(cleanError(response.getErr(), response.getOut()));
                }
                noteCodecs(response.getOut());
            } catch (Throwable first) {
                if (paused || canceled) throw first;
                String reason = first.getMessage() == null ? first.toString() : first.getMessage();
                // A site that wants a browser is worth one retry that looks like one, when
                // the engine can do it. Otherwise this fails the same way and says why.
                if (reason != null && reason.toLowerCase(java.util.Locale.US).contains("impersonat")) {
                    State.log("الموقع عايز انتحال متصفح — بنعيد المحاولة بيه.");
                    job.percent = -1f;
                    response = YoutubeDL.getInstance().execute(
                            requestFor(job.url, work, Engine.hasFfmpeg(), job, true), processId(), callback(job));
                    if (response.getExitCode() != 0) {
                        throw new IllegalStateException(cleanError(response.getErr(), response.getOut()));
                    }
                    noteCodecs(response.getOut());
                } else {
                    if (!wantsSingleStream(reason)) throw first;
                    State.log("أعلى جودة مش متاحة للرابط ده — بنزل أفضل ملف واحد بدالها.");
                    State.log(reason.trim());
                    job.percent = -1f;
                    response = YoutubeDL.getInstance().execute(
                            requestFor(job.url, work, false, job), processId(), callback(job));
                    if (response.getExitCode() != 0) {
                        throw new IllegalStateException(cleanError(response.getErr(), response.getOut()));
                    }
                    noteCodecs(response.getOut());
                }
            }

            List<File> produced = newFiles(work, before);
            if (job.transcript) produced = withTranscript(produced);
            produced = keepWhole(produced, job);
            if (produced.isEmpty()) {
                throw new IllegalStateException("مفيش ملف نزل — يمكن الرابط مش فيديو أو الموقع رفض الطلب.");
            }

            job.percent = 100f;
            State.message = getString(R.string.status_publishing);
            notifyProgress(getString(R.string.status_publishing), 100, "", true);

            String firstUri = null;
            long totalBytes = 0;
            String folder = job.playlist ? playlistFolder(produced, work) : null;
            job.folder = folder;
            for (File file : produced) {
                Uri uri = MediaPublisher.publish(this, file, folder);
                History.add(this, file.getName(), uri.toString(), file.length());
                Stats.record(this, file.length());
                if (firstUri == null) {
                    firstUri = uri.toString();
                    job.fileName = file.getName();
                }
                totalBytes += file.length();
                if (!file.delete()) State.log("مش قادر أمسح الملف المؤقت: " + file.getName());
            }

            // One archive instead of a folder, when he asked for that.
            if (job.playlist && Prefs.playlistArchive(this)) {
                File source = folder == null ? work : new File(work, folder);
                File zip = new File(work, (folder == null ? "playlist" : folder) + ".zip");
                try {
                    MediaPublisher.zipFolder(source, zip);
                    Uri uri = MediaPublisher.publish(this, zip, null);
                    History.add(this, zip.getName(), uri.toString(), zip.length());
                    firstUri = firstUri == null ? uri.toString() : firstUri;
                    totalBytes += zip.length();
                    job.fileName = zip.getName();
                    State.log("اتعمل أرشيف واحد: " + zip.getName());
                    // Only now is the folder safe to remove: the archive exists and is published.
                    deleteTree(source);
                } catch (Exception e) {
                    State.log("الأرشيف فشل — الملفات سايبينها زي ما هي: " + e.getMessage());
                }
            }

            job.status = Job.DONE;
            job.fileUri = firstUri;
            job.bytes = totalBytes;
            job.percent = 100f;
            store.save();
            State.status = State.DONE;
            State.message = getString(R.string.status_done);
            finishNotification(getString(R.string.notif_done),
                    getString(R.string.notif_done_text, job.fileName == null ? "" : job.fileName),
                    job.fileUri, job.fileName == null ? job.title : job.fileName);

        } catch (Throwable t) {
            if (paused) {
                job.status = Job.PAUSED;
                State.message = getString(R.string.status_paused);
            } else if (canceled) {
                job.status = Job.CANCELED;
                State.status = State.CANCELED;
                State.message = getString(R.string.status_canceled);
            } else {
                job.status = Job.ERROR;
                String raw = t.getMessage() == null ? t.toString() : t.getMessage();
                Errors.Message friendly = Errors.translate(raw);
                job.error = friendly.text;
                job.errorAction = friendly.action;
                State.log(raw);
                store.save();
                State.status = State.ERROR;
                State.error = job.error;
                State.message = job.error;
                State.log(job.error);
                finishNotification(getString(R.string.notif_failed), job.error, null, null);
            }
        } finally {
            currentId = null;
            store.save();
        }
    }

    private Function3<Float, Long, String, Unit> callback(Job job) {
        return (progress, etaSeconds, line) -> {
            if (line != null) State.log(line);
            if (progress != null && progress >= 0) {
                job.percent = progress;
                State.percent = progress;
            }
            if (etaSeconds != null) {
                job.etaSeconds = etaSeconds;
                State.etaSeconds = etaSeconds;
            }
            State.message = getString(R.string.status_running);
            notifyProgress(getString(R.string.status_running),
                    progress == null ? -1 : progress.intValue(), line, true);
            return Unit.INSTANCE;
        };
    }

    /**
     * What yt-dlp is asked for. Two shapes only: merge video and audio into one
     * file when ffmpeg is there, or take the best single file that already has
     * both when it is not. -c keeps a partial file from a paused or killed job.
     */
    private YoutubeDLRequest requestFor(String url, File work, boolean merge, Job job) {
        return requestFor(url, work, merge, job, false);
    }

    /**
     * The same request, optionally asking yt-dlp to look like a real browser. Only the
     * engine build that carries curl_cffi can do that; on the ordinary one the request
     * fails and the row says so.
     */
    private YoutubeDLRequest requestFor(String url, File work, boolean merge, Job job, boolean impersonate) {
        YoutubeDLRequest request = new YoutubeDLRequest(url);
        // A playlist lands in a folder named after itself, the way the desktop app does it,
        // so the files arrive as one thing instead of loose in the download folder.
        request.addOption("-o", job.playlist
                ? new File(work, "%(playlist_title)s/%(title)s.%(ext)s").getAbsolutePath()
                : new File(work, "%(title)s.%(ext)s").getAbsolutePath());
        if (!job.playlist) {
            request.addOption("--no-playlist");
        } else if (job.items != null && !job.items.isEmpty()) {
            // Only what he ticked: yt-dlp takes positions, so the rest is never fetched.
            request.addOption("--playlist-items", job.items);
        }
        request.addOption("--no-mtime");
        if (impersonate) request.addOption("--impersonate", "chrome");
        // A slice of a video, not the whole thing. It needs ffmpeg to cut and to
        // start on a keyframe, so it is only asked for when ffmpeg is there.
        if (job.section != null && !job.section.isEmpty() && Engine.hasFfmpeg()) {
            request.addOption("--download-sections", "*" + job.section);
            request.addOption("--force-keyframes-at-cuts");
        }
        // The formats that actually ended up in the file, so a "will not play" report
        // can be answered with a codec instead of a guess.
        request.addOption("--print", "after_move:NAZZEL-CODEC %(vcodec)s|%(acodec)s|%(ext)s");
        // Subtitles: embedded into the file when ffmpeg can do it, and as a sidecar
        // file next to the video when it cannot. Auto-generated tracks count too,
        // because on most videos they are the only Arabic there is.
        String subs = job.subtitles == null ? "" : job.subtitles.trim();
        if (job.transcript && subs.isEmpty()) subs = "ar";
        if (job.subsOnly) {
            // The words alone: no video, no audio, one .srt file, converted from
            // whatever the site offers. Manual tracks first, auto ones after.
            if (subs.isEmpty()) subs = "ar,en";
            request.addOption("--skip-download");
            request.addOption("--write-subs");
            request.addOption("--write-auto-subs");
            request.addOption("--sub-langs", subs);
            request.addOption("--convert-subs", "srt");
            return request;
        }
        if (!subs.isEmpty()) {
            request.addOption("--sub-langs", subs);
            request.addOption("--write-subs");
            request.addOption("--write-auto-subs");
            if (Engine.hasFfmpeg()) {
                request.addOption("--embed-subs");
            }
        }
        request.addOption("--newline");
        request.addOption("-c");
        request.addOption("-N", "4");
        String quality = job.quality == null ? "best" : job.quality;
        if ("audio".equals(quality)) {
            request.addOption("-x");
            request.addOption("--audio-format", "mp3");
            request.addOption("--audio-quality", "0");
            return request;
        }
        String cap = "";
        if ("1080".equals(quality)) cap = "[height<=1080]";
        else if ("720".equals(quality)) cap = "[height<=720]";
        else if ("480".equals(quality)) cap = "[height<=480]";
        if (merge) {
            // H.264 and AAC first, on purpose: a phone plays those everywhere, while
            // VP9 or AV1 inside an mp4 is refused by plenty of players and galleries.
            // The rest of the chain is the old behaviour when a site has no H.264.
            request.addOption("-f",
                    "bv*" + cap + "[vcodec^=avc1]+ba[acodec^=mp4a]"
                            + "/bv*" + cap + "[vcodec^=avc1]+ba"
                            + "/bv*" + cap + "+ba/b" + cap + "/b/best");
            request.addOption("--merge-output-format", "mp4");
            if (Engine.ffmpegNeedsPath()) {
                request.addOption("--ffmpeg-location", Engine.ffmpegBinary(this).getAbsolutePath());
            }
        } else {
            request.addOption("-f", "b" + cap + "[ext=mp4]/b" + cap + "/b/best");
        }
        return request;
    }

    /**
     * What the file really is, codec-wise, and whether that is something a phone
     * will play. Logged, never silent: a file that is H.265 or VP9 inside an mp4
     * opens on some phones and not on others, and the log is where that shows up.
     */
    private void noteCodecs(String out) {
        if (out == null) return;
        for (String line : out.split("\n")) {
            String trimmed = line.trim();
            if (!trimmed.startsWith("NAZZEL-CODEC")) continue;
            String[] parts = trimmed.substring("NAZZEL-CODEC".length()).trim().split("\\|");
            String video = parts.length > 0 ? parts[0] : "?";
            String audio = parts.length > 1 ? parts[1] : "?";
            String container = parts.length > 2 ? parts[2] : "?";
            State.log("الكوديك: صورة " + video + " · صوت " + audio + " · " + container);
            String lower = video.toLowerCase(java.util.Locale.US);
            if (!lower.startsWith("avc1") && !lower.startsWith("h264")
                    && !lower.startsWith("hev") && !lower.startsWith("h265")
                    && !"none".equals(lower) && !"audio".equals(jobQualityHint())) {
                State.log("الفيديو مش H.264 — بعض المشغلات على الموبايل ممكن ترفضه.");
            }
            return;
        }
    }

    /** The quality of the job being run right now, for the codec note. */
    private String jobQualityHint() {
        Job job = currentId == null ? null : store.get(currentId);
        return job == null || job.quality == null ? "best" : job.quality;
    }

    /** yt-dlp could not give what was asked for: worth one more try as a single file. */
    private static boolean wantsSingleStream(String reason) {
        if (reason == null) return false;
        String lower = reason.toLowerCase();
        // Only "that format is not there" falls back to one file. A merge that
        // failed used to fall back too, and that is how a video arrived with no
        // sound and would not play: it must fail loudly instead.
        return lower.contains("requested format is not available")
                || lower.contains("requested format not available")
                || lower.contains("no video formats found");
    }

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

    /** True when the phone is on Wi-Fi or Ethernet, the connections that do not cost data. */
    private boolean onWifi() {
        if (connectivity == null) connectivity = getSystemService(ConnectivityManager.class);
        if (connectivity == null) return true;
        Network active = connectivity.getActiveNetwork();
        if (active == null) return false;
        NetworkCapabilities caps = connectivity.getNetworkCapabilities(active);
        if (caps == null) return false;
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
    }

    /** Wake the queue when Wi-Fi comes back, so a waiting job does not need a tap. */
    private void watchWifi() {
        connectivity = getSystemService(ConnectivityManager.class);
        if (connectivity == null) return;
        NetworkRequest request = new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build();
        wifiCallback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(Network network) {
                if (!Prefs.wifiOnly(DownloadService.this)) return;
                if (store != null && store.hasActive()) ensureWorker();
            }
        };
        try {
            connectivity.registerNetworkCallback(request, wifiCallback);
        } catch (Throwable t) {
            Log.w(TAG, "wifi callback: " + t.getMessage());
        }
    }

    /**
     * The last gate before "done": every media file has to open, and the pieces of
     * a merge that did not happen are a failure, not a download. Nothing that
     * fails here is published; the temporary file is deleted and the row says why.
     */
    private List<File> keepWhole(List<File> produced, Job job) {
        List<File> keep = new java.util.ArrayList<>();
        boolean expectVideo = !"audio".equals(job.quality);
        for (File file : produced) {
            String name = file.getName().toLowerCase(java.util.Locale.US);
            if (Playable.isStreamFragment(name)) {
                State.log("جزء منفصل من الدمج: " + file.getName());
                file.delete();
                throw new IllegalStateException(getString(R.string.broken_merge));
            }
            if (!Playable.isMedia(name)) {
                keep.add(file);
                continue;
            }
            State.log("اتأكدت: " + Playable.describe(file));
            String problem = Playable.problem(file, expectVideo);
            if (problem != null) {
                State.log(problem + " (" + file.getName() + ")");
                file.delete();
                throw new IllegalStateException(problem);
            }
            keep.add(file);
        }
        if (keep.isEmpty()) throw new IllegalStateException(getString(R.string.broken_merge));
        return keep;
    }

    /**
     * Turns a subtitle track into a text file a person can read, and drops the
     * track itself. A transcript is the words; timestamps and cue numbers are the
     * machine's business, and repeating a line because it was on screen twice is
     * not what he asked for.
     */
    private List<File> withTranscript(List<File> produced) {
        List<File> out = new java.util.ArrayList<>();
        boolean converted = false;
        for (File file : produced) {
            String name = file.getName().toLowerCase(java.util.Locale.US);
            if (!name.endsWith(".vtt") && !name.endsWith(".srt")) {
                out.add(file);
                continue;
            }
            try {
                String text = Transcript.fromSubtitle(file);
                String base = file.getName().substring(0, file.getName().lastIndexOf('.'));
                File target = new File(file.getParentFile(), base + ".txt");
                try (java.io.FileOutputStream stream = new java.io.FileOutputStream(target)) {
                    stream.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
                out.add(target);
                file.delete();
                converted = true;
            } catch (Exception e) {
                State.log("مش قادر أحوّل النص: " + file.getName());
                out.add(file);
            }
        }
        if (!converted) State.log("مفيش نص متاح للفيديو ده.");
        return out;
    }

    /** The playlist's own folder, which yt-dlp names after the playlist. */
    private String playlistFolder(List<File> produced, File work) {
        for (File file : produced) {
            File parent = file.getParentFile();
            if (parent != null && !parent.equals(work)) return parent.getName();
        }
        return null;
    }

    private void deleteTree(File target) {
        File[] children = target.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        //noinspection ResultOfMethodCallIgnored
        target.delete();
    }

    private Map<String, Long> snapshot(File dir) {
        Map<String, Long> before = new HashMap<>();
        File[] files = dir.listFiles();
        if (files == null) return before;
        for (File file : files) {
            if (file.isDirectory()) {
                File[] inner = file.listFiles();
                if (inner == null) continue;
                for (File child : inner) {
                    before.put(dir.toPath().relativize(child.toPath()).toString(), child.length());
                }
            } else {
                before.put(file.getName(), file.length());
            }
        }
        return before;
    }

    private List<File> newFiles(File dir, Map<String, Long> before) {
        List<File> produced = new ArrayList<>();
        collect(dir, dir, before, produced);
        return produced;
    }

    /** Walks the working folder, so a playlist's subfolder counts as produced too. */
    private void collect(File root, File dir, Map<String, Long> before, List<File> produced) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File file : files) {
            if (file.isDirectory()) {
                collect(root, file, before, produced);
                continue;
            }
            String name = file.getName();
            if (name.endsWith(".part") || name.endsWith(".ytdl") || name.endsWith(".temp")) continue;
            String key = root.toPath().relativize(file.toPath()).toString();
            Long old = before.get(key);
            if (old == null || old != file.length()) {
                if (file.length() > 0) produced.add(file);
            }
        }
    }

    static File workDir(Context context) {
        File base = context.getExternalFilesDir(null);
        if (base == null) base = context.getFilesDir();
        File dir = new File(base, "tmp");
        if (!dir.exists() && !dir.mkdirs()) Log.w(TAG, "could not create " + dir.getAbsolutePath());
        return dir;
    }

    private void notifyProgress(String title, int percent, String line, boolean withControls) {
        long now = System.currentTimeMillis();
        boolean last = percent < 0 || percent >= 100;
        if (!last && now - lastNotifyAt < NOTIFY_EVERY_MS) return;
        lastNotifyAt = now;
        if (notifications != null) {
            notifications.notify(PROGRESS_NOTIFICATION, progressNotification(title, percent, line, withControls));
        }
    }

    private Notification progressNotification(String title, int percent, String line, boolean withControls) {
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
        if (withControls) {
            builder.addAction(control(android.R.drawable.ic_media_pause, getString(R.string.pause), ACTION_PAUSE, 11));
            builder.addAction(control(android.R.drawable.ic_media_play, getString(R.string.resume), ACTION_RESUME, 12));
            builder.addAction(control(android.R.drawable.ic_menu_close_clear_cancel, getString(R.string.cancel), ACTION_CANCEL, 13));
        }
        return builder.build();
    }

    private Notification.Action control(int icon, String title, String action, int code) {
        Intent intent = new Intent(this, DownloadService.class);
        intent.setAction(action);
        PendingIntent pending = PendingIntent.getService(this, code, intent, PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, icon), title, pending).build();
    }

    /**
     * The end of a job. When there is a file to play, the notification plays it: tapping
     * it opens the player on that file, and there is a play button for the same thing.
     * A failure keeps the old behaviour and points at the Downloads app.
     */
    private void finishNotification(String title, String text, String playUri, String playTitle) {
        Notification.Builder builder = new Notification.Builder(this, NazzelApp.CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(getString(R.string.app_name) + " — " + title)
                .setContentText(text)
                .setAutoCancel(true);
        if (playUri != null && !playUri.isEmpty()) {
            builder.setContentIntent(playIntent(playUri, playTitle));
            builder.addAction(new Notification.Action.Builder(
                    android.graphics.drawable.Icon.createWithResource(
                            this, android.R.drawable.ic_media_play),
                    getString(R.string.notif_play),
                    playIntent(playUri, playTitle)).build());
        } else {
            builder.setContentIntent(openDownloads());
        }
        if (notifications != null) notifications.notify(RESULT_NOTIFICATION, builder.build());
    }

    private PendingIntent playIntent(String uri, String title) {
        Intent intent = new Intent(this, PlayerActivity.class);
        intent.putExtra(PlayerActivity.EXTRA_URI, uri);
        intent.putExtra(PlayerActivity.EXTRA_TITLE, title);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(this, (uri + title).hashCode() & 0xffff,
                intent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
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
