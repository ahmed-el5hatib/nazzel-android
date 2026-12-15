package app.nazzel.android;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * The last few finished downloads, kept across restarts.
 *
 * The desktop app keeps a whole queue file and repairs it on load. This build
 * only needs the record of what landed, so the row can be tapped and opened
 * later; the queue itself is one job at a time for now.
 */
public final class History {

    public static final class Item {
        public final String name;
        public final String uri;
        public final long bytes;
        public final long at;

        Item(String name, String uri, long bytes, long at) {
            this.name = name;
            this.uri = uri;
            this.bytes = bytes;
            this.at = at;
        }
    }

    private static final String PREFS = "nazzel-history";
    private static final String KEY = "items";
    private static final int MAX = 50;

    private History() {}

    public static synchronized void add(Context context, String name, String uri, long bytes) {
        List<Item> items = list(context);
        items.add(0, new Item(name, uri, bytes, System.currentTimeMillis()));
        JSONArray array = new JSONArray();
        for (int i = 0; i < Math.min(items.size(), MAX); i += 1) {
            Item item = items.get(i);
            JSONObject row = new JSONObject();
            try {
                row.put("name", item.name);
                row.put("uri", item.uri);
                row.put("bytes", item.bytes);
                row.put("at", item.at);
                array.put(row);
            } catch (Exception ignored) {
                // A row that cannot be written is not worth failing a download over.
            }
        }
        prefs(context).edit().putString(KEY, array.toString()).apply();
    }

    public static synchronized List<Item> list(Context context) {
        List<Item> items = new ArrayList<>();
        String raw = prefs(context).getString(KEY, "[]");
        try {
            JSONArray array = new JSONArray(raw == null ? "[]" : raw);
            for (int i = 0; i < array.length(); i += 1) {
                JSONObject row = array.getJSONObject(i);
                items.add(new Item(
                        row.optString("name"),
                        row.optString("uri"),
                        row.optLong("bytes"),
                        row.optLong("at")));
            }
        } catch (Exception ignored) {
            // A history that cannot be read is dropped, not fatal.
        }
        return items;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
