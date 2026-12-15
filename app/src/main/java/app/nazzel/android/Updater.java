package app.nazzel.android;

import android.app.Activity;
import android.content.Context;
import android.app.PendingIntent;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;

import androidx.core.content.FileProvider;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Locale;

/**
 * The app updates itself from its own GitHub releases, because there is no store.
 *
 * Three separate facts are checked, and none of them is assumed:
 * the newest published tag, the checksum published beside the APK, and the
 * Android permission that lets this app hand an APK to the installer. A download
 * that fails the checksum is deleted rather than offered, and nothing is offered
 * at all while a download of his own is running.
 */
public final class Updater {

    static final String REPO = "ahmed-el5hatib/nazzel-android";
    static final String API = "https://api.github.com/repos/" + REPO + "/releases/latest";
    static final String LATEST_PAGE = "https://github.com/" + REPO + "/releases/latest";
    static final String ASSET = "nazzel-android.apk";
    static final String SHA_ASSET = "nazzel-android.apk.sha256";
    static final String DOWNLOAD_BASE = "https://github.com/" + REPO + "/releases/download/";
    /** The same fixed names the QR code points at, so the fallback needs no tag. */
    static final String STABLE_APK = "https://github.com/" + REPO + "/releases/latest/download/" + ASSET;
    static final String STABLE_SHA = "https://github.com/" + REPO + "/releases/latest/download/" + SHA_ASSET;

    private static final int CONNECT_TIMEOUT = 15000;
    private static final int READ_TIMEOUT = 30000;

    /** Held between "allow unknown sources" and coming back, so the install continues on its own. */
    private static File pendingApk;

    private Updater() {}

    public static final class Info {
        public String tag = "";
        public String version = "";
        public String current = "";
        public String apkUrl = STABLE_APK;
        public String shaUrl = STABLE_SHA;
        public long apkSize = 0L;
        public String notes = "";
        /** How the newest version was established: the releases API, or the redirect of /releases/latest. */
        public String source = "api";
        public boolean newer = false;
        public String error;
    }

    public interface Progress {
        void onProgress(int percent, long done, long total);
    }

    public static String currentVersion(Context context) {
        try {
            return context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "0";
        }
    }

    /** Is a download of his own running right now? Then the update waits its turn. */
    public static boolean busy(Context context) {
        return State.status == State.RUNNING || JobStore.get(context).hasActive();
    }

