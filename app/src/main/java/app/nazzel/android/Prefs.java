package app.nazzel.android;

import android.content.Context;
import android.content.SharedPreferences;

/** The app's own switches, kept where a phone expects them. */
public final class Prefs {

    private static final String FILE = "nazzel-settings";
    private static final String WIFI_ONLY = "wifiOnly";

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
}
