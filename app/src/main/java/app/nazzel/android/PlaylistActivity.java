package app.nazzel.android;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.Locale;

/**
 * The playlist, before it downloads: every video it holds, with its still and its
 * length, and a checkbox each. Nothing is queued until he presses the one button
 * at the bottom, and the queue then receives only the positions he kept.
 */
public class PlaylistActivity extends Activity {

    static final String EXTRA_URL = "app.nazzel.android.extra.PLAYLIST_URL";
    static final String EXTRA_QUALITY = "app.nazzel.android.extra.PLAYLIST_QUALITY";

    private Playlist.Listing listing;
    private boolean[] selected;
    private ListView listView;
    private RowAdapter adapter;
    private TextView titleView;
    private TextView summaryView;
    private Button confirm;
    private EditText fromField;
    private EditText toField;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_playlist);

        titleView = findViewById(R.id.playlistTitle);
        summaryView = findViewById(R.id.playlistSummary);
        listView = findViewById(R.id.playlistList);
        confirm = findViewById(R.id.confirmSelection);
        fromField = findViewById(R.id.fromField);
        toField = findViewById(R.id.toField);

        findViewById(R.id.back).setOnClickListener(view -> finish());
        findViewById(R.id.selectAll).setOnClickListener(view -> {
            if (selected == null) return;
            for (int i = 0; i < selected.length; i++) selected[i] = true;
            refreshRows();
        });
        findViewById(R.id.selectNone).setOnClickListener(view -> {
            if (selected == null) return;
            for (int i = 0; i < selected.length; i++) selected[i] = false;
            refreshRows();
        });
        findViewById(R.id.applyRange).setOnClickListener(view -> applyRange());
        confirm.setOnClickListener(view -> startSelected());

        String url = getIntent().getStringExtra(EXTRA_URL);
        if (url == null || url.trim().isEmpty()) {
            finish();
            return;
        }
        read(url);
    }

    /** The flat listing takes a few seconds on a long playlist; the screen says so meanwhile. */
    private void read(String url) {
        summaryView.setText(getString(R.string.playlist_reading));
        new Thread(() -> {
            Playlist.Listing result = Playlist.read(this, url);
            runOnUiThread(() -> {
                listing = result;
                if (result.error != null) {
                    summaryView.setText(result.error);
                    return;
                }
                titleView.setText(result.title == null || result.title.isEmpty()
                        ? getString(R.string.playlist_title) : result.title);
                selected = new boolean[result.items.size()];
                for (int i = 0; i < selected.length; i++) selected[i] = true;
                adapter = new RowAdapter(result.items);
                listView.setAdapter(adapter);
                listView.setOnItemClickListener((parent, view, position, id) -> {
                    selected[position] = !selected[position];
                    adapter.notifyDataSetChanged();
                    updateSummary();
                });
                confirm.setVisibility(View.VISIBLE);
                updateSummary();
            });
        }, "nazzel-playlist-read").start();
    }

    /** "من 3 لـ 12" is how a person thinks about a range; the fields take 1-based positions. */
    private void applyRange() {
        if (selected == null) return;
        int from = parse(fromField.getText().toString(), 1);
        int to = parse(toField.getText().toString(), selected.length);
        if (from > to) {
            int swap = from;
            from = to;
            to = swap;
        }
        from = Math.max(1, Math.min(selected.length, from));
        to = Math.max(1, Math.min(selected.length, to));
        for (int i = 0; i < selected.length; i++) selected[i] = i + 1 >= from && i + 1 <= to;
        refreshRows();
    }

    private static int parse(String value, int fallback) {
        try {
            return Integer.parseInt(value.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    private void refreshRows() {
        if (adapter != null) adapter.notifyDataSetChanged();
        updateSummary();
    }

    private void updateSummary() {
        if (selected == null || listing == null) return;
        int count = 0;
        double duration = 0;
        long size = 0;
        boolean hasSize = false;
        for (int i = 0; i < selected.length; i++) {
            if (!selected[i]) continue;
            count++;
            Playlist.Item item = listing.items.get(i);
            if (item.duration > 0) duration += item.duration;
            if (item.sizeApprox > 0) {
                size += item.sizeApprox;
                hasSize = true;
            }
        }
        StringBuilder line = new StringBuilder();
        if (listing.total > selected.length) {
            line.append(getString(R.string.playlist_capped, selected.length, listing.total)).append(" · ");
        }
        line.append(String.format(Locale.US, "%d / %d", count, selected.length));
        if (duration > 0) line.append(" · ").append(Playlist.duration(duration));
        if (hasSize) line.append(" · ~").append(Playlist.humanBytes(size));
        summaryView.setText(line.toString());
        confirm.setEnabled(count > 0);
        confirm.setAlpha(count > 0 ? 1f : 0.5f);
        confirm.setText(count > 0
                ? getString(R.string.playlist_confirm_count, count)
                : getString(R.string.playlist_confirm));
    }

    /** Only the chosen positions leave this screen, as --playlist-items. */
    private void startSelected() {
        if (selected == null || listing == null) return;
        String spec = Playlist.itemsSpec(selected);
        if (spec.isEmpty()) {
            Toast toast = Toast.makeText(this, getString(R.string.playlist_nothing), Toast.LENGTH_LONG);
            toast.setGravity(Gravity.BOTTOM, 0, 80);
            toast.show();
            return;
        }
        Intent intent = new Intent(this, DownloadService.class);
        intent.setAction(DownloadService.ACTION_START);
        intent.putExtra(DownloadService.EXTRA_URL, listing.url);
        intent.putExtra(DownloadService.EXTRA_QUALITY,
                getIntent().getStringExtra(EXTRA_QUALITY));
        intent.putExtra(DownloadService.EXTRA_PLAYLIST, true);
        intent.putExtra(DownloadService.EXTRA_ITEMS, spec);
        intent.putExtra(DownloadService.EXTRA_SUBS, getIntent().getStringExtra(DownloadService.EXTRA_SUBS));
        intent.putExtra(DownloadService.EXTRA_TRANSCRIPT,
                getIntent().getBooleanExtra(DownloadService.EXTRA_TRANSCRIPT, false));
        startForegroundService(intent);
        finish();
    }

    /** A row is its own checkbox: tapping anywhere on it flips the choice. */
    private final class RowAdapter extends BaseAdapter {
        private final List<Playlist.Item> items;

        RowAdapter(List<Playlist.Item> items) {
            this.items = items;
        }

        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public Object getItem(int position) {
            return items.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View row = convertView;
            if (row == null) row = getLayoutInflater().inflate(R.layout.row_playlist_item, parent, false);
            Playlist.Item item = items.get(position);
            TextView title = row.findViewById(R.id.rowTitle);
            TextView meta = row.findViewById(R.id.rowMeta);
            android.widget.CheckBox check = row.findViewById(R.id.check);
            ImageView thumb = row.findViewById(R.id.thumb);

            title.setText(item.title);
            StringBuilder metaLine = new StringBuilder(String.format(Locale.US, "%d", position + 1));
            if (item.duration > 0) metaLine.append(" · ").append(Playlist.duration(item.duration));
            if (item.sizeApprox > 0) metaLine.append(" · ~").append(Playlist.humanBytes(item.sizeApprox));
            meta.setText(metaLine.toString());
            check.setChecked(selected != null && position < selected.length && selected[position]);
            Thumbs.load(PlaylistActivity.this, item.thumbnail, thumb);
            return row;
        }
    }
}
