package app.nazzel.android;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * What the download is doing right now, in one place the window can read.
 *
 * The service writes it, the screen polls it. A desktop app would push an event
 * through IPC; on Android the service and the activity are in the same process,
 * so a small volatile holder is the honest version of the same thing, and it
 * survives the activity being closed and opened again mid-download.
 */
public final class State {

    public static final int IDLE = 0;
    public static final int RUNNING = 1;
    public static final int DONE = 2;
    public static final int ERROR = 3;
    public static final int CANCELED = 4;

    public static volatile int status = IDLE;
    public static volatile float percent = -1f;
    public static volatile long etaSeconds = -1L;
    public static volatile String message = "";
    public static volatile String title = "";
    public static volatile String error = "";
    public static volatile int fileCount = 0;

    private static final int LOG_LINES = 40;
    private static final ArrayDeque<String> LOG = new ArrayDeque<>();

    private State() {}

    public static synchronized void log(String line) {
        if (line == null) return;
        String clean = line.trim();
        if (clean.isEmpty()) return;
        LOG.addLast(clean);
        while (LOG.size() > LOG_LINES) LOG.removeFirst();
    }

    public static synchronized List<String> logTail(int count) {
        List<String> all = new ArrayList<>(LOG);
        int from = Math.max(0, all.size() - count);
        return all.subList(from, all.size());
    }

    public static synchronized void resetForNewJob(String url) {
        LOG.clear();
        status = RUNNING;
        percent = -1f;
        etaSeconds = -1L;
        message = "";
        error = "";
        title = url;
        fileCount = 0;
    }
}
