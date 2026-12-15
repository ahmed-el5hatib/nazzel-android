package app.nazzel.android;

import android.app.Activity;
import android.content.ContentUris;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.database.Cursor;
import android.provider.MediaStore;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * What he downloaded, playing in the app.
 *
 * The player lives in this screen, not behind a service: one ExoPlayer, one
 * surface, nothing to connect to and nothing that can fail to connect. What it
 * adds on top of Media3's controls is what he asked for - the speed, the way out
 * to fullscreen, the place he stopped at, and the next file in the same list.
 */
public class PlayerActivity extends Activity {

    public static final String EXTRA_URI = "app.nazzel.android.extra.URI";
    public static final String EXTRA_TITLE = "app.nazzel.android.extra.TITLE";
    public static final String EXTRA_LIST = "app.nazzel.android.extra.LIST";

    private static final float[] SPEEDS = {1f, 1.25f, 1.5f, 2f, 0.75f};

    private ExoPlayer player;
    private PlayerView playerView;
    private TextView heading;
    private Button speed;
    private String uri;
    private int speedIndex;
    private boolean fullscreen;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        uri = getIntent() == null ? null : getIntent().getStringExtra(EXTRA_URI);
        String title = getIntent() == null ? null : getIntent().getStringExtra(EXTRA_TITLE);
        if (uri == null || uri.isEmpty()) {
            toast("مفيش ملف يتشغّل.");
            finish();
            return;
        }

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(getColor(R.color.bg));

        playerView = new PlayerView(this);
        playerView.setBackgroundColor(getColor(R.color.bg));
        playerView.setKeepScreenOn(true);
        playerView.setShowNextButton(true);
        playerView.setShowPreviousButton(true);
        playerView.setShowFastForwardButton(false);
        playerView.setShowRewindButton(false);
        root.addView(playerView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(10), dp(6), dp(10), 0);

