package app.nazzel.android;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Alarms do not survive a restart, so the ones for jobs he scheduled are armed
 * again when the phone comes back or when this app is updated.
 */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)
                || "android.intent.action.QUICKBOOT_POWERON".equals(action)) {
            Scheduler.armNext(context);
            Scheduler.armWatches(context);
            // The version check's alarm does not survive a restart either.
            UpdateCheckReceiver.arm(context);
        }
    }
}
