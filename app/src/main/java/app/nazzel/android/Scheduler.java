package app.nazzel.android;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

/**
 * A link he wants later, started by the phone's own alarm clock.
 *
 * A timer inside the app would die with the process, and a scheduled download
 * that silently never runs is worse than no schedule at all. So the soonest
 * waiting job gets one alarm, the alarm starts the queue, and the next one is
 * armed when the queue stops.
 *
 * The alarm is deliberately inexact: an exact alarm needs its own permission and
 * a dialog he did not ask for, and a scheduled download arriving a few minutes
 * late costs him nothing. The screen says so rather than pretending otherwise.
 */
public final class Scheduler {

    static final String ACTION_RUN = "app.nazzel.android.action.SCHEDULED";
    private static final int REQUEST_CODE = 41;

    private Scheduler() {}

    /** One alarm for the soonest scheduled job; cancelled when nothing is waiting. */
    public static void armNext(Context context) {
        AlarmManager alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarms == null) return;
        long now = System.currentTimeMillis();
        long soonest = Long.MAX_VALUE;
        for (Job job : JobStore.get(context).all()) {
            if (!Job.QUEUED.equals(job.status)) continue;
            if (job.notBefore > now && job.notBefore < soonest) soonest = job.notBefore;
        }
        PendingIntent pending = pending(context);
        if (soonest == Long.MAX_VALUE) {
            alarms.cancel(pending);
            return;
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, soonest, pending);
    }

    /**
     * The next look at what he follows. One alarm for the soonest due watch, and
     * a check re-arms the next one when it finishes.
     */
    public static void armWatches(Context context) {
        AlarmManager alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarms == null) return;
        WatchStore store = WatchStore.get(context);
        PendingIntent pending = watchPending(context);
        if (!store.hasEnabled()) {
            alarms.cancel(pending);
            return;
        }
        long now = System.currentTimeMillis();
        long due = store.nextDue();
        if (due <= 0L || due < now) due = now + 60_000L;
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, pending);
    }

    private static PendingIntent watchPending(Context context) {
        Intent intent = new Intent(context, WatchService.class).setAction(WatchService.ACTION_CHECK);
        return PendingIntent.getForegroundService(context, 42, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent pending(Context context) {
        Intent intent = new Intent(context, DownloadService.class).setAction(ACTION_RUN);
        return PendingIntent.getForegroundService(context, REQUEST_CODE, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** "7:30 م · 15/12" — the time he chose, in the words he would use for it. */
    static String describe(long millis) {
        java.util.Calendar at = java.util.Calendar.getInstance();
        at.setTimeInMillis(millis);
        int hour = at.get(java.util.Calendar.HOUR_OF_DAY);
        int minute = at.get(java.util.Calendar.MINUTE);
        int hour12 = hour % 12 == 0 ? 12 : hour % 12;
        String suffix = hour < 12 ? "ص" : "م";
        return String.format(java.util.Locale.US, "%d:%02d %s · %d/%d", hour12, minute, suffix,
                at.get(java.util.Calendar.DAY_OF_MONTH), at.get(java.util.Calendar.MONTH) + 1);
    }
}
