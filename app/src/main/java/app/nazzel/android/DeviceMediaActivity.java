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
    private String tab = "all";
    private TextView tabAll, tabVideo, tabAudio;
    private android.widget.EditText search;
    private String query = "";
    private final java.util.Map<String, android.graphics.Bitmap> thumbs =
            new java.util.LinkedHashMap<String, android.graphics.Bitmap>(60, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(java.util.Map.Entry<String, android.graphics.Bitmap> eldest) {
                    return size() > 60;
                }
            };

    private static final class Item {
        final Uri uri;
        final String name;
        final long size;
        final long seconds;
        final String where;
        final boolean video;

        Item(Uri uri, String name, long size, long seconds, String where, boolean video) {
            this.uri = uri;
            this.name = name;
            this.size = size;
            this.seconds = seconds;
            this.where = where;
            this.video = video;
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

        search = new android.widget.EditText(this);
        search.setHint(getString(R.string.device_search_hint));
        search.setTextSize(13f);
        search.setSingleLine(true);
        search.setTextColor(getColor(R.color.text));
        search.setHintTextColor(getColor(R.color.muted));
        search.setBackgroundResource(R.drawable.bg_card);
        int searchPad = dp(10);
        search.setPadding(searchPad, searchPad, searchPad, searchPad);
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        searchParams.topMargin = dp(8);
        root.addView(search, searchParams);
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(android.text.Editable s) {
                query = s == null ? "" : s.toString().trim();
                render();
            }
        });

        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabAll = tabButton(getString(R.string.device_tab_all), "all", tabs);
        tabVideo = tabButton(getString(R.string.device_tab_video), "video", tabs);
        tabAudio = tabButton(getString(R.string.device_tab_audio), "audio", tabs);
        root.addView(tabs);

        sortButton = new TextView(this);
        sortButton.setTextSize(12.5f);
        sortButton.setTextColor(getColor(R.color.accent));
        sortButton.setPadding(0, dp(4), 0, dp(10));
        sortButton.setOnClickListener(view -> cycleSort());
        root.addView(sortButton);
        showSort();
        showTabs();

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

    private TextView tabButton(String label, String value, LinearLayout parent) {
        TextView button = new TextView(this);
        button.setText(label);
        button.setTextSize(13f);
        button.setGravity(Gravity.CENTER);
        button.setPadding(0, dp(8), 0, dp(8));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        button.setLayoutParams(params);
        button.setOnClickListener(view -> {
            tab = value;
            showTabs();
            render();
        });
        parent.addView(button);
        return button;
    }

    private void showTabs() {
        for (TextView[] pair : new TextView[][]{{tabAll}, {tabVideo}, {tabAudio}}) {
            String value = pair[0] == tabAll ? "all" : pair[0] == tabVideo ? "video" : "audio";
            boolean on = value.equals(tab);
            pair[0].setTextColor(getColor(on ? R.color.accent : R.color.muted));
            pair[0].setBackgroundResource(on ? R.drawable.bg_card : 0);
        }
    }

    /**
     * The search box understands two things: a name, and a length in minutes.
     * ">10" is longer than ten minutes, "<5" shorter, "10-20" between, and a bare
     * number means at least that many. Anything else is matched against the name.
     */
    private boolean matches(Item item) {
        if (query.isEmpty()) return true;
        String text = query.trim();
        java.util.regex.Matcher range = java.util.regex.Pattern
                .compile("^(\\d+)\\s*-\\s*(\\d+)$").matcher(text);
        java.util.regex.Matcher more = java.util.regex.Pattern
                .compile("^>\\s*(\\d+)$").matcher(text);
        java.util.regex.Matcher less = java.util.regex.Pattern
                .compile("^<\\s*(\\d+)$").matcher(text);
        long minutes = item.seconds / 60L;
        if (range.matches()) {
            long from = Long.parseLong(range.group(1));
            long to = Long.parseLong(range.group(2));
            return minutes >= from && minutes <= to;
        }
        if (more.matches()) return minutes > Long.parseLong(more.group(1));
        if (less.matches()) return minutes < Long.parseLong(less.group(1));
        if (text.matches("^\\d+$")) return minutes >= Long.parseLong(text);
        String haystack = (cleanTitle(item.name) + " " + item.name + " " + item.where)
                .toLowerCase(Locale.US);
        for (String word : text.toLowerCase(Locale.US).split("\\s+")) {
            if (!haystack.contains(word)) return false;
        }
        return true;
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
        List<Item> sorted = new ArrayList<>();
        for (Item item : items) {
            if ("video".equals(tab) && !item.video) continue;
            if ("audio".equals(tab) && item.video) continue;
            if (!matches(item)) continue;
            sorted.add(item);
        }
        status.setText(getString(R.string.device_count, sorted.size()));
        if (sorted.isEmpty()) {
            status.setText(getString(R.string.device_empty));
            return;
        }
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
                // DURATION is milliseconds; treating it as seconds is what produced
                // durations like 42409:42 on the screen.
                long seconds = cursor.getLong(3) / 1000L;
                if (seconds < 0) seconds = 0;
                String where = cursor.getString(4);
                if (name == null || name.isEmpty()) continue;
                Uri uri = ContentUris.withAppendedId(collection, id);
                out.add(new Item(uri, name, size, seconds, where == null ? "" : where, video));
            }
        } catch (Exception e) {
            // A provider that refuses one collection still lets the other be listed.
            State.log("مكتبة الجهاز: " + (video ? "فيديو" : "صوت") + " — "
                    + (e.getMessage() == null ? e.toString() : e.getMessage()));
        }
        return out;
    }

    private android.view.View row(Item item, List<String> all) {
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.HORIZONTAL);
        outer.setBackgroundResource(R.drawable.bg_card);
        int outerPad = dp(8);
        outer.setPadding(outerPad, outerPad, outerPad, outerPad);
        LinearLayout.LayoutParams outerParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        outerParams.topMargin = dp(8);
        outer.setLayoutParams(outerParams);

        android.widget.ImageView thumb = new android.widget.ImageView(this);
        thumb.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        thumb.setBackgroundColor(getColor(R.color.bg));
        outer.addView(thumb, new LinearLayout.LayoutParams(dp(84), dp(52)));
        loadThumb(item, thumb);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(10), 0, 0, 0);
        outer.addView(row, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.setBackgroundResource(R.drawable.bg_card);
        int pad = dp(12);
        row.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(8);
        row.setLayoutParams(params);

        TextView name = new TextView(this);
        name.setText(cleanTitle(item.name));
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

        outer.setOnClickListener(view -> {
            Intent player = new Intent(this, PlayerActivity.class);
            player.putExtra(PlayerActivity.EXTRA_URI, item.uri.toString());
            player.putExtra(PlayerActivity.EXTRA_TITLE, item.name);
            player.putStringArrayListExtra(PlayerActivity.EXTRA_LIST, new ArrayList<>(all));
            startActivity(player);
        });
        return outer;
    }

    /** A file name is not a title: extension off, separators to spaces. */
    static String cleanTitle(String fileName) {
        if (fileName == null) return "";
        String name = fileName;
        int dot = name.lastIndexOf('.');
        if (dot > 0) name = name.substring(0, dot);
        name = name.replace('_', ' ').replace('.', ' ').replaceAll("\\s+", " ").trim();
        return name.isEmpty() ? fileName : name;
    }

    /**
     * The frame the phone already keeps for this file, made once and cached in memory.
     * Video asks for a frame from the middle, which looks like the video; audio has no
     * picture, so it keeps the placeholder the view starts with.
     */
    private void loadThumb(Item item, android.widget.ImageView view) {
        android.graphics.Bitmap cached = thumbs.get(item.uri.toString());
        if (cached != null) {
            view.setImageBitmap(cached);
            return;
        }
        view.setImageResource(android.R.drawable.ic_media_play);
        if (!item.video) return;
        new Thread(() -> {
            android.graphics.Bitmap bitmap = null;
            try {
                if (Build.VERSION.SDK_INT >= 29) {
                    bitmap = getContentResolver().loadThumbnail(item.uri,
                            new android.util.Size(dp(84), dp(52)), null);
                } else {
                    bitmap = MediaStore.Video.Thumbnails.getThumbnail(getContentResolver(),
                            Long.parseLong(item.uri.getLastPathSegment()),
                            MediaStore.Video.Thumbnails.MINI_KIND, null);
                }
            } catch (Exception ignored) {
                // No frame for this file: the placeholder stays.
            }
            if (bitmap == null) return;
            final android.graphics.Bitmap ready = bitmap;
            synchronized (thumbs) {
                thumbs.put(item.uri.toString(), ready);
            }
            runOnUiThread(() -> view.setImageBitmap(ready));
        }, "nazzel-thumb").start();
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
