package app.nazzel.android;

import android.content.Context;
import android.content.SharedPreferences;

/** The app's own switches, kept where a phone expects them. */
public final class Prefs {

    private static final String FILE = "nazzel-settings";
    private static final String WIFI_ONLY = "wifiOnly";
    private static final String PLAYLIST_ARCHIVE = "playlistArchive";
    private static final String POSITION_PREFIX = "pos:";

    private Prefs() {}

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    /** Only download on Wi-Fi; a job added on mobile data waits instead of spending his data. */
    public static boolean wifiOnly(Context context) {
        return prefs(context).getBoolean(WIFI_ONLY, false);
    }

    public static void setWifiOnly(Context context, boolean value) {
        prefs(context).edit().putBoolean(WIFI_ONLY, value).apply();
    }

    /** A finished playlist becomes one zip named after it, the way the desktop switch does. */
    public static boolean playlistArchive(Context context) {
        return prefs(context).getBoolean(PLAYLIST_ARCHIVE, false);
    }

    public static void setPlaylistArchive(Context context, boolean value) {
        prefs(context).edit().putBoolean(PLAYLIST_ARCHIVE, value).apply();
    }

    /** Where the player stopped in this file, in milliseconds. */
    public static long position(Context context, String uri) {
        return prefs(context).getLong(POSITION_PREFIX + uri, 0L);
    }

    public static void setPosition(Context context, String uri, long millis) {
        prefs(context).edit().putLong(POSITION_PREFIX + uri, Math.max(0L, millis)).apply();
    }
}
