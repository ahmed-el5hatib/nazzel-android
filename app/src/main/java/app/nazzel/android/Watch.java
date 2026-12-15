package app.nazzel.android;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Something he follows: a channel or a playlist, and the rule for what to take
 * from it when something new appears.
 *
 * The ids already handled are kept with the watch, because the promise is that a
 * new item downloads once. Re-reading the list every few hours and comparing ids
 * is how that promise is kept without a server and without an account.
 */
public final class Watch {

    public String id;
    public String url;
    public String title = "";
    public String quality = "best";
    public String subtitles = "";
    public boolean transcript = false;
    public boolean enabled = true;
    public int intervalHours = 6;
    public long lastCheck = 0L;
    /** How many it brought in on the last check, for the row. */
    public int lastNew = 0;
    public String lastError = "";

    private final Set<String> seen = new LinkedHashSet<>();

    public Watch(String id, String url) {
        this.id = id;
        this.url = url;
    }

    public synchronized boolean isSeen(String videoId) {
        return seen.contains(videoId);
    }

    public synchronized void markSeen(String videoId) {
        if (videoId != null && !videoId.isEmpty()) seen.add(videoId);
        // A channel can run for years; the newest few hundred ids are enough to
        // recognise what has already been taken.
        while (seen.size() > 800) {
            String first = seen.iterator().next();
            seen.remove(first);
        }
    }

    public synchronized int seenCount() {
        return seen.size();
    }

    public JSONObject toJson() throws Exception {
        JSONObject json = new JSONObject();
        json.put("id", id);
        json.put("url", url);
        json.put("title", title);
        json.put("quality", quality);
        json.put("subtitles", subtitles);
        json.put("transcript", transcript);
        json.put("enabled", enabled);
        json.put("intervalHours", intervalHours);
        json.put("lastCheck", lastCheck);
        json.put("lastNew", lastNew);
        json.put("lastError", lastError);
        JSONArray ids = new JSONArray();
        synchronized (this) {
            for (String videoId : seen) ids.put(videoId);
        }
        json.put("seen", ids);
        return json;
    }

    public static Watch fromJson(JSONObject json) {
        Watch watch = new Watch(json.optString("id"), json.optString("url"));
        watch.title = json.optString("title", "");
        watch.quality = json.optString("quality", "best");
        watch.subtitles = json.optString("subtitles", "");
        watch.transcript = json.optBoolean("transcript", false);
        watch.enabled = json.optBoolean("enabled", true);
        watch.intervalHours = json.optInt("intervalHours", 6);
        watch.lastCheck = json.optLong("lastCheck", 0L);
        watch.lastNew = json.optInt("lastNew", 0);
        watch.lastError = json.optString("lastError", "");
        JSONArray ids = json.optJSONArray("seen");
        if (ids != null) {
            for (int i = 0; i < ids.length(); i++) watch.markSeen(ids.optString(i));
        }
        return watch;
    }

    public static List<Watch> listFrom(JSONArray array) {
        List<Watch> watches = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject row = array.optJSONObject(i);
            if (row != null) watches.add(fromJson(row));
        }
        return watches;
    }
}
