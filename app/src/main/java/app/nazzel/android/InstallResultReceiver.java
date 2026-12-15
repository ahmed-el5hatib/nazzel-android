package app.nazzel.android;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;

/**
 * What the installer said.
 *
 * A session commit answers here rather than in a dialog, so a refusal is written where it
 * can be read instead of vanishing with the installer window.
 */
public class InstallResultReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1);
        String message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(confirm);
            }
            return;
        }
        if (status == PackageInstaller.STATUS_SUCCESS) {
            State.log("التحديث اتثبت.");
        } else {
            State.log("التحديث ما اتثبتش: " + status + " " + message);
            android.widget.Toast.makeText(context,
                    context.getString(R.string.update_install_refused, String.valueOf(status)),
                    android.widget.Toast.LENGTH_LONG).show();
        }
    }
}
