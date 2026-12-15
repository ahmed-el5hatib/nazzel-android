package app.nazzel.android;

import android.content.Context;

import org.json.JSONArray;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** The followed channels and playlists, on disk, surviving restarts. */
public final class WatchStore {

    private static final String FILE = "watches.json";
    private static volatile WatchStore instance;

    private final File file;
    private final List<Watch> watches = new ArrayList<>();

    private WatchStore(Context context) {
        this.file = new File(context.getApplicationContext().getFilesDir(), FILE);
        load();
    }

    public static WatchStore get(Context context) {
        if (instance == null) {
            synchronized (WatchStore.class) {
                if (instance == null) instance = new WatchStore(context);
            }
        }
        return instance;
    }

    public synchronized List<Watch> all() {
        return new ArrayList<>(watches);
    }

    public synchronized Watch get(String id) {
        for (Watch watch : watches) if (watch.id.equals(id)) return watch;
        return null;
    }

    public synchronized void add(Watch watch) {
        watches.add(0, watch);
        save();
    }

    public synchronized void remove(String id) {
        for (int i = watches.size() - 1; i >= 0; i -= 1) {
            if (watches.get(i).id.equals(id)) watches.remove(i);
        }
        save();
    }

    public synchronized boolean hasEnabled() {
        for (Watch watch : watches) if (watch.enabled) return true;
        return false;
    }

    /** The soonest moment any enabled watch is due, or 0 when nothing is followed. */
    public synchronized long nextDue() {
        long soonest = 0L;
        for (Watch watch : watches) {
            if (!watch.enabled) continue;
            long due = watch.lastCheck + watch.intervalHours * 3600_000L;
            if (soonest == 0L || due < soonest) soonest = due;
        }
        return soonest;
    }

    public synchronized void save() {
        JSONArray array = new JSONArray();
        for (Watch watch : watches) {
            try {
                array.put(watch.toJson());
            } catch (Exception ignored) {
                // A watch that cannot be written is not worth failing the others over.
            }
        }
        try {
            file.getParentFile().mkdirs();
            File tmp = new File(file.getParentFile(), FILE + ".tmp");
            Files.write(tmp.toPath(), array.toString().getBytes(StandardCharsets.UTF_8));
            if (!tmp.renameTo(file)) {
                Files.write(file.toPath(), array.toString().getBytes(StandardCharsets.UTF_8));
                tmp.delete();
            }
        } catch (Exception ignored) {
            // Nothing here is worth crashing the app for.
        }
    }

    private void load() {
        try {
            if (!file.isFile()) return;
            String raw = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            watches.addAll(Watch.listFrom(new JSONArray(raw)));
        } catch (Exception ignored) {
            // An unreadable file starts empty rather than taking the app down.
        }
    }
}
