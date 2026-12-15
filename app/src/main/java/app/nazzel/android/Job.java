package app.nazzel.android;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * One download, as it is written to disk.
 *
 * The desktop app keeps a queue file with every job in it and repairs it on
 * load. This is the same idea at phone size: enough to redraw the list after the
 * app was killed, and enough to pick up where it stopped.
 */
public final class Job {

    public static final String QUEUED = "queued";
    public static final String RUNNING = "running";
    public static final String PAUSED = "paused";
    public static final String DONE = "done";
    public static final String ERROR = "error";
    public static final String CANCELED = "canceled";

    public String id;
    public String url;
    public String title;
    public String status = QUEUED;
    public float percent = -1f;
    public long etaSeconds = -1L;
    public String fileUri;
    public String fileName;
    public long bytes;
    public String error;
    /** update, retry or none - what the failed row offers as a fix. */
    public String errorAction = "none";
    public long createdAt = System.currentTimeMillis();
    /** best, 1080, 720, 480 or audio. One choice for the whole job. */
    public String quality = "best";
    /** A playlist downloads into a folder of its own, and can be packed into one archive. */
    public boolean playlist = false;
    /** Which positions of the playlist he kept, as yt-dlp's --playlist-items value. */
    public String items = "";
    /** When this job may start, in millis; 0 means now. A scheduled download waits for its alarm. */
    public long notBefore = 0L;
    /** Subtitle languages for this job, as --sub-langs wants them; empty means none. */
    public String subtitles = "";
    /** Also keep the transcript as a readable text file, not only the subtitle track. */
    public boolean transcript = false;
    /** Only the subtitle track, as an .srt beside nothing: no video is downloaded. */
    public boolean subsOnly = false;
    /** A slice of the video, as yt-dlp's download-sections wants it: "00:01:00-00:02:30". */
    public String section = "";
    public String folder;

    public Job(String id, String url) {
        this.id = id;
        this.url = url;
        this.title = url;
    }

    public boolean isFinished() {
        return DONE.equals(status) || ERROR.equals(status) || CANCELED.equals(status);
    }

    public JSONObject toJson() throws JSONException {
        JSONObject json = new JSONObject();
        json.put("id", id);
        json.put("url", url);
        json.put("title", title);
        json.put("status", status);
        json.put("percent", (double) percent);
        json.put("eta", etaSeconds);
        json.put("uri", fileUri == null ? "" : fileUri);
        json.put("name", fileName == null ? "" : fileName);
        json.put("bytes", bytes);
        json.put("error", error == null ? "" : error);
        json.put("errorAction", errorAction == null ? "none" : errorAction);
        json.put("at", createdAt);
        json.put("quality", quality);
        json.put("playlist", playlist);
        json.put("items", items);
        json.put("notBefore", notBefore);
        json.put("subtitles", subtitles);
        json.put("transcript", transcript);
        json.put("section", section);
        json.put("folder", folder == null ? "" : folder);
        return json;
    }

    public static Job fromJson(JSONObject json) {
        Job job = new Job(json.optString("id"), json.optString("url"));
        job.title = json.optString("title", job.url);
        job.status = json.optString("status", QUEUED);
        job.percent = (float) json.optDouble("percent", -1);
        job.etaSeconds = json.optLong("eta", -1);
        job.fileUri = json.optString("uri", "");
        job.fileName = json.optString("name", "");
        job.bytes = json.optLong("bytes", 0);
        job.error = json.optString("error", "");
        job.errorAction = json.optString("errorAction", "none");
        job.createdAt = json.optLong("at", System.currentTimeMillis());
        job.quality = json.optString("quality", "best");
        job.playlist = json.optBoolean("playlist", false);
        job.items = json.optString("items", "");
        job.notBefore = json.optLong("notBefore", 0L);
        job.subtitles = json.optString("subtitles", "");
        job.transcript = json.optBoolean("transcript", false);
        job.section = json.optString("section", "");
        job.folder = json.optString("folder", "");
        return job;
    }
}
