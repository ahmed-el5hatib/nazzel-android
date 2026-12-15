package app.nazzel.android;

import android.content.Context;

import org.json.JSONObject;

import java.util.Calendar;
import java.util.Locale;

/**
 * What he has downloaded, counted as it happens.
 *
 * The queue is trimmed and the history is short, so counting from either would
 * quietly lose his oldest downloads. This keeps its own small ledger: a total,
 * and a bucket per day for the last week, written once per finished job.
 */
public final class Stats {

    public static final class Summary {
        public long todayFiles;
        public long todayBytes;
        public long weekFiles;
        public long weekBytes;
        public long totalFiles;
        public long totalBytes;
    }

    private static final String KEY = "nazzel-stats";
    private static final String TOTAL_FILES = "totalFiles";
    private static final String TOTAL_BYTES = "totalBytes";
    private static final String DAYS = "days";
    private static final int KEEP_DAYS = 30;

    private Stats() {}

    /** One finished download: a file landed, whatever its size. */
    public static synchronized void record(Context context, long bytes) {
        try {
            android.content.SharedPreferences prefs =
                    context.getApplicationContext().getSharedPreferences(KEY, Context.MODE_PRIVATE);
            JSONObject days = new JSONObject(prefs.getString(DAYS, "{}"));
            String today = today();
            JSONObject day = days.optJSONObject(today);
            if (day == null) day = new JSONObject();
            day.put("files", day.optLong("files") + 1);
            day.put("bytes", day.optLong("bytes") + Math.max(0L, bytes));
            days.put(today, day);
            // Thirty days is enough for "this week" and keeps the ledger small forever.
            if (days.length() > KEEP_DAYS) {
                java.util.Iterator<String> keys = days.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    if (key.compareTo(today) < 0 && days.length() > KEEP_DAYS) keys.remove();
                }
            }
            prefs.edit()
                    .putLong(TOTAL_FILES, prefs.getLong(TOTAL_FILES, 0L) + 1)
                    .putLong(TOTAL_BYTES, prefs.getLong(TOTAL_BYTES, 0L) + Math.max(0L, bytes))
                    .putString(DAYS, days.toString())
                    .apply();
        } catch (Exception ignored) {
            // A ledger that cannot be written must never fail a download.
        }
    }

    public static synchronized Summary summary(Context context) {
        Summary summary = new Summary();
        android.content.SharedPreferences prefs =
                context.getApplicationContext().getSharedPreferences(KEY, Context.MODE_PRIVATE);
        summary.totalFiles = prefs.getLong(TOTAL_FILES, 0L);
        summary.totalBytes = prefs.getLong(TOTAL_BYTES, 0L);
        try {
            JSONObject days = new JSONObject(prefs.getString(DAYS, "{}"));
            String today = today();
            JSONObject day = days.optJSONObject(today);
            if (day != null) {
                summary.todayFiles = day.optLong("files");
                summary.todayBytes = day.optLong("bytes");
            }
            Calendar cursor = Calendar.getInstance();
            for (int i = 0; i < 7; i++) {
                JSONObject bucket = days.optJSONObject(dayKey(cursor));
                if (bucket != null) {
                    summary.weekFiles += bucket.optLong("files");
                    summary.weekBytes += bucket.optLong("bytes");
                }
                cursor.add(Calendar.DAY_OF_MONTH, -1);
            }
        } catch (Exception ignored) {
            // Unreadable ledger: the totals above are still the truth.
        }
        return summary;
    }

    private static String today() {
        return dayKey(Calendar.getInstance());
    }

    private static String dayKey(Calendar at) {
        return String.format(Locale.US, "%04d-%02d-%02d",
                at.get(Calendar.YEAR), at.get(Calendar.MONTH) + 1, at.get(Calendar.DAY_OF_MONTH));
    }
}
