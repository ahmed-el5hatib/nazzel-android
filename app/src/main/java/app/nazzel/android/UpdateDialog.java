package app.nazzel.android;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.File;
import java.util.Locale;

/**
 * The update screen: what is published, what is on this phone, and the one button
 * that moves it forward. It is a dialog like About, because it is a small, short
 * interruption, not a place he lives in.
 *
 * Every line it shows comes from a check that actually ran: a version is printed
 * only after the release was read, and the install button appears only after the
 * file on disk hashed to the published checksum.
 */
final class UpdateDialog {

    private UpdateDialog() {}

    static void show(Activity activity, Updater.Info known) {
        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(activity, 22);
        body.setPadding(pad, pad, pad, pad);
        body.setBackgroundResource(R.drawable.bg_card);

        LinearLayout titleRow = new LinearLayout(activity);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        ImageView icon = new ImageView(activity);
        icon.setImageResource(R.drawable.logo_mark);
        titleRow.addView(icon, new LinearLayout.LayoutParams(dp(activity, 40), dp(activity, 40)));

        TextView title = text(activity, activity.getString(R.string.update_title), 18f, R.color.text);
        title.setPadding(dp(activity, 10), 0, 0, 0);
        titleRow.addView(title);
        body.addView(titleRow);

        TextView versions = text(activity, "", 13f, R.color.muted);
        versions.setPadding(0, dp(activity, 12), 0, dp(activity, 4));
        body.addView(versions);

        TextView notes = text(activity, "", 12f, R.color.muted_2);
        notes.setPadding(0, dp(activity, 6), 0, dp(activity, 4));
        notes.setMaxLines(9);
        body.addView(notes);

        ProgressBar bar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgress(0);
        bar.setVisibility(View.GONE);
        LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 6));
        barParams.topMargin = dp(activity, 12);
        body.addView(bar, barParams);

        TextView status = text(activity, activity.getString(R.string.update_checking), 12.5f, R.color.muted);
        status.setPadding(0, dp(activity, 10), 0, 0);
        body.addView(status);

        Button action = new Button(activity);
        action.setAllCaps(false);
        action.setTextColor(activity.getColor(R.color.on_accent));
        action.setBackgroundResource(R.drawable.bg_primary);
        action.setStateListAnimator(null);
        action.setText(activity.getString(R.string.update_now));
        action.setVisibility(View.GONE);
        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 48));
        actionParams.topMargin = dp(activity, 14);
        body.addView(action, actionParams);

        Button close = new Button(activity);
        close.setText(activity.getString(R.string.close));
        close.setAllCaps(false);
        close.setTextColor(activity.getColor(R.color.text));
        close.setBackgroundResource(R.drawable.bg_ghost);
        close.setStateListAnimator(null);
        LinearLayout.LayoutParams closeParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 46));
        closeParams.topMargin = dp(activity, 8);
        close.setOnClickListener(view -> dialog.dismiss());
        body.addView(close, closeParams);

        dialog.setContentView(body);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dialog.show();

        // One holder so the three steps (check, download, install) can hand the
        // next one what it needs without re-reading anything.
        final Updater.Info[] info = {known};

        Runnable showVersions = () -> {
            String current = Updater.currentVersion(activity);
            String latest = info[0] == null || info[0].version.isEmpty()
                    ? "—" : info[0].version;
            versions.setText(activity.getString(R.string.update_current) + " " + current
                    + "   ·   " + activity.getString(R.string.update_latest) + " " + latest);
        };

        Runnable offerInstall = () -> {
            File ready = Updater.readyFile(activity);
            if (ready == null) return;
            status.setText(activity.getString(R.string.update_verified));
            action.setText(activity.getString(R.string.update_install));
            action.setVisibility(View.VISIBLE);
            bar.setVisibility(View.GONE);
            action.setOnClickListener(view -> {
                action.setEnabled(false);
                status.setText(activity.getString(R.string.update_verifying));
                String expected = Prefs.updateReadyHash(activity);
                new Thread(() -> {
                    boolean good = Updater.verify(ready, expected);
                    activity.runOnUiThread(() -> {
                        action.setEnabled(true);
                        if (!good) {
                            status.setText(activity.getString(R.string.update_bad_hash));
                            Prefs.clearUpdateReady(activity);
                            action.setVisibility(View.GONE);
                            return;
                        }
                        Updater.install(activity, ready);
                        status.setText(activity.getString(R.string.update_allow));
                    });
                }, "nazzel-update-verify").start();
            });
        };

        Runnable runCheck = () -> {
            status.setText(activity.getString(R.string.update_checking));
            action.setVisibility(View.GONE);
            new Thread(() -> {
                Updater.Info found = Updater.check(activity);
                activity.runOnUiThread(() -> {
                    info[0] = found;
                    showVersions.run();
                    if (found.error != null) {
                        status.setText(activity.getString(R.string.update_failed, found.error));
                        return;
                    }
                    if (found.notes != null && !found.notes.isEmpty()) notes.setText(found.notes);
                    if (!found.newer) {
                        status.setText(activity.getString(R.string.update_up_to_date));
                        return;
                    }
                    if (Updater.busy(activity)) {
                        status.setText(activity.getString(R.string.update_busy));
                        return;
                    }
                    String size = found.apkSize > 0
                            ? "  ·  " + String.format(Locale.US, "%.0f MB", found.apkSize / 1048576.0) : "";
                    status.setText(activity.getString(R.string.update_available) + size);
                    action.setText(activity.getString(R.string.update_now));
                    action.setVisibility(View.VISIBLE);
                    action.setOnClickListener(view -> {
                        if (Updater.busy(activity)) {
                            status.setText(activity.getString(R.string.update_busy));
                            return;
                        }
                        action.setEnabled(false);
                        bar.setVisibility(View.VISIBLE);
                        bar.setProgress(0);
                        status.setText(activity.getString(R.string.update_downloading));
                        new Thread(() -> {
                            try {
                                Updater.download(activity, found, (percent, done, total) ->
                                        activity.runOnUiThread(() -> {
                                            if (percent >= 0) {
                                                bar.setIndeterminate(false);
                                                bar.setProgress(percent);
                                                status.setText(activity.getString(R.string.update_downloading)
                                                        + " " + percent + "%");
                                            } else {
                                                bar.setIndeterminate(true);
                                            }
                                        }));
                                activity.runOnUiThread(() -> {
                                    action.setEnabled(true);
                                    offerInstall.run();
                                });
                            } catch (Exception e) {
                                String message = e.getMessage() == null ? e.toString() : e.getMessage();
                                activity.runOnUiThread(() -> {
                                    action.setEnabled(true);
                                    bar.setVisibility(View.GONE);
                                    status.setText("busy".equals(message)
                                            ? activity.getString(R.string.update_busy)
                                            : ("checksum mismatch".equals(message)
                                            ? activity.getString(R.string.update_bad_hash)
                                            : activity.getString(R.string.update_failed, message)));
                                });
                            }
                        }, "nazzel-update-download").start();
                    });
                });
            }, "nazzel-update-check").start();
        };

        showVersions.run();
        // A file already downloaded and verified earlier is offered before any network call.
        if (Updater.readyFile(activity) != null && (known == null || known.newer)) {
            offerInstall.run();
        } else {
            runCheck.run();
        }
    }

    private static TextView text(Activity activity, String value, float size, int colour) {
        TextView view = new TextView(activity);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(activity.getColor(colour));
        return view;
    }

    private static int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
