package app.nazzel.android;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

/**
 * The step he does not have to see.
 *
 * A page that refuses a plain request still plays its video in a browser, and the
 * player then asks for a file. This loads the page in a WebView the size of a stamp
 * and almost transparent, listens to what the page asks for, and queues the first
 * media file it finds. He pastes a link and gets a download.
 *
 * When nothing turns up in twenty seconds the page is opened in the real in-app
 * browser instead, so the attempt can never leave him with nothing.
 */
public class CaptureActivity extends Activity {

    private static final long GIVE_UP_AFTER = 20000L;
    private static final String CHROME_MOBILE =
            "Mozilla/5.0 (Linux; Android 13; SM-G991B) AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/131.0.0.0 Mobile Safari/537.36";

    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private WebView web;
    private String pageUrl;
    private boolean done;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        pageUrl = getIntent() == null ? null : getIntent().getStringExtra("url");
        if (pageUrl == null || !pageUrl.startsWith("http")) {
            finish();
            return;
        }

        FrameLayout root = new FrameLayout(this);
        web = new WebView(this);
        root.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);

        // A stamp in the corner: big enough that the player treats it as on screen,
        // small enough and faint enough that nobody notices it.
        android.view.WindowManager.LayoutParams params = getWindow().getAttributes();
        params.gravity = Gravity.TOP | Gravity.START;
        params.width = dp(96);
        params.height = dp(160);
        params.alpha = 0.02f;
        params.dimAmount = 0f;
        getWindow().setAttributes(params);
        getWindow().setDimAmount(0f);

        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setUserAgentString(CHROME_MOBILE);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                look(view);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                look(view);
                for (long delay : new long[]{1200, 3000, 6000, 10000, 15000}) {
                    handler.postDelayed(() -> look(web), delay);
                }
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                String url = request.getUrl() == null ? null : request.getUrl().toString();
                if (url != null && BrowserActivity.looksLikeMedia(url)) take(url);
                return null;
            }
        });
        web.setDownloadListener((url, userAgent, disposition, mime, length) -> take(url));

        web.loadUrl(pageUrl);
        toast(getString(R.string.capture_working));
        handler.postDelayed(this::giveUp, GIVE_UP_AFTER);
    }

    /** The media elements the page holds, including one a player set a moment ago. */
    private void look(WebView view) {
        // A destroyed WebView answers JavaScript by crashing the process, and the
        // callbacks outlive the screen, so every entry point checks the flag first.
        if (done || view == null || isFinishing() || isDestroyed()) return;
        String js = "(function(){var out=[];"
                + "document.querySelectorAll('video,audio,source').forEach(function(el){"
                + "if(el.src)out.push(el.src);if(el.currentSrc)out.push(el.currentSrc);"
                + "if(el.getAttribute('data-src'))out.push(el.getAttribute('data-src'));});"
                + "document.querySelectorAll('meta[property=\"og:video\"],meta[property=\"og:video:url\"],"
                + "meta[property=\"og:video:secure_url\"]').forEach(function(m){"
                + "if(m.content)out.push(m.content);});"
                + "return out.join('\\n');})()";
        view.evaluateJavascript(js, value -> {
            if (value == null || value.isEmpty() || "null".equals(value)) return;
            for (String part : value.replace("\\u003C", "<").split("\\\\n")) {
                String url = part.trim().replace("\"", "");
                if (url.startsWith("http") && BrowserActivity.looksLikeMedia(url)) {
                    take(url);
                    return;
                }
            }
        });
    }

    /** First file wins: a page that offers several is still one video to him. */
    private void take(String url) {
        if (done || url == null || !url.startsWith("http") || isFinishing() || isDestroyed()) return;
        done = true;
        Intent intent = new Intent(this, DownloadService.class);
        intent.setAction(DownloadService.ACTION_START);
        intent.putExtra(DownloadService.EXTRA_URL, url);
        intent.putExtra(DownloadService.EXTRA_QUALITY, "best");
        intent.putExtra(DownloadService.EXTRA_PLAYLIST, false);
        startForegroundService(intent);
        toast(getString(R.string.capture_found));
        finish();
    }

    /** Nothing came out of the page, so he gets the page itself, where he can look. */
    private void giveUp() {
        if (done || isFinishing() || isDestroyed()) return;
        done = true;
        Intent browser = new Intent(this, BrowserActivity.class);
        browser.putExtra("url", pageUrl);
        startActivity(browser);
        toast(getString(R.string.capture_none));
        finish();
    }

    @Override
    protected void onDestroy() {
        done = true;
        handler.removeCallbacksAndMessages(null);
        if (web != null) {
            try {
                web.stopLoading();
                web.setWebViewClient(new WebViewClient());
                web.destroy();
            } catch (Throwable ignored) {
                // Tearing a WebView down must never be what closes the app.
            }
            web = null;
        }
        super.onDestroy();
    }

    private void toast(String message) {
        Toast toast = Toast.makeText(this, message, Toast.LENGTH_SHORT);
        toast.setGravity(Gravity.BOTTOM, 0, dp(80));
        toast.show();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
