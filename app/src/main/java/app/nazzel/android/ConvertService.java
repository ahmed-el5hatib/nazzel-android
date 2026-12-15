package app.nazzel.android;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.IBinder;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * Turning one of his finished files into another shape: an mp3, an opus, a gif,
 * or the same video at a smaller size.
 *
 * It runs as a foreground service for the same reason a download does: ffmpeg on
 * a five minute video takes longer than a screen stays on, and a conversion that
 * dies because he put the phone down is worse than no button. The source file is
 * never touched; the result is a new file beside it.
 */
public class ConvertService extends Service {

    static final String ACTION_CONVERT = "app.nazzel.android.action.CONVERT";
    static final String EXTRA_URI = "app.nazzel.android.extra.CONVERT_URI";
    static final String EXTRA_NAME = "app.nazzel.android.extra.CONVERT_NAME";
    static final String EXTRA_FORMAT = "app.nazzel.android.extra.CONVERT_FORMAT";

    private static final int NOTIF = 1004;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String uri = intent == null ? null : intent.getStringExtra(EXTRA_URI);
        String name = intent == null ? null : intent.getStringExtra(EXTRA_NAME);
        String format = intent == null ? null : intent.getStringExtra(EXTRA_FORMAT);
        if (uri == null || format == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        startForeground(NOTIF, notification(getString(R.string.convert_running)));
        new Thread(() -> {
            String message;
            try {
                message = convert(uri, name, format);
            } catch (Throwable t) {
                message = getString(R.string.convert_failed,
                        t.getMessage() == null ? t.toString() : t.getMessage());
            }
            done(message);
        }, "nazzel-convert").start();
        return START_NOT_STICKY;
    }

    private String convert(String uriString, String name, String format) throws Exception {
        File ffmpeg = Engine.bundledFfmpeg(this);
        if (ffmpeg == null) return getString(R.string.convert_no_ffmpeg);

        File work = DownloadService.workDir(this);
        File source = new File(work, "convert-in-" + System.currentTimeMillis());
        try (InputStream in = getContentResolver().openInputStream(Uri.parse(uriString));
             FileOutputStream out = new FileOutputStream(source)) {
            if (in == null) throw new IllegalStateException("مش قادر أقرأ الملف");
            byte[] buffer = new byte[256 * 1024];
            int read;
            while ((read = in.read(buffer)) > 0) out.write(buffer, 0, read);
        }

        String stem = name == null || name.isEmpty() ? "converted" : name;
        int dot = stem.lastIndexOf('.');
        if (dot > 0) stem = stem.substring(0, dot);
        String extension = "mp3".equals(format) ? ".mp3" : "opus".equals(format) ? ".opus"
                : "gif".equals(format) ? ".gif" : ".mp4";
        if ("480".equals(format) || "720".equals(format) || "1080".equals(format)) {
            // The height in the name, so two compressions of one file do not collide.
            format = format + "p";
        }
        File target = new File(work, stem + " (" + format + ")" + extension);

        java.util.List<String> command = new java.util.ArrayList<>();
        command.add(ffmpeg.getAbsolutePath());
        command.add("-y");
        command.add("-i");
        command.add(source.getAbsolutePath());
        if ("mp3".equals(format)) {
            command.add("-vn");
            command.add("-c:a");
            command.add("libmp3lame");
            command.add("-b:a");
            command.add("192k");
        } else if ("opus".equals(format)) {
            command.add("-vn");
            command.add("-c:a");
            command.add("libopus");
            command.add("-b:a");
            command.add("128k");
        } else if ("gif".equals(format)) {
            // Ten seconds is a gif worth sending; a whole video as a gif is not.
            command.add("-t");
            command.add("10");
            command.add("-vf");
            command.add("fps=12,scale=480:-1:flags=lanczos");
        } else if ("480".equals(format) || "720".equals(format) || "1080".equals(format)) {
            // A smaller file at the height he picked, with a quality setting that keeps
            // it watchable: CRF 23 for 1080, 24 for 720, 26 for 480, which is what makes
            // the size drop without the picture falling apart.
            String height = format;
            String crf = "1080".equals(format) ? "23" : "720".equals(format) ? "24" : "26";
            command.add("-vf");
            command.add("scale=-2:" + height);
            command.add("-c:v");
            command.add("libx264");
            command.add("-crf");
            command.add(crf);
            command.add("-preset");
            command.add("medium");
            command.add("-c:a");
            command.add("aac");
            command.add("-b:a");
            command.add("128k");
        }
        command.add(target.getAbsolutePath());

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        StringBuilder log = new StringBuilder();
        try (java.io.BufferedReader reader = new java.io.BufferedReader(
                new java.io.InputStreamReader(process.getInputStream()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (log.length() < 4000) log.append(line).append('\n');
            }
        }
        int code = process.waitFor();
        source.delete();
        if (code != 0 || !target.isFile() || target.length() == 0) {
            target.delete();
            String tail = log.length() > 300 ? log.substring(log.length() - 300) : log.toString();
            return getString(R.string.convert_failed, tail.trim());
        }

        Uri published = MediaPublisher.publish(this, target);
        History.add(this, target.getName(), published.toString(), target.length());
        Stats.record(this, target.length());
        target.delete();
        return getString(R.string.convert_done, target.getName());
    }

    private void done(String message) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) {
            Notification done = new Notification.Builder(this, NazzelApp.CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle(getString(R.string.app_name) + " — " + getString(R.string.convert_title))
                    .setContentText(message)
                    .setStyle(new Notification.BigTextStyle().bigText(message))
                    .setAutoCancel(true)
                    .build();
            manager.notify(NOTIF + 1, done);
        }
        State.log(message);
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private Notification notification(String text) {
        return new Notification.Builder(this, NazzelApp.CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle(getString(R.string.app_name) + " — " + getString(R.string.convert_title))
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build();
    }

    static void start(Context context, String uri, String name, String format) {
        Intent intent = new Intent(context, ConvertService.class).setAction(ACTION_CONVERT);
        intent.putExtra(EXTRA_URI, uri);
        intent.putExtra(EXTRA_NAME, name);
        intent.putExtra(EXTRA_FORMAT, format);
        context.startForegroundService(intent);
    }
}
