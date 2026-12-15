package app.nazzel.android;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.DownloadListener;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * A small browser that exists for one reason: the file a page will not give you
 * as a link. He navigates to the page, and this listens to what the page actually
 * fetches - a media request that is already on the wire - and offers it as a
 * download.
 *
 * Nothing here is scraped from a site's HTML by pattern alone: a link is offered
 * because the page asked for that file, or because an element on it points at one.
 * A tap queues it through the same engine as everything else, so a link that
 * yt-dlp can handle gets its title, quality and merging, and a plain file gets
 * downloaded as a plain file.
 */
public class BrowserActivity extends Activity {

    private static final String HOME = "https://www.google.com";
    private static final int MAX_SNIFFED = 40;

    private WebView web;
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private boolean closed;
    private EditText address;
    private ProgressBar progress;
    private LinearLayout sniffList;
    private TextView sniffEmpty;
    private TextView sniffCount;

    private final LinkedHashSet<String> sniffed = new LinkedHashSet<>();
    private final List<String> order = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_browser);

        web = findViewById(R.id.web);
        address = findViewById(R.id.address);
        progress = findViewById(R.id.webProgress);
        sniffList = findViewById(R.id.sniffList);
        sniffEmpty = findViewById(R.id.sniffEmpty);
        sniffCount = findViewById(R.id.sniffCount);

        findViewById(R.id.webBack).setOnClickListener(view -> {
            if (web.canGoBack()) web.goBack();
        });
        findViewById(R.id.webGo).setOnClickListener(view -> open(address.getText().toString().trim()));
        findViewById(R.id.sniffClear).setOnClickListener(view -> {
            synchronized (sniffed) {
                sniffed.clear();
                order.clear();
            }
            renderSniffed();
        });
        findViewById(R.id.webClose).setOnClickListener(view -> finish());

        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setUserAgentString(settings.getUserAgentString().replace("; wv", ""));

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return false;
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                address.setText(url);
                progress.setVisibility(View.VISIBLE);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                progress.setVisibility(View.GONE);
                address.setText(url);
                collectFromPage(view);
                // A player sets its source a moment after the page is done: Facebook's
                // reel, for one, is empty at onPageFinished and full a second later.
                // Three more looks cost nothing and catch it.
                for (long delay : new long[]{1500, 4000, 9000, 15000}) {
                    handler.postDelayed(() -> collectFromPage(web), delay);
                }
            }

            /**
             * A media request the page itself made. This runs off the main thread,
             * so it only records; the screen is redrawn on the main thread after.
             */
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                String url = request.getUrl() == null ? null : request.getUrl().toString();
                if (url != null && looksLikeMedia(url)) note(url);
                return null;
            }
        });

        // A link the page offered as a download goes straight to the queue.
        web.setDownloadListener((url, userAgent, contentDisposition, mimeType, length) -> {
            note(url);
            queue(url);
        });

        open(getIntent() != null && getIntent().getStringExtra("url") != null
                ? getIntent().getStringExtra("url") : HOME);
        renderSniffed();
    }

    private void open(String raw) {
        String url = raw == null ? "" : raw.trim();
        if (url.isEmpty()) return;
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            url = "https://" + url;
        }
        web.loadUrl(url);
    }

    /** Media elements the page holds, even ones it has not fetched yet. */
    private void collectFromPage(WebView view) {
        if (closed || view == null || isFinishing() || isDestroyed()) return;
        String js = "(function(){var out=[];"
                + "document.querySelectorAll('video,audio,source').forEach(function(el){"
                + "if(el.src)out.push(el.src);"
                + "if(el.currentSrc)out.push(el.currentSrc);"
                + "if(el.getAttribute('data-src'))out.push(el.getAttribute('data-src'));});"
                + "document.querySelectorAll('a[href]').forEach(function(a){"
                + "var h=a.href;if(/\\.(mp4|webm|m4a|mp3|mkv|m3u8|mpd|zip|pdf|apk|ts)(\\?|$)/i.test(h))out.push(h);});"
                + "return out.join('\\n');})()";
        view.evaluateJavascript(js, value -> {
            if (value == null || value.isEmpty() || "null".equals(value)) return;
            String cleaned = value.replace("\\u003C", "<");
            for (String part : cleaned.split("\\\\n")) {
                String url = part.trim().replace("\"", "");
                if (url.startsWith("http") && looksLikeMedia(url)) note(url);
            }
        });
    }

    /** What counts as a file worth offering: an extension, not a guess about the site. */
    static boolean looksLikeMedia(String url) {
        String lower = url.toLowerCase(Locale.US);
        int cut = lower.indexOf('?');
        String path = cut < 0 ? lower : lower.substring(0, cut);
        String[] extensions = {".mp4", ".webm", ".mkv", ".m4a", ".mp3", ".aac", ".ogg", ".opus",
                ".flac", ".m3u8", ".mpd", ".ts", ".zip", ".pdf", ".apk", ".7z", ".rar"};
        for (String extension : extensions) {
            if (path.endsWith(extension)) return true;
        }
        return false;
    }

    private void note(String url) {
        boolean added;
        synchronized (sniffed) {
            added = sniffed.add(url);
            if (added) order.add(0, url);
            while (order.size() > MAX_SNIFFED) {
                String dropped = order.remove(order.size() - 1);
                sniffed.remove(dropped);
            }
        }
        if (added) runOnUiThread(this::renderSniffed);
    }

    private void renderSniffed() {
        List<String> items;
        synchronized (sniffed) {
            items = new ArrayList<>(order);
        }
        sniffList.removeAllViews();
        sniffEmpty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
        sniffCount.setText(items.isEmpty() ? "" : getString(R.string.sniff_count, items.size()));
        for (String url : items) sniffList.addView(sniffRow(url));
    }

    private View sniffRow(String url) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.bg_card);
        int pad = dp(10);
        row.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(6);
        row.setLayoutParams(params);

        TextView name = new TextView(this);
        name.setText(shortName(url));
        name.setTextColor(getColor(R.color.text));
        name.setTextSize(12f);
        name.setMaxLines(2);
        name.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(name);

        Button get = new Button(this);
        get.setText(getString(R.string.sniff_take));
        get.setAllCaps(false);
        get.setTextSize(12f);
        get.setTextColor(getColor(R.color.accent));
        get.setBackgroundResource(R.drawable.bg_ghost);
        get.setStateListAnimator(null);
        get.setOnClickListener(view -> queue(url));
        row.addView(get, new LinearLayout.LayoutParams(dp(76), dp(40)));

        return row;
    }

    /** The file name a person would recognise, with the host for context. */
    private static String shortName(String url) {
        try {
            android.net.Uri uri = android.net.Uri.parse(url);
            String last = uri.getLastPathSegment();
            String host = uri.getHost() == null ? "" : uri.getHost();
            if (last == null || last.isEmpty()) return host;
            return host + "\n" + last;
        } catch (Exception e) {
            return url;
        }
    }

    private void queue(String url) {
        Intent intent = new Intent(this, DownloadService.class);
        intent.setAction(DownloadService.ACTION_START);
        intent.putExtra(DownloadService.EXTRA_URL, url);
        intent.putExtra(DownloadService.EXTRA_QUALITY, "best");
        intent.putExtra(DownloadService.EXTRA_PLAYLIST, false);
        startForegroundService(intent);
        Toast toast = Toast.makeText(this, getString(R.string.sniff_queued), Toast.LENGTH_SHORT);
        toast.setGravity(Gravity.BOTTOM, 0, dp(80));
        toast.show();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onDestroy() {
        closed = true;
        handler.removeCallbacksAndMessages(null);
        if (web != null) {
            try {
                android.view.ViewGroup parent = (android.view.ViewGroup) web.getParent();
                if (parent != null) parent.removeView(web);
                web.stopLoading();
                web.destroy();
            } catch (Throwable ignored) {
                // Closing a page must never be what closes the app.
            }
            web = null;
        }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) {
            web.goBack();
            return;
        }
        super.onBackPressed();
    }
}