        heading = new TextView(this);
        heading.setText(title == null ? getString(R.string.app_name) : title);
        heading.setTextColor(getColor(R.color.text));
        heading.setTextSize(13f);
        heading.setMaxLines(1);
        bar.addView(heading, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        speed = smallButton("1×");
        speed.setOnClickListener(view -> cycleSpeed());
        bar.addView(speed);

        Button full = smallButton("⤢");
        full.setOnClickListener(view -> toggleFullscreen());
        bar.addView(full);

        root.addView(bar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        setContentView(root);
        start();
    }

    private Button smallButton(String label) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(13f);
        button.setTextColor(getColor(R.color.text));
        button.setBackgroundResource(R.drawable.bg_ghost);
        button.setStateListAnimator(null);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(52), dp(38));
        params.setMarginStart(dp(6));
        button.setLayoutParams(params);
        return button;
    }

    /** One player, the file, and where he stopped last time. */
    private void start() {
        player = new ExoPlayer.Builder(this).build();
        playerView.setPlayer(player);
        player.addListener(new Player.Listener() {
            @Override
            public void onPlayerError(PlaybackException error) {
                State.log("التشغيل وقف: " + error.getErrorCodeName() + " " + error.getMessage());
                toast("الملف مش بيتشغّل: " + error.getErrorCodeName());
            }
        });

        List<String> list = getIntent().getStringArrayListExtra(EXTRA_LIST);
        int index = 0;
        List<MediaItem> items = new ArrayList<>();
        if (list != null && list.size() > 1) {
            for (String each : list) {
                if (each == null || each.isEmpty()) continue;
                boolean isStart = each.equals(uri);
                if (isStart) index = items.size();
                items.add(isStart ? withSubtitles(each) : MediaItem.fromUri(each));
            }
        }
        if (items.isEmpty()) items.add(withSubtitles(uri));

        long saved = Prefs.position(this, uri);
        player.setMediaItems(items, index, saved > 1000 ? saved : 0L);
        player.prepare();
        player.setPlayWhenReady(true);
    }

    /**
     * A subtitle file that came down next to the video, if one did. The engine can
     * embed them into the file, and then there is nothing to do here; this covers the
     * other case, where the download left a .srt or .vtt beside it in Downloads.
     */
    private MediaItem withSubtitles(String uriString) {
        Uri uri = Uri.parse(uriString);
        List<MediaItem.SubtitleConfiguration> subs = new ArrayList<>();
        try {
            String name = null;
            try (Cursor cursor = getContentResolver().query(uri,
                    new String[]{MediaStore.MediaColumns.DISPLAY_NAME}, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) name = cursor.getString(0);
            }
            if (name == null) return MediaItem.fromUri(uri);
            int dot = name.lastIndexOf('.');
            String base = dot > 0 ? name.substring(0, dot) : name;
            try (Cursor cursor = getContentResolver().query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    new String[]{MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME},
                    MediaStore.MediaColumns.DISPLAY_NAME + " LIKE ?",
                    new String[]{base + "%"}, null)) {
                while (cursor != null && cursor.moveToNext()) {
                    String sibling = cursor.getString(1);
                    if (sibling == null) continue;
                    String lower = sibling.toLowerCase(Locale.US);
                    String mime = lower.endsWith(".srt") ? "application/x-subrip"
                            : lower.endsWith(".vtt") ? "text/vtt" : null;
                    if (mime == null) continue;
                    Uri subUri = ContentUris.withAppendedId(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI, cursor.getLong(0));
                    subs.add(new MediaItem.SubtitleConfiguration.Builder(subUri)
                            .setMimeType(mime)
                            .setLanguage(languageOf(sibling))
                            .setSelectionFlags(0)
                            .build());
                }
            }
        } catch (Exception e) {
            State.log("الترجمة مش مقروءة: " + e.getMessage());
        }
        if (subs.isEmpty()) return MediaItem.fromUri(uri);
        return new MediaItem.Builder().setUri(uri).setSubtitleConfigurations(subs).build();
    }

    /** "clip.ar.srt" is Arabic; anything else is left for the player to sniff. */
    private static String languageOf(String fileName) {
        String lower = fileName.toLowerCase(Locale.US);
        int last = lower.lastIndexOf('.');
        String withoutTail = last > 0 ? lower.substring(0, last) : lower;
        int mark = withoutTail.lastIndexOf('.');
        String tail = mark >= 0 ? withoutTail.substring(mark + 1) : "";
        return tail.length() == 2 || tail.length() == 5 ? tail : "und";
    }

    private void cycleSpeed() {
        if (player == null) return;
        speedIndex = (speedIndex + 1) % SPEEDS.length;
        player.setPlaybackSpeed(SPEEDS[speedIndex]);
        speed.setText(String.format(Locale.US, "%s×",
                SPEEDS[speedIndex] == 1f ? "1" : String.valueOf(SPEEDS[speedIndex])));
    }

    /** Landscape, edge to edge, and back. */
    private void toggleFullscreen() {
        fullscreen = !fullscreen;
        if (fullscreen) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
            getWindow().getDecorView().setSystemUiVisibility(
                    android.view.View.SYSTEM_UI_FLAG_FULLSCREEN
                            | android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
            heading.setVisibility(android.view.View.GONE);
        } else {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
            getWindow().getDecorView().setSystemUiVisibility(android.view.View.SYSTEM_UI_FLAG_VISIBLE);
            heading.setVisibility(android.view.View.VISIBLE);
        }
    }

    @Override
    protected void onStop() {
        // Where he got to, so coming back resumes instead of restarting.
        if (player != null && uri != null) {
            long at = player.getCurrentPosition();
            String current = currentUri();
            Prefs.setPosition(this, current == null ? uri : current, at);
        }
        super.onStop();
    }

    private String currentUri() {
        if (player == null || player.getCurrentMediaItem() == null) return null;
        Uri current = player.getCurrentMediaItem().localConfiguration == null
                ? null : player.getCurrentMediaItem().localConfiguration.uri;
        return current == null ? null : current.toString();
    }

    @Override
    protected void onDestroy() {
        if (player != null) {
            playerView.setPlayer(null);
            player.release();
            player = null;
        }
        super.onDestroy();
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
