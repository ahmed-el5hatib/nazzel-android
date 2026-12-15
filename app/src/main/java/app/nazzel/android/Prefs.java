package app.nazzel.android;

import android.content.Context;
import android.content.SharedPreferences;

/** The app's own switches, kept where a phone expects them. */
public final class Prefs {

    private static final String FILE = "nazzel-settings";
    private static final String WIFI_ONLY = "wifiOnly";
    private static final String PLAYLIST_ARCHIVE = "playlistArchive";
    private static final String POSITION_PREFIX = "pos:";
    private static final String UPDATE_READY_PATH = "updateReadyPath";
    private static final String UPDATE_READY_HASH = "updateReadyHash";
    private static final String UPDATE_READY_VERSION = "updateReadyVersion";
    private static final String UPDATE_CHECKED_AT = "updateCheckedAt";
    private static final String ENGINE_UPDATED_AT = "engineUpdatedAt";
    private static final String ENGINE_STAMP = "engineStamp";
    private static final String UPDATE_NOTIFIED = "updateNotified";
    private static final String CHARGING_ONLY = "chargingOnly";
    private static final String PENDING_APK = "pendingApk";
    private static final String SUBTITLE_LANGS = "subtitleLangs";
    private static final String LOCK = "lock";
    private static final String TRANSCRIPT = "transcript";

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
    /** Wait for the charger as well as the network, when he asks for it. */
    public static boolean chargingOnly(Context context) {
        return prefs(context).getBoolean(CHARGING_ONLY, false);
    }

    public static void setChargingOnly(Context context, boolean value) {
        prefs(context).edit().putBoolean(CHARGING_ONLY, value).apply();
    }

    public static boolean playlistArchive(Context context) {
        return prefs(context).getBoolean(PLAYLIST_ARCHIVE, false);
    }

    public static void setPlaylistArchive(Context context, boolean value) {
        prefs(context).edit().putBoolean(PLAYLIST_ARCHIVE, value).apply();
    }

    /** A verified APK waiting for the installer: where it is, its hash, and which version it is. */
    public static void setUpdateReady(Context context, String path, String hash, String version) {
        prefs(context).edit()
                .putString(UPDATE_READY_PATH, path)
                .putString(UPDATE_READY_HASH, hash)
                .putString(UPDATE_READY_VERSION, version)
                .apply();
    }

    public static String updateReadyPath(Context context) {
        return prefs(context).getString(UPDATE_READY_PATH, "");
    }

    public static String updateReadyHash(Context context) {
        return prefs(context).getString(UPDATE_READY_HASH, "");
    }

    public static String updateReadyVersion(Context context) {
        return prefs(context).getString(UPDATE_READY_VERSION, "");
    }

    public static void clearUpdateReady(Context context) {
        prefs(context).edit()
                .remove(UPDATE_READY_PATH)
                .remove(UPDATE_READY_HASH)
                .remove(UPDATE_READY_VERSION)
                .apply();
    }

    /** When the release feed was last read, so the app asks at most a few times a day. */
    public static long updateCheckedAt(Context context) {
        return prefs(context).getLong(UPDATE_CHECKED_AT, 0L);
    }

    public static void setUpdateCheckedAt(Context context, long millis) {
        prefs(context).edit().putLong(UPDATE_CHECKED_AT, millis).apply();
    }

    /** Keep a readable transcript beside the download, as well as the subtitle track. */
    public static boolean transcript(Context context) {
        return prefs(context).getBoolean(TRANSCRIPT, false);
    }

    public static void setTranscript(Context context, boolean value) {
        prefs(context).edit().putBoolean(TRANSCRIPT, value).apply();
    }

    /** Ask for the phone's own fingerprint before the app opens. */
    public static boolean lock(Context context) {
        return prefs(context).getBoolean(LOCK, false);
    }

    public static void setLock(Context context, boolean value) {
        prefs(context).edit().putBoolean(LOCK, value).apply();
    }

    /** Which subtitle languages to fetch, as yt-dlp's --sub-langs value; empty means none. */
    public static String subtitleLangs(Context context) {
        return prefs(context).getString(SUBTITLE_LANGS, "");
    }

    public static void setSubtitleLangs(Context context, String value) {
        prefs(context).edit().putString(SUBTITLE_LANGS, value == null ? "" : value).apply();
    }

    /** When yt-dlp was last refreshed on its own, so it happens once a day, not on every open. */
    /** Which bundle was unpacked last, so a launch can tell "first time" from "already". */
    public static String engineStamp(Context context) {
        return prefs(context).getString(ENGINE_STAMP, "");
    }

    public static void setEngineStamp(Context context, String value) {
        prefs(context).edit().putString(ENGINE_STAMP, value).apply();
    }

    /** The version already announced by a notification, so it is announced once. */
    public static String updateNotified(Context context) {
        return prefs(context).getString(UPDATE_NOTIFIED, "");
    }

    public static void setUpdateNotified(Context context, String value) {
        prefs(context).edit().putString(UPDATE_NOTIFIED, value).apply();
    }

    /** The verified update waiting for the install permission, so it survives a restart. */
    public static String pendingApk(Context context) {
        return prefs(context).getString(PENDING_APK, "");
    }

    public static void setPendingApk(Context context, String path) {
        prefs(context).edit().putString(PENDING_APK, path).apply();
    }

    public static void clearPendingApk(Context context) {
        prefs(context).edit().remove(PENDING_APK).apply();
    }

    public static long engineUpdatedAt(Context context) {
        return prefs(context).getLong(ENGINE_UPDATED_AT, 0L);
    }

    public static void setEngineUpdatedAt(Context context, long millis) {
        prefs(context).edit().putLong(ENGINE_UPDATED_AT, millis).apply();
    }

    /** Where the player stopped in this file, in milliseconds. */
    public static long position(Context context, String uri) {
        return prefs(context).getLong(POSITION_PREFIX + uri, 0L);
    }

    public static void setPosition(Context context, String uri, long millis) {
        prefs(context).edit().putLong(POSITION_PREFIX + uri, Math.max(0L, millis)).apply();
    }
}
