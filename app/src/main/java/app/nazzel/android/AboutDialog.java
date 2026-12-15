package app.nazzel.android;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * The desktop app's About, with the same words and the same two links.
 *
 * It is a dialog rather than a screen because that is what it is on desktop, and
 * the links leave for the real browser: nothing here opens a WebView, so a link
 * goes where the phone's own browser would take it.
 */
final class AboutDialog {

    /** The only external addresses this app opens, the same two the desktop app allows. */
    /** His number, in the form a dialer wants. */
    private static final String PHONE = "+201094929531";

    private static final String[][] LINKS = {
            {"github.com/ahmed-el5hatib", "https://github.com/ahmed-el5hatib"},
            {"linkedin.com/in/el5hatib", "https://www.linkedin.com/in/el5hatib"}
    };

    private AboutDialog() {}

    static void show(Activity activity) {
        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(activity, 22);
        body.setPadding(pad, pad, pad, pad);
        body.setBackgroundResource(R.drawable.bg_card);

        LinearLayout nameRow = new LinearLayout(activity);
        nameRow.setOrientation(LinearLayout.HORIZONTAL);
        nameRow.setGravity(Gravity.CENTER_VERTICAL);

        ImageView icon = new ImageView(activity);
        icon.setImageResource(R.drawable.logo_mark);
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(activity, 48), dp(activity, 48));
        icon.setAdjustViewBounds(true);
        nameRow.addView(icon, iconParams);

        TextView name = new TextView(activity);
        name.setText("Nazzel  ·  نزّل");
        name.setTextColor(activity.getColor(R.color.text));
        name.setTextSize(18f);
        name.setPadding(dp(activity, 10), 0, 0, 0);
        nameRow.addView(name);
        body.addView(nameRow);

        TextView about = text(activity, activity.getString(R.string.about_body), 13f, R.color.muted);
        about.setPadding(0, dp(activity, 12), 0, dp(activity, 6));
        body.addView(about);

        addRow(activity, body, activity.getString(R.string.about_version), versionName(activity));
        addRow(activity, body, activity.getString(R.string.about_license), "GPL-3.0");
        addRow(activity, body, activity.getString(R.string.about_engine),
                "yt-dlp " + (Engine.version() == null ? "—" : Engine.version())
                        + (Engine.hasFfmpeg() ? " · ffmpeg" : ""));
        addRow(activity, body, activity.getString(R.string.about_built_with), "Java, Android SDK");
        addRow(activity, body, activity.getString(R.string.about_by), activity.getString(R.string.about_by_name));

        // His number, tappable: it opens the dialer with it filled in, never a call on its own.
        TextView phone = text(activity, activity.getString(R.string.about_phone) + "  " + PHONE, 12.5f, R.color.accent);
        phone.setPadding(0, dp(activity, 6), 0, dp(activity, 2));
        phone.setOnClickListener(view -> {
            try {
                activity.startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + PHONE)));
            } catch (Exception e) {
                Toast.makeText(activity, PHONE, Toast.LENGTH_LONG).show();
            }
        });
        body.addView(phone);

        for (String[] link : LINKS) {
            Button open = new Button(activity);
            open.setText(link[0]);
            open.setAllCaps(false);
            open.setTextSize(12.5f);
            open.setTextColor(activity.getColor(R.color.accent));
            open.setBackgroundResource(R.drawable.bg_ghost);
            open.setStateListAnimator(null);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 44));
            params.topMargin = dp(activity, 8);
            open.setOnClickListener(view -> openInBrowser(activity, link[1]));
            body.addView(open, params);
        }

        Button close = new Button(activity);
        close.setText(activity.getString(R.string.close));
        close.setAllCaps(false);
        close.setTextColor(activity.getColor(R.color.text));
        close.setBackgroundResource(R.drawable.bg_primary);
        close.setStateListAnimator(null);
        LinearLayout.LayoutParams closeParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 48));
        closeParams.topMargin = dp(activity, 14);
        close.setOnClickListener(view -> dialog.dismiss());
        body.addView(close, closeParams);

        dialog.setContentView(body);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dialog.show();
    }

    /** A link leaves for the phone's own browser; the app never renders a page itself. */
    private static void openInBrowser(Activity activity, String url) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(activity, url, Toast.LENGTH_LONG).show();
        }
    }

    private static void addRow(Activity activity, LinearLayout parent, String label, String value) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(activity, 3), 0, dp(activity, 3));
        TextView key = text(activity, label, 12.5f, R.color.muted);
        TextView val = text(activity, value, 12.5f, R.color.text);
        val.setPadding(dp(activity, 10), 0, 0, 0);
        row.addView(key, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(val, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.4f));
        parent.addView(row);
    }

    private static TextView text(Activity activity, String value, float size, int colour) {
        TextView view = new TextView(activity);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(activity.getColor(colour));
        return view;
    }

    private static String versionName(Activity activity) {
        try {
            return activity.getPackageManager()
                    .getPackageInfo(activity.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "0.1.1";
        }
    }

    private static int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
