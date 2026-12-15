package app.nazzel.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.Locale;

/**
 * What he follows, and when it was last looked at.
 *
 * Adding one reads the list once and marks everything on it as already handled:
 * a channel he starts following brings him what it publishes next, not its whole
 * past. That is the only rule that makes a watch list safe to turn on.
 */
public class WatchActivity extends Activity {

    private WatchStore store;
    private LinearLayout list;
    private TextView empty;
    private TextView status;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_watch);
        store = WatchStore.get(this);
        list = findViewById(R.id.watchList);
        empty = findViewById(R.id.watchEmpty);
        status = findViewById(R.id.watchStatus);

        findViewById(R.id.watchClose).setOnClickListener(view -> finish());
        findViewById(R.id.watchAdd).setOnClickListener(view -> askAdd());
        findViewById(R.id.watchCheck).setOnClickListener(view -> {
            if (!store.hasEnabled()) {
                toast(getString(R.string.watch_empty));
                return;
            }
            status.setText(getString(R.string.watch_checking));
            WatchService.checkNow(this, null);
            list.postDelayed(() -> {
                status.setText("");
                render();
            }, 2500);
        });
        render();
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
    }

    private void render() {
        List<Watch> watches = store.all();
        list.removeAllViews();
        empty.setVisibility(watches.isEmpty() ? View.VISIBLE : View.GONE);
        for (Watch watch : watches) list.addView(row(watch));
    }

    private View row(Watch watch) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_card);
        int pad = dp(14);
        card.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(8);
        card.setLayoutParams(params);

        TextView name = new TextView(this);
        name.setText(watch.title == null || watch.title.isEmpty() ? watch.url : watch.title);
        name.setTextColor(getColor(R.color.text));
        name.setTextSize(13.5f);
        name.setMaxLines(2);
        card.addView(name);

        TextView meta = new TextView(this);
        String last = watch.lastCheck == 0L ? getString(R.string.watch_never)
                : getString(R.string.watch_last, clockAgo(watch.lastCheck), watch.lastNew);
        String interval = String.format(Locale.US, " · %s %d", getString(R.string.watch_every), watch.intervalHours);
        meta.setText((watch.enabled ? "" : getString(R.string.watch_paused) + " · ") + last + interval);
        meta.setTextColor(getColor(watch.enabled ? R.color.muted : R.color.muted_2));
        meta.setTextSize(11.5f);
        meta.setPadding(0, dp(4), 0, 0);
        card.addView(meta);

        if (watch.lastError != null && !watch.lastError.isEmpty()) {
            TextView error = new TextView(this);
            error.setText(watch.lastError);
            error.setTextColor(getColor(R.color.red));
            error.setTextSize(11.5f);
            error.setPadding(0, dp(4), 0, 0);
            card.addView(error);
        }

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, dp(8), 0, 0);

        Button check = small(getString(R.string.watch_check_one), R.color.accent);
        check.setOnClickListener(view -> {
            WatchService.checkNow(this, watch.id);
            status.setText(getString(R.string.watch_checking));
            list.postDelayed(() -> {
                status.setText("");
                render();
            }, 2500);
        });
        actions.addView(check);

        Button toggle = small(watch.enabled ? getString(R.string.watch_pause) : getString(R.string.watch_resume), R.color.text);
        toggle.setOnClickListener(view -> {
            watch.enabled = !watch.enabled;
            store.save();
            Scheduler.armWatches(this);
            render();
        });
        actions.addView(toggle);

        Button remove = small(getString(R.string.action_remove), R.color.red);
        remove.setOnClickListener(view -> {
            store.remove(watch.id);
            Scheduler.armWatches(this);
            render();
            toast(getString(R.string.watch_deleted));
        });
        actions.addView(remove);

        card.addView(actions);
        return card;
    }

    private Button small(String label, int colour) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(12f);
        button.setTextColor(getColor(colour));
        button.setBackgroundResource(R.drawable.bg_ghost);
        button.setStateListAnimator(null);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
        params.setMarginEnd(dp(8));
        button.setLayoutParams(params);
        return button;
    }

    /** The add sheet: the link, the quality for everything it brings, and how often to look. */
    private void askAdd() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(18);
        body.setPadding(pad, pad, pad, pad);

        EditText url = new EditText(this);
        url.setHint(getString(R.string.watch_url_hint));
        url.setTextSize(13f);
        url.setSingleLine(true);
        body.addView(url);

        EditText interval = new EditText(this);
        interval.setHint(getString(R.string.watch_interval));
        interval.setText("6");
        interval.setTextSize(13f);
        interval.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        interval.setSingleLine(true);
        body.addView(interval);

        TextView qualityLabel = new TextView(this);
        qualityLabel.setText(getString(R.string.quality_label));
        qualityLabel.setTextSize(12f);
        qualityLabel.setPadding(0, dp(8), 0, 0);
        body.addView(qualityLabel);

        Spinner quality = new Spinner(this);
        quality.setAdapter(new android.widget.ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item,
                getResources().getStringArray(R.array.quality_names)));
        body.addView(quality);

        TextView note = new TextView(this);
        note.setText(getString(R.string.watch_new_rule));
        note.setTextSize(11.5f);
        note.setTextColor(getColor(R.color.muted));
        note.setPadding(0, dp(10), 0, 0);
        body.addView(note);

        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.watch_add))
                .setView(body)
                .setNegativeButton(getString(R.string.cancel), null)
                .setPositiveButton(getString(R.string.save), (dialog, which) -> {
                    String link = url.getText().toString().trim();
                    if (!link.startsWith("http://") && !link.startsWith("https://")) {
                        toast(getString(R.string.no_url));
                        return;
                    }
                    int hours = parseHours(interval.getText().toString());
                    addWatch(link, qualityValue(quality.getSelectedItemPosition()), hours);
                })
                .show();
    }

    private static int parseHours(String text) {
        try {
            int hours = Integer.parseInt(text.trim());
            return Math.max(1, Math.min(24, hours));
        } catch (Exception e) {
            return 6;
        }
    }

    private static String qualityValue(int position) {
        switch (position) {
            case 1: return "1080";
            case 2: return "720";
            case 3: return "480";
            case 4: return "audio";
            default: return "best";
        }
    }

    /**
     * Adding seeds the watch with everything already published, so the first
     * check does not bring him the whole back catalogue.
     */
    private void addWatch(String url, String quality, int hours) {
        status.setText(getString(R.string.watch_seed));
        new Thread(() -> {
            Playlist.Listing listing = Playlist.read(this, url);
            Watch watch = new Watch("watch-" + System.currentTimeMillis(), url);
            watch.quality = quality;
            watch.intervalHours = hours;
            if (listing.error == null) {
                watch.title = listing.title == null ? "" : listing.title;
                for (Playlist.Item item : listing.items) watch.markSeen(item.id);
                watch.lastCheck = System.currentTimeMillis();
            } else {
                watch.lastError = listing.error;
            }
            store.add(watch);
            Scheduler.armWatches(this);
            runOnUiThread(() -> {
                status.setText("");
                render();
                toast(listing.error == null ? getString(R.string.watch_added) : listing.error);
            });
        }, "nazzel-watch-add").start();
    }

    private void toast(String message) {
        Toast toast = Toast.makeText(this, message, Toast.LENGTH_LONG);
        toast.setGravity(Gravity.BOTTOM, 0, dp(48));
        toast.show();
    }

    private static String clockAgo(long at) {
        long minutes = Math.max(0, (System.currentTimeMillis() - at) / 60000);
        if (minutes < 1) return "دلوقتي";
        if (minutes < 60) return "من " + minutes + " دقيقة";
        long hours = minutes / 60;
        if (hours < 24) return "من " + hours + " ساعة";
        return "من " + (hours / 24) + " يوم";
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
