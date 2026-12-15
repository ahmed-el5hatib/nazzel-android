package app.nazzel.android;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.session.MediaController;
import androidx.media3.session.SessionToken;
import androidx.media3.ui.PlayerView;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.MoreExecutors;

/**
 * What he downloaded, playing in the app.
 *
 * Media3 draws the surface and the transport controls; this class owns two
 * things only: where he stopped last time, and the title. The player itself is
 * in PlaybackService, so the sound keeps going when this screen closes.
 */
public class PlayerActivity extends Activity {

    public static final String EXTRA_URI = "app.nazzel.android.extra.URI";
    public static final String EXTRA_TITLE = "app.nazzel.android.extra.TITLE";

    private MediaController controller;
    private PlayerView playerView;
    private String uri;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        uri = getIntent().getStringExtra(EXTRA_URI);
        String title = getIntent().getStringExtra(EXTRA_TITLE);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(getColor(R.color.bg));

        playerView = new PlayerView(this);
        playerView.setBackgroundColor(getColor(R.color.bg));
        playerView.setShowNextButton(false);
        playerView.setShowPreviousButton(false);
        root.addView(playerView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextView heading = new TextView(this);
        heading.setText(title == null ? getString(R.string.app_name) : title);
        heading.setTextColor(getColor(R.color.text));
        heading.setTextSize(14f);
        heading.setPadding(dp(18), dp(16), dp(18), 0);
        root.addView(heading, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        setContentView(root);
        connect();
    }

    private void connect() {
        SessionToken token = new SessionToken(this, new ComponentName(this, PlaybackService.class));
        ListenableFuture<MediaController> future = new MediaController.Builder(this, token).buildAsync();
        future.addListener(() -> {
            try {
                controller = future.get();
            } catch (Exception e) {
                State.log("المشغّل مش جاهز: " + e.getMessage());
                return;
            }
            playerView.setPlayer(controller);
            controller.setMediaItem(MediaItem.fromUri(uri));
            long saved = Prefs.position(this, uri);
            if (saved > 1000) controller.seekTo(saved);
            controller.prepare();
            controller.setPlayWhenReady(true);
        }, MoreExecutors.directExecutor());
    }

    @Override
    protected void onStop() {
        // Remember where he got to, so coming back resumes instead of restarting.
        if (controller != null && uri != null) {
            Prefs.setPosition(this, uri, controller.getCurrentPosition());
        }
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (controller != null) {
            playerView.setPlayer(null);
            controller.release();
            controller = null;
        }
        super.onDestroy();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
