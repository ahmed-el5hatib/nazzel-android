package app.nazzel.android;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The library, grouped.
 *
 * A playlist download already lands in a folder of its own, so the folders are real:
 * everything in one is what came down together. Files downloaded on their own sit in
 * the plain group. Tapping a group lists what is in it, and a file plays in the same
 * player as everywhere else. Nothing here moves or renames anything on disk.
 */
public class FoldersActivity extends Activity {

    private LinearLayout list;
    private TextView heading;
    private final List<Job> jobs = new ArrayList<>();
    private String open = null;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.bg));
        int pad = dp(16);
        root.setPadding(pad, pad, pad, pad);

        TextView close = new TextView(this);
        close.setText("✕");
        close.setTextSize(17f);
        close.setTextColor(getColor(R.color.muted));
        close.setGravity(Gravity.CENTER);
        close.setOnClickListener(view -> {
            if (open != null) {
                open = null;
                render();
            } else {
                finish();
            }
        });
        root.addView(close, new LinearLayout.LayoutParams(dp(40), dp(40)));

        heading = new TextView(this);
        heading.setTextSize(19f);
        heading.setTextColor(getColor(R.color.text));
        root.addView(heading);

        ScrollView scroll = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        for (Job job : JobStore.get(this).all()) {
            if (Job.DONE.equals(job.status) && job.fileUri != null && !job.fileUri.isEmpty()) {
                jobs.add(job);
            }
        }
        render();
    }

    /** The folder a finished job belongs to: the playlist's own, or the plain group. */
    private String groupOf(Job job) {
        return job.folder == null || job.folder.isEmpty()
                ? getString(R.string.folders_plain) : job.folder;
    }

    private void render() {
        list.removeAllViews();
        if (open == null) {
            heading.setText(getString(R.string.folders_title));
            Map<String, List<Job>> groups = new LinkedHashMap<>();
            for (Job job : jobs) {
                String key = groupOf(job);
                List<Job> bucket = groups.get(key);
                if (bucket == null) {
                    bucket = new ArrayList<>();
                    groups.put(key, bucket);
                }
                bucket.add(job);
            }
            if (groups.isEmpty()) {
                heading.setText(getString(R.string.folders_empty));
                return;
            }
            for (Map.Entry<String, List<Job>> entry : groups.entrySet()) {
                list.addView(groupRow(entry.getKey(), entry.getValue()));
            }
            return;
        }
        heading.setText(open);
        for (Job job : jobs) {
            if (!open.equals(groupOf(job))) continue;
            list.addView(fileRow(job));
        }
    }

    private android.view.View groupRow(String name, List<Job> bucket) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackgroundResource(R.drawable.bg_card);
        int pad = dp(14);
        row.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(8);
        row.setLayoutParams(params);

        TextView title = new TextView(this);
        title.setText(name);
        title.setTextColor(getColor(R.color.text));
        title.setTextSize(14f);
        row.addView(title);

        long bytes = 0L;
        for (Job job : bucket) bytes += job.bytes;
        TextView meta = new TextView(this);
        meta.setText(getString(R.string.folders_row_meta, bucket.size(), human(bytes)));
        meta.setTextColor(getColor(R.color.muted));
        meta.setTextSize(11.5f);
        meta.setPadding(0, dp(4), 0, 0);
        row.addView(meta);

        row.setOnClickListener(view -> {
            open = name;
            render();
        });
        return row;
    }

    private android.view.View fileRow(Job job) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackgroundResource(R.drawable.bg_card);
        int pad = dp(12);
        row.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(6);
        row.setLayoutParams(params);

        TextView title = new TextView(this);
        String name = job.fileName == null || job.fileName.isEmpty() ? job.title : job.fileName;
        title.setText(DeviceMediaActivity.cleanTitle(name));
        title.setTextColor(getColor(R.color.text));
        title.setTextSize(13f);
        title.setMaxLines(2);
        row.addView(title);

        TextView meta = new TextView(this);
        meta.setText(human(job.bytes));
        meta.setTextColor(getColor(R.color.muted));
        meta.setTextSize(11.5f);
        row.addView(meta);

        row.setOnClickListener(view -> {
            Intent player = new Intent(this, PlayerActivity.class);
            player.putExtra(PlayerActivity.EXTRA_URI, job.fileUri);
            player.putExtra(PlayerActivity.EXTRA_TITLE, name);
            ArrayList<String> siblings = new ArrayList<>();
            for (Job each : jobs) {
                if (open != null && open.equals(groupOf(each))) siblings.add(each.fileUri);
            }
            player.putStringArrayListExtra(PlayerActivity.EXTRA_LIST, siblings);
            startActivity(player);
        });
        return row;
    }

    private static String human(long bytes) {
        if (bytes <= 0) return "?";
        if (bytes < 1024 * 1024) return (bytes / 1024) + " ك.ب";
        return String.format(Locale.US, "%.1f م.ب", bytes / (1024.0 * 1024.0));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
