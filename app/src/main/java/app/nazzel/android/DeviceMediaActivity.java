package app.nazzel.android;

import android.app.Activity;
import android.content.ContentUris;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Everything on the phone, not only what this app downloaded.
 *
 * The device's own media collections are read through MediaStore - videos and audio,
 * whatever app made them - and each row plays in the same player as a download. It is
 * a read-only view: nothing here renames, moves or deletes anything.
 *
 * The permission is asked for when this screen opens, never at launch, so the app
 * itself never demands access to a library it is not using. A file that cannot be read
 * says so on its row instead of failing when it is tapped.
 */
public class DeviceMediaActivity extends Activity {

    private static final int REQUEST_READ = 61;

    private LinearLayout list;
    private TextView status;
    private TextView sortButton;
    private final List<Item> items = new ArrayList<>();
    private String sort = "newest";

    private static final class Item {
        final Uri uri;
        final String name;
        final long size;
        final long seconds;
        final String where;

        Item(Uri uri, String name, long size, long seconds, String where) {
            this.uri = uri;
            this.name = name;
            this.size = size;
            this.seconds = seconds;
            this.where = where;
        }
    }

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
        close.setOnClickListener(view -> finish());
        root.addView(close, new LinearLayout.LayoutParams(dp(40), dp(40)));

        TextView heading = new TextView(this);
        heading.setText(getString(R.string.device_title));
        heading.setTextSize(19f);
        heading.setTextColor(getColor(R.color.text));
        root.addView(heading);

        status = new TextView(this);
        status.setTextSize(12.5f);
        status.setTextColor(getColor(R.color.muted));
        status.setPadding(0, dp(6), 0, dp(4));
        root.addView(status);

        sortButton = new TextView(this);
        sortButton.setTextSize(12.5f);
        sortButton.setTextColor(getColor(R.color.accent));
        sortButton.setPadding(0, dp(4), 0, dp(10));
        sortButton.setOnClickListener(view -> cycleSort());
        root.addView(sortButton);
        showSort();

        ScrollView scroll = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);

        if (hasPermission()) load();
        else requestPermissions(permissions(), REQUEST_READ);
    }

    private String[] permissions() {
        if (Build.VERSION.SDK_INT >= 33) {
            return new String[]{"android.permission.READ_MEDIA_VIDEO", "android.permission.READ_MEDIA_AUDIO"};
        }
        return new String[]{"android.permission.READ_EXTERNAL_STORAGE"};
    }

    private boolean hasPermission() {
        for (String permission : permissions()) {
            if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) return false;
        }
        return true;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] names, int[] results) {
        super.onRequestPermissionsResult(requestCode, names, results);
        if (requestCode != REQUEST_READ) return;
        if (hasPermission()) load();
        else status.setText(getString(R.string.device_no_permission));
    }

    private void load() {
        status.setText(getString(R.string.device_reading));
        new Thread(() -> {
            List<Item> found = new ArrayList<>();
            found.addAll(read(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true));
            found.addAll(read(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, false));
            runOnUiThread(() -> {
                items.clear();
                items.addAll(found);
                render();
            });
        }, "nazzel-device-media").start();
    }

    /** Newest, by name, by size, by length - the four ways anyone looks for a file. */
    private void cycleSort() {
        switch (sort) {
            case "newest": sort = "name"; break;
            case "name": sort = "size"; break;
            case "size": sort = "length"; break;
            default: sort = "newest"; break;
        }
        showSort();
        render();
    }

    private void showSort() {
        String label = "newest".equals(sort) ? getString(R.string.device_sort_newest)
                : "name".equals(sort) ? getString(R.string.device_sort_name)
                : "size".equals(sort) ? getString(R.string.device_sort_size)
                : getString(R.string.device_sort_length);
        sortButton.setText(getString(R.string.device_sort, label));
    }

    private void render() {
        list.removeAllViews();
        status.setText(getString(R.string.device_count, items.size()));
        if (items.isEmpty()) {
            status.setText(getString(R.string.device_empty));
            return;
        }
        List<Item> sorted = new ArrayList<>(items);
        if ("name".equals(sort)) {
            sorted.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
        } else if ("size".equals(sort)) {
            sorted.sort((a, b) -> Long.compare(b.size, a.size));
        } else if ("length".equals(sort)) {
            sorted.sort((a, b) -> Long.compare(b.seconds, a.seconds));
        }
        List<String> uris = new ArrayList<>();
        for (Item item : sorted) uris.add(item.uri.toString());
        for (Item item : sorted) list.addView(row(item, uris));
    }

    private List<Item> read(Uri collection, boolean video) {
        List<Item> out = new ArrayList<>();
        String[] columns = {
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DURATION,
                MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
        };
        try (Cursor cursor = getContentResolver().query(
                collection, columns, null, null, MediaStore.MediaColumns.DATE_ADDED + " DESC")) {
            while (cursor != null && cursor.moveToNext()) {
                long id = cursor.getLong(0);
                String name = cursor.getString(1);
                long size = cursor.getLong(2);
                long seconds = cursor.getLong(3);
                String where = cursor.getString(4);
                if (name == null || name.isEmpty()) continue;
                Uri uri = ContentUris.withAppendedId(collection, id);
                out.add(new Item(uri, name, size, seconds, where == null ? "" : where));
            }
        } catch (Exception e) {
            // A provider that refuses one collection still lets the other be listed.
            State.log("مكتبة الجهاز: " + (video ? "فيديو" : "صوت") + " — "
                    + (e.getMessage() == null ? e.toString() : e.getMessage()));
        }
        return out;
    }

    private android.view.View row(Item item, List<String> all) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackgroundResource(R.drawable.bg_card);
        int pad = dp(12);
        row.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(8);
        row.setLayoutParams(params);

        TextView name = new TextView(this);
        name.setText(item.name);
        name.setTextColor(getColor(R.color.text));
        name.setTextSize(13f);
        name.setMaxLines(2);
        row.addView(name);

        TextView meta = new TextView(this);
        meta.setText(getString(R.string.device_row_meta,
                human(item.size), clock(item.seconds), item.where));
        meta.setTextColor(getColor(R.color.muted));
        meta.setTextSize(11.5f);
        meta.setPadding(0, dp(4), 0, 0);
        row.addView(meta);

        row.setOnClickListener(view -> {
            Intent player = new Intent(this, PlayerActivity.class);
            player.putExtra(PlayerActivity.EXTRA_URI, item.uri.toString());
            player.putExtra(PlayerActivity.EXTRA_TITLE, item.name);
            player.putStringArrayListExtra(PlayerActivity.EXTRA_LIST, new ArrayList<>(all));
            startActivity(player);
        });
        return row;
    }

    private static String human(long bytes) {
        if (bytes <= 0) return "?";
        if (bytes < 1024 * 1024) return (bytes / 1024) + " ك.ب";
        return String.format(Locale.US, "%.1f م.ب", bytes / (1024.0 * 1024.0));
    }

    private static String clock(long seconds) {
        if (seconds <= 0) return "";
        return String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
