package app.nazzel.android;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * One file with everything the app knows about his setup: the settings, the queue
 * and the followed channels. It is the honest version of "the same thing on both
 * machines" while there is no account and no server: he exports on one and
 * imports on the other, and the import merges instead of wiping.
 *
 * What it deliberately does not carry: finished downloads, their files, the
 * engine binaries, and anything secret. A queue entry that was running or paused
 * comes back as waiting, because the partial file it was resuming lives on the
 * other device and cannot travel.
 */
public final class Backup {

    static final int FORMAT = 1;

    private Backup() {}

    public static final class Result {
        public int jobsAdded;
        public int watchesAdded;
        public boolean settingsApplied;
        public String error;
    }

    public static String exportTo(Context context, OutputStream out) throws Exception {
        JSONObject root = new JSONObject();
        root.put("app", "nazzel-android");
        root.put("format", FORMAT);
        root.put("exportedAt", System.currentTimeMillis());
        root.put("version", Updater.currentVersion(context));

        JSONObject settings = new JSONObject();
        settings.put("wifiOnly", Prefs.wifiOnly(context));
        settings.put("playlistArchive", Prefs.playlistArchive(context));
        settings.put("subtitleLangs", Prefs.subtitleLangs(context));
        settings.put("transcript", Prefs.transcript(context));
        root.put("settings", settings);

        JSONArray watches = new JSONArray();
        for (Watch watch : WatchStore.get(context).all()) watches.put(watch.toJson());
        root.put("watches", watches);

        JSONArray jobs = new JSONArray();
        for (Job job : JobStore.get(context).all()) {
            JSONObject row = job.toJson();
            // A job that was mid-flight is only a queue entry here: its partial
            // file stays behind on the device it started on.
            if (!Job.DONE.equals(job.status) && !Job.CANCELED.equals(job.status)) {
                row.put("status", Job.QUEUED);
                row.put("percent", -1);
                row.put("notBefore", 0);
            }
            jobs.put(row);
        }
        root.put("jobs", jobs);

        out.write(root.toString(2).getBytes(StandardCharsets.UTF_8));
        out.flush();
        return root.toString();
    }

    /** Reads a backup and merges it in. Nothing is deleted; a duplicate is skipped. */
    public static Result importFrom(Context context, InputStream in) {
        Result result = new Result();
        try {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[16 * 1024];
            int read;
            while ((read = in.read(chunk)) > 0) buffer.write(chunk, 0, read);
            JSONObject root = new JSONObject(new String(buffer.toByteArray(), StandardCharsets.UTF_8));
            if (!"nazzel-android".equals(root.optString("app"))) {
                result.error = "الملف ده مش نسخة من نزّل.";
                return result;
            }

            JSONObject settings = root.optJSONObject("settings");
            if (settings != null) {
                Prefs.setWifiOnly(context, settings.optBoolean("wifiOnly", Prefs.wifiOnly(context)));
                Prefs.setPlaylistArchive(context, settings.optBoolean("playlistArchive", Prefs.playlistArchive(context)));
                Prefs.setSubtitleLangs(context, settings.optString("subtitleLangs", Prefs.subtitleLangs(context)));
                Prefs.setTranscript(context, settings.optBoolean("transcript", Prefs.transcript(context)));
                result.settingsApplied = true;
            }

            WatchStore watchStore = WatchStore.get(context);
            JSONArray watches = root.optJSONArray("watches");
            if (watches != null) {
                for (int i = 0; i < watches.length(); i++) {
                    JSONObject row = watches.optJSONObject(i);
                    if (row == null) continue;
                    String url = row.optString("url", "");
                    boolean known = false;
                    for (Watch existing : watchStore.all()) {
                        if (existing.url.equals(url)) {
                            known = true;
                            break;
                        }
                    }
                    if (known || url.isEmpty()) continue;
                    watchStore.add(Watch.fromJson(row));
                    result.watchesAdded += 1;
                }
            }

            JobStore jobStore = JobStore.get(context);
            JSONArray jobs = root.optJSONArray("jobs");
            if (jobs != null) {
                for (int i = jobs.length() - 1; i >= 0; i -= 1) {
                    JSONObject row = jobs.optJSONObject(i);
                    if (row == null) continue;
                    String url = row.optString("url", "");
                    String id = row.optString("id", "");
                    if (url.isEmpty() || jobStore.get(id) != null) continue;
                    boolean duplicate = false;
                    for (Job existing : jobStore.all()) {
                        if (existing.url.equals(url)) {
                            duplicate = true;
                            break;
                        }
                    }
                    if (duplicate) continue;
                    Job job = Job.fromJson(row);
                    if (!Job.DONE.equals(job.status)) job.status = Job.QUEUED;
                    job.percent = -1f;
                    job.notBefore = 0L;
                    jobStore.add(job);
                    result.jobsAdded += 1;
                }
            }
        } catch (Exception e) {
            result.error = "الملف مش مقروء: " + (e.getMessage() == null ? e.toString() : e.getMessage());
        }
        return result;
    }
}
