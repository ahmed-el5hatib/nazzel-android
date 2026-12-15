package app.nazzel.android;

import android.content.Context;

import com.yausername.youtubedl_android.YoutubeDL;
import com.yausername.youtubedl_android.YoutubeDLRequest;
import com.yausername.youtubedl_android.YoutubeDLResponse;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * What a playlist link holds, read before anything is queued.
 *
 * The complaint this answers is exact: a playlist download brought him
 * everything whether or not he wanted some of it. So the list is read first with
 * yt-dlp's flat mode (titles, durations and thumbnails, no media), he picks, and
 * only the picked positions are handed to the real download as --playlist-items.
 */
public final class Playlist {

    /** One entry, as the flat listing describes it. Nothing here is guessed. */
    public static final class Item {
        public String id = "";
        public String title = "";
        public String url = "";
        public double duration = -1d;
        /** Null when the extractor published no thumbnail and the id is not a YouTube one. */
        public String thumbnail;
        /** Only when the listing itself carried one; otherwise -1 and the screen says nothing. */
        public long sizeApprox = -1L;
    }

    public static final class Listing {
        public String title = "";
        /** How many the playlist says it holds, or -1 when the listing did not say. */
        public int total = -1;
        public String url = "";
        public final List<Item> items = new ArrayList<>();
        public String error;
    }

    /** The listing on screen, so a long playlist never has to ride inside an Intent. */
    static volatile Listing current;

    private Playlist() {}

    /** Reads the list. Runs off the main thread; the caller shows the wait. */
    public static Listing read(Context context, String url) {
        Listing listing = new Listing();
        listing.url = url;
        try {
            Engine.ensureReady(context);
            YoutubeDLRequest request = new YoutubeDLRequest(url);
            request.addOption("--flat-playlist");
            request.addOption("--dump-single-json");
            request.addOption("--no-warnings");
            request.addOption("--ignore-errors");
            // A listing is a menu, not an archive: a few hundred is plenty to choose from.
            request.addOption("--playlist-end", "500");
            YoutubeDLResponse response = YoutubeDL.getInstance().execute(request);
            listing.title = parse(response.getOut(), listing);
            if (listing.items.isEmpty()) {
                // An empty listing and a refused listing look the same from here, so
                // yt-dlp's own words decide which one to say.
                String err = response.getErr();
                listing.error = err == null || err.trim().isEmpty()
                        ? "القائمة فاضية أو الرابط مش قائمة"
                        : Errors.translate(err).text;
            }
        } catch (Throwable t) {
            listing.error = Errors.translate(t.getMessage() == null ? t.toString() : t.getMessage()).text;
        }
        current = listing;
        return listing;
    }

    private static String parse(String out, Listing listing) throws Exception {
        if (out == null || out.trim().isEmpty()) return "";
        String text = out.trim();
        int start = text.indexOf('{');
        if (start < 0) return "";
        JSONObject root = new JSONObject(text.substring(start));
        String title = root.optString("title", "");
        listing.total = root.optInt("playlist_count", -1);
        JSONArray entries = root.optJSONArray("entries");
        if (entries == null) {
            Item single = item(root);
            if (single != null) listing.items.add(single);
            return title;
        }
        for (int i = 0; i < entries.length(); i++) {
            JSONObject entry = entries.optJSONObject(i);
            if (entry == null) continue;
            Item item = item(entry);
            if (item != null) listing.items.add(item);
        }
        return title;
    }

    private static Item item(JSONObject entry) {
        String id = entry.optString("id", "");
        String title = entry.optString("title", "");
        if (title.isEmpty() && id.isEmpty()) return null;
        Item item = new Item();
        item.id = id;
        item.title = title.isEmpty() ? id : title;
        item.url = entry.optString("webpage_url", entry.optString("url", ""));
        item.duration = entry.optDouble("duration", -1d);
        item.sizeApprox = entry.optLong("filesize_approx", entry.optLong("filesize", -1L));
        item.thumbnail = thumbnailOf(entry, id);
        return item;
    }

    /**
     * A thumbnail when the listing published one, and otherwise the public still
     * for a YouTube id, which is the same picture the site shows. Anything else
     * gets no thumbnail rather than a made-up address.
     */
    private static String thumbnailOf(JSONObject entry, String id) {
        JSONArray thumbs = entry.optJSONArray("thumbnails");
        if (thumbs != null && thumbs.length() > 0) {
            JSONObject last = thumbs.optJSONObject(thumbs.length() - 1);
            if (last != null) {
                String url = last.optString("url", "");
                if (!url.isEmpty()) return url;
            }
        }
        String direct = entry.optString("thumbnail", "");
        if (!direct.isEmpty()) return direct;
        if (id != null && id.matches("[A-Za-z0-9_-]{11}")) {
            return "https://i.ytimg.com/vi/" + id + "/mqdefault.jpg";
        }
        return null;
    }

    /**
     * The selected positions as yt-dlp's own --playlist-items value: 1-based,
     * consecutive runs folded into a-b, so a whole list is "1-40", not forty numbers.
     */
    static String itemsSpec(boolean[] selected) {
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < selected.length) {
            if (!selected[i]) {
                i++;
                continue;
            }
            int from = i;
            while (i + 1 < selected.length && selected[i + 1]) i++;
            int to = i;
            if (out.length() > 0) out.append(',');
            out.append(from + 1);
            if (to > from) out.append('-').append(to + 1);
            i++;
        }
        return out.toString();
    }

    static String duration(double seconds) {
        if (seconds < 0) return "";
        long total = Math.round(seconds);
        long hours = total / 3600;
        long minutes = (total % 3600) / 60;
        long secs = total % 60;
        if (hours > 0) return String.format(Locale.US, "%d:%02d:%02d", hours, minutes, secs);
        return String.format(Locale.US, "%d:%02d", minutes, secs);
    }

    static String humanBytes(long bytes) {
        if (bytes <= 0) return "";
        double mb = bytes / 1048576.0;
        if (mb < 1024) return String.format(Locale.US, "%.0f MB", mb);
        return String.format(Locale.US, "%.1f GB", mb / 1024.0);
    }
}
