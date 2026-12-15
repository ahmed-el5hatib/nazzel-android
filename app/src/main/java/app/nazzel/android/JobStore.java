package app.nazzel.android;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * The queue on disk: one JSON file beside the app's own data.
 *
 * Every change is written straight through, because the case this exists for is
 * the process disappearing without warning. A file that cannot be read is kept
 * aside rather than overwritten, the same way the desktop queue repairs itself
 * instead of throwing away what someone had queued.
 */
public final class JobStore {

    private static final String FILE = "jobs.json";
    private static final int MAX_KEPT = 100;

    private static volatile JobStore instance;

    /** The queue is one object: the service writes it, the window reads it. */
    public static JobStore get(Context context) {
        if (instance == null) {
            synchronized (JobStore.class) {
                if (instance == null) instance = new JobStore(context.getApplicationContext());
            }
        }
        return instance;
    }

    private final File file;
    private final List<Job> jobs = new ArrayList<>();

    private JobStore(Context context) {
        this.file = new File(context.getApplicationContext().getFilesDir(), FILE);
        load();
    }

    public synchronized List<Job> all() {
        return new ArrayList<>(jobs);
    }

    public synchronized Job get(String id) {
        for (Job job : jobs) if (job.id.equals(id)) return job;
        return null;
    }

    public synchronized void add(Job job) {
        jobs.add(0, job);
        trim();
        save();
    }

    /**
     * The queue runs oldest first, so the last row in the list is the next one.
     * Promoting puts a job there; demoting puts it at the front, to run last.
     */
    public synchronized boolean promote(String id) {
        return relocate(id, jobs.size() - 1);
    }

    public synchronized boolean demote(String id) {
        return relocate(id, 0);
    }

    private boolean relocate(String id, int target) {
        int index = -1;
        for (int i = 0; i < jobs.size(); i += 1) {
            if (jobs.get(i).id.equals(id)) {
                index = i;
                break;
            }
        }
        if (index < 0) return false;
        if (target < 0 || target >= jobs.size() || target == index) return false;
        Job job = jobs.remove(index);
        jobs.add(target, job);
        save();
        return true;
    }

    /** Drops a row: the job is gone from the queue and from disk. */
    public synchronized void remove(String id) {
        for (int i = jobs.size() - 1; i >= 0; i -= 1) {
            if (jobs.get(i).id.equals(id)) jobs.remove(i);
        }
        save();
    }

    /**
     * Removes the rows that are over: done, failed, cancelled. A queued or running job
     * is work in progress, not history, and stays. Files are never touched here.
     */
    public synchronized int clearFinished() {
        List<Job> kept = new java.util.ArrayList<>();
        int removed = 0;
        for (Job job : all()) {
            boolean over = Job.DONE.equals(job.status) || Job.ERROR.equals(job.status)
                    || Job.CANCELED.equals(job.status);
            if (over) removed += 1;
            else kept.add(job);
        }
        if (removed > 0) {
            for (Job job : all()) {
                if (!kept.contains(job)) remove(job.id);
            }
        }
        return removed;
    }

    public synchronized Job nextQueued() {
        for (int i = jobs.size() - 1; i >= 0; i -= 1) {
            Job job = jobs.get(i);
            if (!Job.QUEUED.equals(job.status)) continue;
            if (job.notBefore > System.currentTimeMillis()) continue;
            return job;
        }
        return null;
    }

    public synchronized boolean hasActive() {
        for (Job job : jobs) {
            if (Job.RUNNING.equals(job.status) || Job.QUEUED.equals(job.status)) return true;
        }
        return false;
    }

    public synchronized void save() {
        JSONArray array = new JSONArray();
        for (Job job : jobs) {
            try {
                array.put(job.toJson());
            } catch (Exception ignored) {
                // A row that cannot be written is not worth losing the rest for.
            }
        }
        try {
            Files.write(file.toPath(), array.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            State.log("مش قادر أحفظ الطابور: " + e.getMessage());
        }
    }

    private void load() {
        if (!file.isFile()) return;
        try {
            String raw = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i += 1) {
                jobs.add(Job.fromJson(array.getJSONObject(i)));
            }
            // A job that was mid-flight when the process died is not lost: it goes
            // back to waiting, and yt-dlp continues the same partial file.
            for (Job job : jobs) {
                if (Job.RUNNING.equals(job.status)) {
                    job.status = Job.QUEUED;
                    job.percent = -1f;
                }
            }
        } catch (Exception e) {
            File broken = new File(file.getParentFile(), FILE + ".broken");
            //noinspection ResultOfMethodCallIgnored
            file.renameTo(broken);
            State.log("ملف الطابور كان تالف — اتحفظ جانبًا في " + broken.getName());
        }
    }

    private void trim() {
        int kept = 0;
        for (int i = 0; i < jobs.size(); i += 1) {
            Job job = jobs.get(i);
            if (job.isFinished()) {
                kept += 1;
                if (kept > MAX_KEPT) {
                    jobs.remove(i);
                    i -= 1;
                }
            }
        }
    }
}