    /** Reads the newest published release and says whether it is newer than this build. */
    public static Info check(Context context) {
        Info info = new Info();
        info.current = currentVersion(context);
        String apiError = null;
        try {
            JSONObject release = new JSONObject(getText(API + "?cb=" + System.currentTimeMillis()));
            info.tag = release.optString("tag_name", "");
            info.version = strip(info.tag);
            info.notes = shorten(release.optString("body", ""), 600);
            JSONArray assets = release.optJSONArray("assets");
            if (assets != null) {
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject asset = assets.getJSONObject(i);
                    String name = asset.optString("name", "");
                    if (ASSET.equals(name)) {
                        info.apkUrl = asset.optString("browser_download_url", STABLE_APK);
                        info.apkSize = asset.optLong("size", 0L);
                    } else if (SHA_ASSET.equals(name)) {
                        info.shaUrl = asset.optString("browser_download_url", STABLE_SHA);
                    }
                }
            }
            if (info.version.isEmpty()) throw new IOException("no tag in the release");
            info.source = "api";
        } catch (Exception e) {
            apiError = e.getMessage() == null ? e.toString() : e.getMessage();
            // The API is rate limited without a token; the tag is also visible as the
            // redirect target of /releases/latest, and the asset names never change.
            try {
                String tag = latestTag();
                if (tag == null || tag.isEmpty()) throw new IOException("no tag in the redirect");
                info.tag = tag;
                info.version = strip(tag);
                info.apkUrl = DOWNLOAD_BASE + tag + "/" + ASSET;
                info.shaUrl = DOWNLOAD_BASE + tag + "/" + SHA_ASSET;
                info.source = "redirect";
                info.notes = "";
            } catch (Exception fallbackError) {
                info.error = apiError;
                return info;
            }
        }
        info.newer = isNewer(info.version, info.current);
        return info;
    }

    /**
     * Downloads the APK, hashing as it writes, and keeps the file only if the hash is
     * the one published with that release. Returns the verified file.
     */
    public static File download(Context context, Info info, Progress progress) throws Exception {
        if (busy(context)) throw new IOException("busy");
        // Files, not cache: a 113 MB download sitting in the cache is exactly what the
        // system clears when it wants room, and an installer handed a half-deleted file
        // says the file is invalid.
        File dir = new File(context.getFilesDir(), "updates");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot create " + dir);
        clearOld(dir, info.version);

        String expected = firstToken(getText(info.shaUrl)).toLowerCase(Locale.US);
        if (expected.length() != 64) throw new IOException("checksum file looks wrong");

        File target = new File(dir, "nazzel-android-" + (info.version.isEmpty() ? "latest" : info.version) + ".apk");
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        HttpURLConnection connection = open(info.apkUrl);
        long total = connection.getContentLengthLong();
        if (total <= 0) total = info.apkSize;
        try (InputStream in = connection.getInputStream();
             FileOutputStream out = new FileOutputStream(target)) {
            byte[] buffer = new byte[64 * 1024];
            long done = 0L;
            long lastReport = 0L;
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
                digest.update(buffer, 0, read);
                done += read;
                long now = System.currentTimeMillis();
                if (now - lastReport > 250L) {
                    lastReport = now;
                    if (progress != null) {
                        progress.onProgress(total > 0 ? (int) (done * 100L / total) : -1, done, total);
                    }
                }
            }
            out.flush();
        } catch (Exception e) {
            target.delete();
            throw e;
        } finally {
            connection.disconnect();
        }

        if (total > 0 && target.length() != total) {
            target.delete();
            throw new IOException("size mismatch: got " + target.length() + " of " + total);
        }
        if (!looksLikeApk(target)) {
            target.delete();
            throw new IOException("not an apk");
        }
        String actual = hex(digest.digest());
        if (!actual.equals(expected)) {
            target.delete();
            throw new IOException("checksum mismatch");
        }
        Prefs.setUpdateReady(context, target.getAbsolutePath(), actual, info.version);
        return target;
    }

    /** True when the file on disk still hashes to the published value. */
    public static boolean verify(File apk, String expected) {
        try {
            if (apk == null || !apk.isFile()) return false;
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream in = new java.io.FileInputStream(apk)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = in.read(buffer)) > 0) digest.update(buffer, 0, read);
            }
            return hex(digest.digest()).equals(expected.toLowerCase(Locale.US));
        } catch (Exception e) {
            return false;
        }
    }

    public static String publishedChecksum(String shaUrl) {
        try {
            return firstToken(getText(shaUrl)).toLowerCase(Locale.US);
        } catch (Exception e) {
            return "";
        }
    }

    /** The file downloaded earlier and verified, if it is still there. */
    public static File readyFile(Context context) {
        String path = Prefs.updateReadyPath(context);
        if (path == null || path.isEmpty()) return null;
        File file = new File(path);
        return file.isFile() ? file : null;
    }

    /**
     * Hands the verified APK to Android's installer. If this app is not yet allowed
     * to install packages, the settings screen for exactly that switch opens first,
     * and the install continues when he comes back.
     */
    public static void install(Activity activity, File apk) {
        if (apk == null || !apk.isFile()) return;
        // What is in the file, not what the release page said it was: an older build
        // handed to the installer is a wasted download and a confusing dialog.
        android.content.pm.PackageInfo archived = null;
        try {
            archived = activity.getPackageManager().getPackageArchiveInfo(apk.getAbsolutePath(), 0);
        } catch (Throwable ignored) {
            // An unreadable archive falls through to the zip check below.
        }
        if (archived != null) {
            long installed = 0L;
            try {
                installed = activity.getPackageManager()
                        .getPackageInfo(activity.getPackageName(), 0).getLongVersionCode();
            } catch (Throwable ignored) {
                // Unknown installed version: the archive check alone has to do.
            }
            if (archived.getLongVersionCode() <= installed) {
                apk.delete();
                Prefs.clearUpdateReady(activity);
                android.widget.Toast.makeText(activity,
                        activity.getString(R.string.update_already_newest),
                        android.widget.Toast.LENGTH_LONG).show();
                return;
            }
        }
        // Last look before Android sees it: an APK is a zip, and a file that is not one
        // is a download that went wrong, not something to hand to the installer.
        if (!looksLikeApk(apk)) {
            apk.delete();
            Prefs.clearUpdateReady(activity);
            android.widget.Toast.makeText(activity, activity.getString(R.string.update_file_bad),
                    android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        if (!activity.getPackageManager().canRequestPackageInstalls()) {
            // The switch Android requires before any app may install anything. Ask for it
            // in words first, then open exactly that switch, and remember the file so the
            // install finishes when he comes back even if this process was killed while he
            // was away in Settings.
            pendingApk = apk;
            Prefs.setPendingApk(activity, apk.getAbsolutePath());
            State.log("محتاج إذن تركيب التطبيقات — بنفتح شاشته.");
            new android.app.AlertDialog.Builder(activity)
                    .setTitle(activity.getString(R.string.update_need_sources_title))
                    .setMessage(activity.getString(R.string.update_need_sources))
                    .setNegativeButton(activity.getString(R.string.cancel), null)
                    .setPositiveButton(activity.getString(R.string.update_need_sources_open),
                            (dialog, which) -> openUnknownSourcesSetting(activity))
                    .show();
            return;
        }
        // The session API, not ACTION_VIEW on a provider URI: the installer reads the
        // bytes itself from a stream this app opens, so nothing depends on a URI grant
        // surviving a trip through another app's process. That grant is the piece that
        // produces "the package appears to be invalid" when it does not survive.
        try {
            installWithSession(activity, apk);
            return;
        } catch (Throwable t) {
            State.log("جلسة التثبيت ما اشتغلتش — بنجرّب الطريقة القديمة: "
                    + (t.getMessage() == null ? t.toString() : t.getMessage()));
        }
        Uri uri = FileProvider.getUriForFile(activity,
                activity.getPackageName() + ".fileprovider", apk);
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, "application/vnd.android.package-archive");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        activity.startActivity(intent);
    }

    /** Streams the verified file into an installer session and commits it. */
    private static void installWithSession(Activity activity, File apk) throws Exception {
        android.content.pm.PackageInstaller installer =
                activity.getPackageManager().getPackageInstaller();
        android.content.pm.PackageInstaller.SessionParams params =
                new android.content.pm.PackageInstaller.SessionParams(
                        android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(activity.getPackageName());
        int sessionId = installer.createSession(params);
        android.content.pm.PackageInstaller.Session session = installer.openSession(sessionId);
        try (java.io.InputStream in = new java.io.FileInputStream(apk);
             java.io.OutputStream out = session.openWrite("nazzel.apk", 0, apk.length())) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) > 0) out.write(buffer, 0, read);
            session.fsync(out);
        }
        Intent result = new Intent(activity, InstallResultReceiver.class);
        PendingIntent pending = PendingIntent.getBroadcast(activity, 91, result,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        session.commit(pending.getIntentSender());
        session.close();
    }

    /** An APK starts with the zip signature; anything else is not one. */
    static boolean looksLikeApk(File file) {
        try (java.io.FileInputStream in = new java.io.FileInputStream(file)) {
            byte[] head = new byte[4];
            if (in.read(head) != 4) return false;
            return head[0] == 'P' && head[1] == 'K' && head[2] == 3 && head[3] == 4;
        } catch (Exception e) {
            return false;
        }
    }

    /** The system screen for "install unknown apps", for this package only. */
    private static void openUnknownSourcesSetting(Activity activity) {
        try {
            Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.getPackageName()));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(intent);
        } catch (Exception e) {
            // Some phones hide that screen; the app's own details page has the switch too.
            try {
                Intent details = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + activity.getPackageName()));
                details.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                activity.startActivity(details);
            } catch (Exception ignored) {
                android.widget.Toast.makeText(activity,
                        activity.getString(R.string.update_need_sources),
                        android.widget.Toast.LENGTH_LONG).show();
            }
        }
    }

    /**
     * Called when the window comes back: finishes an install that was waiting on the
     * permission. The file is remembered on disk, not in a field, because going to
     * Settings can outlive this process.
     */
    public static boolean resumePending(Activity activity) {
        File apk = pendingApk;
        if (apk == null) {
            String path = Prefs.pendingApk(activity);
            if (path == null || path.isEmpty()) return false;
            File remembered = new File(path);
            apk = remembered.isFile() ? remembered : null;
            if (apk == null) {
                Prefs.clearPendingApk(activity);
                return false;
            }
        }
        if (!activity.getPackageManager().canRequestPackageInstalls()) return false;
        pendingApk = null;
        Prefs.clearPendingApk(activity);
        State.log("الإذن اتفتح — بنكمّل التثبيت.");
        install(activity, apk);
        return true;
    }

    // ---- version arithmetic -------------------------------------------------

    static boolean isNewer(String candidate, String current) {
        int[] a = numbers(candidate);
        int[] b = numbers(current);
        int length = Math.max(a.length, b.length);
        for (int i = 0; i < length; i++) {
            int left = i < a.length ? a[i] : 0;
            int right = i < b.length ? b[i] : 0;
            if (left != right) return left > right;
        }
        return false;
    }

    private static int[] numbers(String version) {
        String clean = strip(version);
        String[] parts = clean.split("\\.");
        int[] out = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            int value = 0;
            int end = 0;
            while (end < parts[i].length() && Character.isDigit(parts[i].charAt(end))) end++;
            if (end > 0) {
                try {
                    value = Integer.parseInt(parts[i].substring(0, end));
                } catch (NumberFormatException ignored) {
                    value = 0;
                }
            }
            out[i] = value;
        }
        return out;
    }

    static String strip(String tag) {
        if (tag == null) return "";
        String clean = tag.trim();
        while (clean.startsWith("v") || clean.startsWith("V")) clean = clean.substring(1);
        return clean;
    }

    // ---- HTTP ---------------------------------------------------------------

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(CONNECT_TIMEOUT);
        connection.setReadTimeout(READ_TIMEOUT);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent", "nazzel-android");
        connection.setRequestProperty("Accept", "application/vnd.github+json");
        // GitHub answers these from a CDN that can be minutes behind a release, and a
        // stale "latest" is what tells him he is up to date when he is not.
        connection.setRequestProperty("Cache-Control", "no-cache, no-store");
        connection.setRequestProperty("Pragma", "no-cache");
        int code = connection.getResponseCode();
        if (code < 200 || code >= 300) {
            connection.disconnect();
            throw new IOException("HTTP " + code + " from " + url);
        }
        return connection;
    }

    private static String getText(String url) throws IOException {
        HttpURLConnection connection = open(url);
        try (InputStream in = connection.getInputStream()) {
            java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
            byte[] chunk = new byte[16 * 1024];
            int read;
            while ((read = in.read(chunk)) > 0) buffer.write(chunk, 0, read);
            return buffer.toString("UTF-8");
        } finally {
            connection.disconnect();
        }
    }

    /** Where /releases/latest points, which is the tag, without spending an API call. */
    private static String latestTag() throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(
                LATEST_PAGE + "?cb=" + System.currentTimeMillis()).openConnection();
        connection.setConnectTimeout(CONNECT_TIMEOUT);
        connection.setReadTimeout(READ_TIMEOUT);
        connection.setInstanceFollowRedirects(false);
        connection.setRequestProperty("User-Agent", "nazzel-android");
        try {
            int code = connection.getResponseCode();
            String location = connection.getHeaderField("Location");
            if (location == null || location.isEmpty()) throw new IOException("HTTP " + code + ", no redirect");
            int at = location.lastIndexOf("/tag/");
            if (at < 0) throw new IOException("no tag in " + location);
            return location.substring(at + "/tag/".length());
        } finally {
            connection.disconnect();
        }
    }

    private static String firstToken(String text) {
        if (text == null) return "";
        String[] parts = text.trim().split("\\s+");
        return parts.length == 0 ? "" : parts[0];
    }

    private static String hex(byte[] bytes) {
        StringBuilder out = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) out.append(String.format(Locale.US, "%02x", value));
        return out.toString();
    }

    private static String shorten(String text, int limit) {
        if (text == null) return "";
        String clean = text.replace("\r", "").trim();
        return clean.length() <= limit ? clean : clean.substring(0, limit) + "…";
    }

    private static void clearOld(File dir, String keepVersion) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File file : files) {
            if (file.getName().endsWith(".apk") && !file.getName().contains(keepVersion)) file.delete();
        }
    }
}
