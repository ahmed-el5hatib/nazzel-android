package app.nazzel.android;

import android.Manifest;
import android.app.Activity;
import android.app.DownloadManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import com.yausername.youtubedl_android.YoutubeDL;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * One screen: a link, a button, what the download is doing, and what it has
 * already saved. The desktop window's list and settings are the reference; on a
 * phone the same pieces are stacked instead of spread across a window.
 */
public class MainActivity extends androidx.fragment.app.FragmentActivity {

    private EditText urlField;
    private Button goButton;
    private Button pasteButton;
    private Button cancelButton;
    private Button pauseButton;
    private Button updateButton;
    private android.widget.CheckBox wifiCheck;
    private android.widget.Spinner qualitySpinner;
    private android.widget.Spinner subtitleSpinner;
    private android.widget.CheckBox transcriptCheck;
    private android.widget.CheckBox playlistCheck;
    private android.widget.CheckBox archiveCheck;
    private TextView clipboardChip;
    private TextView updateBanner;
    private TextView storageLine;
    private EditText searchField;
    private String searchQuery = "";
    /** Set once the lock has been satisfied for this opening of the window. */
    private boolean unlocked = false;
    private TextView lockRow;
    /** The newest release this app has seen, so the banner and the dialog agree. */
    private Updater.Info latestRelease;
    private JobStore store;
    private androidx.drawerlayout.widget.DrawerLayout drawer;
    /** Queue shows everything; the library shows only what is finished. */
    private boolean libraryOnly = false;
    private Button openButton;
    private ProgressBar bar;
    private TextView statusView;
    private TextView logView;
    private TextView engineView;
    private TextView historyEmpty;
    private LinearLayout historyList;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private int lastRenderedStatus = -1;
    private int lastHistorySize = -1;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            render();
            handler.postDelayed(this, 400);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        bind();
        askForNotifications();
        handleShare(getIntent());
        enforceLock();
        renderEngine();
        renderHistory();
        showLastCrash();
    }

    /**
     * If the last run died, say so and put the trace where he can send it. Nothing is
     * hidden: the same text the log would have.
     */
    private void showLastCrash() {
        java.io.File file = new java.io.File(getFilesDir(), NazzelApp.CRASH_FILE);
        if (!file.exists()) return;
        String text;
        try {
            byte[] bytes = new byte[(int) Math.min(file.length(), 64 * 1024)];
            try (java.io.FileInputStream in = new java.io.FileInputStream(file)) {
                int read = in.read(bytes);
                text = read > 0 ? new String(bytes, 0, read, java.nio.charset.StandardCharsets.UTF_8) : "";
            }
        } catch (Exception e) {
            file.delete();
            return;
        }
        if (text.isEmpty()) {
            file.delete();
            return;
        }
        String shown = text.length() > 1400 ? text.substring(0, 1400) : text;
        new android.app.AlertDialog.Builder(this)
                .setTitle(getString(R.string.crash_title))
                .setMessage(shown)
                .setPositiveButton(getString(R.string.crash_copy), (dialog, which) -> {
                    android.content.ClipboardManager clipboard =
                            (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (clipboard != null) {
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("nazzel crash", text));
                    }
                    toast(getString(R.string.crash_copied));
                })
                .setNeutralButton(getString(R.string.crash_clear), (dialog, which) -> file.delete())
                .setNegativeButton(getString(R.string.cancel), null)
                .show();
    }

    private String lastClipboard;

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(tick);
        offerClipboard();
        // Coming back from the "install unknown apps" switch finishes a waiting install.
        Updater.resumePending(this);
        checkForUpdate(false);
        autoPasteOnce();
        Engine.updateQuietly(this);
        renderStorage();
    }

    /**
     * The release feed is read at most a few times a day on its own, and on every
     * open when he asks. A check costs one small request; a download costs him data,
     * so that only ever happens on his tap, and never while a download is running.
     */
    private void checkForUpdate(boolean force) {
        long last = Prefs.updateCheckedAt(this);
        // Half an hour, not six hours: a release he was told about an hour ago is not a
        // reason to keep telling him he is up to date.
        long halfHour = 30L * 60L * 1000L;
        if (!force && System.currentTimeMillis() - last < halfHour) {
            Updater.Info known = latestRelease;
            if (known != null && known.newer) showUpdateBanner(known);
            return;
        }
        new Thread(() -> {
            Updater.Info info = Updater.check(this);
            Prefs.setUpdateCheckedAt(this, System.currentTimeMillis());
            runOnUiThread(() -> {
                latestRelease = info;
                if (info.error != null) {
                    if (force) toast(getString(R.string.update_check_failed, info.error));
                    return;
                }
                if (info.newer) {
                    showUpdateBanner(info);
                } else if (force) {
                    toast(getString(R.string.update_check_current, info.current,
                            info.version, info.source));
                }
            });
        }, "nazzel-update-check").start();
    }

    private void showUpdateBanner(Updater.Info info) {
        if (updateBanner == null) return;
        updateBanner.setText(getString(R.string.update_banner, info.version));
        updateBanner.setVisibility(View.VISIBLE);
        updateBanner.setOnClickListener(view -> UpdateDialog.show(this, info));
    }

    /**
     * Android 10 and later let only the app with focus read the clipboard, so a
     * background watcher is not possible and pretending otherwise would be a lie.
     * What is possible is this: when the window comes forward, a link he just
     * copied is offered in one tap. Nothing is queued without that tap, the same
     * rule the desktop watcher follows.
     */
    private void offerClipboard() {
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null || !clipboard.hasPrimaryClip()) return;
        ClipData clip = clipboard.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) return;
        CharSequence text = clip.getItemAt(0).coerceToText(this);
        if (text == null) return;
        String link = text.toString().trim();
        if (!link.startsWith("http://") && !link.startsWith("https://")) return;
        if (link.equals(urlField.getText().toString().trim())) return;
        lastClipboard = link;
        clipboardChip.setText(getString(R.string.clipboard_found));
        clipboardChip.setVisibility(View.VISIBLE);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(tick);
        super.onPause();
    }

    private void bind() {
        urlField = findViewById(R.id.url);
        goButton = findViewById(R.id.go);
        pasteButton = findViewById(R.id.paste);
        cancelButton = findViewById(R.id.cancel);
        updateButton = findViewById(R.id.updateTools);
        openButton = findViewById(R.id.openDownloads);
        bar = findViewById(R.id.bar);
        statusView = findViewById(R.id.status);
        logView = findViewById(R.id.log);
        engineView = findViewById(R.id.engineLine);
        historyEmpty = findViewById(R.id.historyEmpty);
        pauseButton = findViewById(R.id.pause);
        wifiCheck = findViewById(R.id.wifi);
        qualitySpinner = findViewById(R.id.quality);
        clipboardChip = findViewById(R.id.clipboardChip);
        updateBanner = findViewById(R.id.updateBanner);
        searchField = findViewById(R.id.searchField);
        searchField.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(android.text.Editable text) {
                // Folded the same way the titles are, so "محاضره" finds "محاضرة".
                searchQuery = Arabic.fold(text.toString().trim());
                lastHistorySize = -1;
                renderHistory();
            }
        });
        storageLine = findViewById(R.id.storageLine);
        storageLine.setOnClickListener(view -> askToClearTemp());
        qualitySpinner.setAdapter(new QualityAdapter(getResources().getStringArray(R.array.quality_names)));
        transcriptCheck = findViewById(R.id.transcript);
        transcriptCheck.setChecked(Prefs.transcript(this));
        transcriptCheck.setOnCheckedChangeListener((button, checked) -> Prefs.setTranscript(this, checked));
        subtitleSpinner = findViewById(R.id.subtitles);
        subtitleSpinner.setAdapter(new QualityAdapter(getResources().getStringArray(R.array.subtitle_names)));
        subtitleSpinner.setSelection(subtitleIndex(Prefs.subtitleLangs(this)));
        subtitleSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                Prefs.setSubtitleLangs(MainActivity.this, subtitleValue(position));
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });
        playlistCheck = findViewById(R.id.playlist);
        archiveCheck = findViewById(R.id.archive);
        archiveCheck.setChecked(Prefs.playlistArchive(this));
        archiveCheck.setOnCheckedChangeListener((button, checked) -> Prefs.setPlaylistArchive(this, checked));
        android.widget.CheckBox chargingCheck = findViewById(R.id.charging);
        chargingCheck.setChecked(Prefs.chargingOnly(this));
        chargingCheck.setOnCheckedChangeListener(
                (button, checked) -> Prefs.setChargingOnly(this, checked));
        wifiCheck.setChecked(Prefs.wifiOnly(this));
        wifiCheck.setOnCheckedChangeListener((button, checked) -> Prefs.setWifiOnly(this, checked));
        clipboardChip.setOnClickListener(view -> {
            String link = lastClipboard;
            if (link != null) {
                urlField.setText(link);
                clipboardChip.setVisibility(View.GONE);
            }
        });
        store = JobStore.get(this);
        drawer = findViewById(R.id.drawer);
        findViewById(R.id.menuButton).setOnClickListener(view -> drawer.openDrawer(
                androidx.core.view.GravityCompat.START));
        findViewById(R.id.navQueue).setOnClickListener(view -> showScreen(false));
        findViewById(R.id.navLibrary).setOnClickListener(view -> showScreen(true));
        findViewById(R.id.navBackup).setOnClickListener(view -> {
            drawer.closeDrawers();
            askBackup();
        });
        findViewById(R.id.navCheckUpdate).setOnClickListener(view -> {
            drawer.closeDrawers();
            toast(getString(R.string.update_checking));
            checkForUpdate(true);
        });
        findViewById(R.id.navClearHistory).setOnClickListener(view -> {
            drawer.closeDrawers();
            new android.app.AlertDialog.Builder(this)
                    .setTitle(getString(R.string.history_clear_title))
                    .setMessage(getString(R.string.history_clear_body))
                    .setNegativeButton(getString(R.string.cancel), null)
                    .setPositiveButton(getString(R.string.history_clear), (dialog, which) -> {
                        int removed = store.clearFinished();
                        lastHistorySize = -1;
                        renderHistory();
                        toast(getString(R.string.history_cleared) + " (" + removed + ")");
                    })
                    .show();
        });
        findViewById(R.id.navFolders).setOnClickListener(view -> {
            drawer.closeDrawers();
            startActivity(new Intent(this, FoldersActivity.class));
        });
        findViewById(R.id.navDevice).setOnClickListener(view -> {
            drawer.closeDrawers();
            startActivity(new Intent(this, DeviceMediaActivity.class));
        });
        findViewById(R.id.navWatch).setOnClickListener(view -> {
            drawer.closeDrawers();
            startActivity(new Intent(this, WatchActivity.class));
        });
        findViewById(R.id.navBrowser).setOnClickListener(view -> {
            drawer.closeDrawers();
            startActivity(new Intent(this, BrowserActivity.class));
        });
        findViewById(R.id.navStats).setOnClickListener(view -> {
            drawer.closeDrawers();
            showStats();
        });
        lockRow = findViewById(R.id.navLock);
        paintLockRow();
        lockRow.setOnClickListener(view -> toggleLock());
        findViewById(R.id.navUpdate).setOnClickListener(view -> {
            drawer.closeDrawers();
            UpdateDialog.show(this, latestRelease);
        });
        findViewById(R.id.navAbout).setOnClickListener(view -> {
            drawer.closeDrawers();
            AboutDialog.show(this);
        });
        historyList = findViewById(R.id.historyList);

        goButton.setOnClickListener(view -> startDownload());
        pasteButton.setOnClickListener(view -> pasteLink());
        cancelButton.setOnClickListener(view -> cancelDownload());
        pauseButton.setOnClickListener(view -> togglePause());
        updateButton.setOnClickListener(view -> updateEngine());
        openButton.setOnClickListener(view ->
                startActivity(new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)));
        findViewById(R.id.schedule).setOnClickListener(view -> askSchedule());
        findViewById(R.id.sectionButton).setOnClickListener(view -> askSection());
        findViewById(R.id.about).setOnClickListener(view -> AboutDialog.show(this));
    }

    /** One drawer, two destinations that exist today, and About where it already was. */
    private void showScreen(boolean library) {
        libraryOnly = library;
        lastHistorySize = -1;
        drawer.closeDrawers();
        renderHistory();
        render();
    }

    /** A job that already holds this link and is still on its way. */
    private Job activeWith(String url) {
        for (Job job : store.all()) {
            if (!url.equals(job.url)) continue;
            if (Job.QUEUED.equals(job.status) || Job.RUNNING.equals(job.status) || Job.PAUSED.equals(job.status)) {
                return job;
            }
        }
        return null;
    }

    private void startDownload() {
        String url = urlField.getText().toString().trim();
        if (url.isEmpty()) {
            toast(getString(R.string.no_url));
            return;
        }
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            toast("الرابط لازم يبدأ بـ http أو https");
            return;
        }
        // The same link twice is never what someone meant by pressing the button
        // twice: the second copy downloads the same file again, or trips over the
        // partial the first one is still writing. The desktop app refuses it, and
        // this is the same rule on the phone.
        if (activeWith(url) != null) {
            toast(getString(R.string.already_queued));
            return;
        }
        // Facebook answers a plain request with an error page and only a real browser
        // gets the video, so the engine has nothing to parse there. The page's own
        // player does expose the file and the in-app browser already lists what a page
        // fetches. Sending him there first is honest: a download that would fail, then
        // a wall, helps nobody. The other sites below still get the engine first,
        // because it does work on them, and fall back to the browser when it does not.
        if (browserFirst(url)) {
            // The hidden capture: the page loads out of sight, its own player exposes
            // the file, and he gets a download and a quality choice, not a browser.
            Intent capture = new Intent(this, CaptureActivity.class);
            capture.putExtra("url", url);
            startActivity(capture);
            return;
        }
        // He often copies a handful of links at once; each becomes its own job, and
        // the playlist chooser is skipped because it is about one list, not many links.
        List<String> links = new ArrayList<>();
        for (String token : url.split("\\s+")) {
            String clean = token.trim();
            if (clean.startsWith("http://") || clean.startsWith("https://")) links.add(clean);
        }
        if (links.size() > 1) {
            int refused = 0;
            for (String link : links) {
                if (activeWith(link) != null) {
                    refused++;
                    continue;
                }
                Intent each = new Intent(this, DownloadService.class);
                each.setAction(DownloadService.ACTION_START);
                each.putExtra(DownloadService.EXTRA_URL, link);
                each.putExtra(DownloadService.EXTRA_QUALITY, qualityValue());
                each.putExtra(DownloadService.EXTRA_PLAYLIST, false);
                each.putExtra(DownloadService.EXTRA_SUBS, subtitleValue());
                each.putExtra(DownloadService.EXTRA_TRANSCRIPT, transcriptCheck.isChecked());
                startForegroundService(each);
            }
            toast(getString(R.string.multi_queued, links.size() - refused));
            if (refused > 0) toast(getString(R.string.already_queued));
            render();
            return;
        }
        // A playlist is a menu before it is a download: he sees what is in it and
        // keeps what he wants, and only then does anything queue.
        if (playlistCheck.isChecked()) {
            Intent chooser = new Intent(this, PlaylistActivity.class);
            chooser.putExtra(PlaylistActivity.EXTRA_URL, url);
            chooser.putExtra(PlaylistActivity.EXTRA_QUALITY, qualityValue());
            chooser.putExtra(DownloadService.EXTRA_SUBS, subtitleValue());
            chooser.putExtra(DownloadService.EXTRA_TRANSCRIPT, transcriptCheck.isChecked());
            startActivity(chooser);
            return;
        }
        Intent intent = new Intent(this, DownloadService.class);
        intent.setAction(DownloadService.ACTION_START);
        intent.putExtra(DownloadService.EXTRA_URL, url);
        intent.putExtra(DownloadService.EXTRA_QUALITY, qualityValue());
        intent.putExtra(DownloadService.EXTRA_PLAYLIST, false);
        intent.putExtra(DownloadService.EXTRA_SUBS, subtitleValue());
        intent.putExtra(DownloadService.EXTRA_TRANSCRIPT, transcriptCheck.isChecked());
        startForegroundService(intent);
        render();
    }

    /**
     * A time he picks, for one link. The phone's alarm clock owns the wait, so a
     * closed app or a restarted phone does not lose the job; the dialog says the
     * alarm is not to the second rather than implying it is.
     */
    private void askSchedule() {
        String url = urlField.getText().toString().trim();
        if (url.isEmpty()) {
            toast(getString(R.string.no_url));
            return;
        }
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            toast("الرابط لازم يبدأ بـ http أو https");
            return;
        }
        if (playlistCheck.isChecked()) {
            toast(getString(R.string.schedule_single_only));
            return;
        }
        final java.util.Calendar cal = java.util.Calendar.getInstance();
        new android.app.DatePickerDialog(this, (dateView, year, month, day) ->
                new android.app.TimePickerDialog(this, (timeView, hour, minute) -> {
                    cal.set(year, month, day, hour, minute, 0);
                    cal.set(java.util.Calendar.MILLISECOND, 0);
                    if (cal.getTimeInMillis() <= System.currentTimeMillis()) {
                        toast(getString(R.string.schedule_past));
                        return;
                    }
                    scheduleJob(url, cal.getTimeInMillis());
                }, cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE), false).show(),
                cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH),
                cal.get(java.util.Calendar.DAY_OF_MONTH)).show();
    }

    /**
     * A slice of a video: the one thing a download manager can give that a player
     * cannot. ffmpeg does the cutting, so without it the screen says so instead of
     * silently downloading the whole file.
     */
    private void askSection() {
        String url = urlField.getText().toString().trim();
        if (url.isEmpty()) {
            toast(getString(R.string.no_url));
            return;
        }
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            toast("الرابط لازم يبدأ بـ http أو https");
            return;
        }
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(18);
        body.setPadding(pad, pad, pad, pad);
        EditText from = new EditText(this);
        from.setHint(getString(R.string.section_from));
        from.setTextSize(13f);
        from.setSingleLine(true);
        body.addView(from);
        EditText to = new EditText(this);
        to.setHint(getString(R.string.section_to));
        to.setTextSize(13f);
        to.setSingleLine(true);
        body.addView(to);

        new android.app.AlertDialog.Builder(this)
                .setTitle(getString(R.string.section_title))
                .setView(body)
                .setNegativeButton(getString(R.string.cancel), null)
                .setPositiveButton(getString(R.string.download), (dialog, which) -> {
                    String start = seconds(from.getText().toString());
                    String end = seconds(to.getText().toString());
                    if (start == null || end == null || toSeconds(end) <= toSeconds(start)) {
                        toast(getString(R.string.section_bad));
                        return;
                    }
                    startSection(url, start + "-" + end);
                })
                .show();
    }

    private void startSection(String url, String range) {
        Intent intent = new Intent(this, DownloadService.class);
        intent.setAction(DownloadService.ACTION_START);
        intent.putExtra(DownloadService.EXTRA_URL, url);
        intent.putExtra(DownloadService.EXTRA_QUALITY, qualityValue());
        intent.putExtra(DownloadService.EXTRA_PLAYLIST, false);
        intent.putExtra(DownloadService.EXTRA_SUBS, subtitleValue());
        intent.putExtra(DownloadService.EXTRA_TRANSCRIPT, transcriptCheck.isChecked());
        intent.putExtra(DownloadService.EXTRA_SECTION, range);
        startForegroundService(intent);
        render();
    }

    /** "1:30" or "0:01:30" or "90" becomes 00:01:30, the form yt-dlp takes. */
    private static String seconds(String typed) {
        String clean = typed == null ? "" : typed.trim().replace('٫', ':');
        if (clean.isEmpty() || clean.endsWith(":")) return null;
        String[] parts = clean.split(":");
        int total = 0;
        try {
            for (String part : parts) {
                if (part.isEmpty()) return null;
                total = total * 60 + Integer.parseInt(part);
            }
        } catch (NumberFormatException e) {
            return null;
        }
        if (total < 0) return null;
        return String.format(Locale.US, "%02d:%02d:%02d", total / 3600, (total % 3600) / 60, total % 60);
    }

    private static int toSeconds(String clock) {
        int total = 0;
        for (String part : clock.split(":")) total = total * 60 + Integer.parseInt(part);
        return total;
    }

    private void scheduleJob(String url, long at) {
        Job job = new Job("job-" + System.currentTimeMillis(), url);
        job.quality = qualityValue();
        job.subtitles = subtitleValue();
        job.transcript = transcriptCheck.isChecked();
        job.notBefore = at;
        store.add(job);
        Scheduler.armNext(this);
        lastHistorySize = -1;
        renderHistory();
        toast(getString(R.string.scheduled, Scheduler.describe(at)));
    }

    /**
     * The widget's button. The clipboard is readable only with focus, which is why
     * this waits for onResume instead of doing it when the tap arrives.
     */
    private void autoPasteOnce() {
        if (getIntent() == null || !getIntent().getBooleanExtra(NazzelWidget.EXTRA_AUTO_PASTE, false)) return;
        getIntent().removeExtra(NazzelWidget.EXTRA_AUTO_PASTE);
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null || !clipboard.hasPrimaryClip()) {
            toast(getString(R.string.paste_empty));
            return;
        }
        ClipData clip = clipboard.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) {
            toast(getString(R.string.paste_empty));
            return;
        }
        CharSequence text = clip.getItemAt(0).coerceToText(this);
        if (text == null) return;
        for (String token : text.toString().trim().split("\\s+")) {
            String link = token.trim();
            if (link.startsWith("http://") || link.startsWith("https://")) {
                urlField.setText(link);
                startDownload();
                return;
            }
        }
        toast(getString(R.string.paste_empty));
    }

    /** The same two actions the notification carries, so the screen and the shade agree. */
    private void togglePause() {
        Job running = runningJob();
        Job paused = pausedJob();
        Intent intent = new Intent(this, DownloadService.class);
        if (running != null) {
            intent.setAction(DownloadService.ACTION_PAUSE);
        } else if (paused != null) {
            intent.setAction(DownloadService.ACTION_RESUME);
        } else {
            return;
        }
        startService(intent);
    }

    private Job runningJob() {
        for (Job job : store.all()) if (Job.RUNNING.equals(job.status)) return job;
        return null;
    }

    private Job pausedJob() {
        for (Job job : store.all()) if (Job.PAUSED.equals(job.status)) return job;
        return null;
    }

    /** The subtitle choice, as yt-dlp's --sub-langs value; the first row means none. */
    private String subtitleValue() {
        return subtitleValue(subtitleSpinner.getSelectedItemPosition());
    }

    private static String subtitleValue(int position) {
        switch (position) {
            case 1: return "ar";
            case 2: return "en";
            case 3: return "ar,en";
            default: return "";
        }
    }

    private static int subtitleIndex(String langs) {
        if ("ar".equals(langs)) return 1;
        if ("en".equals(langs)) return 2;
        if ("ar,en".equals(langs)) return 3;
        return 0;
    }

    /** The spinner's position is the quality the job is asked for. */
    private String qualityValue() {
        switch (qualitySpinner.getSelectedItemPosition()) {
            case 1: return "1080";
            case 2: return "720";
            case 3: return "480";
            case 4: return "audio";
            default: return "best";
        }
    }

    private void cancelDownload() {
        Intent intent = new Intent(this, DownloadService.class);
        intent.setAction(DownloadService.ACTION_CANCEL);
        startService(intent);
    }

    private void pasteLink() {
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null || !clipboard.hasPrimaryClip()) {
            toast("الحافظة فاضية");
            return;
        }
        ClipData clip = clipboard.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) return;
        CharSequence text = clip.getItemAt(0).coerceToText(this);
        if (text != null) urlField.setText(text.toString().trim());
    }

    private void updateEngine() {
        updateButton.setEnabled(false);
        engineView.setText(getString(R.string.engine_updating));
        new Thread(() -> {
            String message;
            try {
                Engine.ensureReady(this);
                YoutubeDL.UpdateStatus status =
                        YoutubeDL.getInstance().updateYoutubeDL(this, YoutubeDL.UpdateChannel._STABLE);
                String version = YoutubeDL.getInstance().versionName(this);
                Engine.setVersion(version);
                message = (status == YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE
                        ? "yt-dlp محدّث بالفعل"
                        : getString(R.string.engine_updated))
                        + " — الإصدار: " + (version == null ? "?" : version);
            } catch (Throwable t) {
                message = "التحديث فشل: " + (t.getMessage() == null ? t.toString() : t.getMessage());
            }
            String finalMessage = message;
            runOnUiThread(() -> {
                updateButton.setEnabled(true);
                toast(finalMessage);
                renderEngine();
            });
        }, "nazzel-engine-update").start();
    }

    private void render() {
        int status = State.status;
        float percent = State.percent;

        boolean running = status == State.RUNNING;
        boolean pausedJob = pausedJob() != null;
        pauseButton.setVisibility(running || pausedJob ? View.VISIBLE : View.GONE);
        if (pausedJob) pauseButton.setText(getString(R.string.resume));
        cancelButton.setVisibility(running ? View.VISIBLE : View.GONE);
        goButton.setEnabled(!running);
        goButton.setAlpha(running ? 0.5f : 1f);

        if (running) {
            if (percent >= 0) {
                bar.setIndeterminate(false);
                bar.setProgress((int) Math.max(0, Math.min(100, percent)));
            } else {
                bar.setIndeterminate(true);
            }
        } else {
            bar.setIndeterminate(false);
            bar.setProgress(status == State.DONE ? 100 : 0);
        }

        String line = State.message == null ? "" : State.message;
        if (running && percent >= 0) {
            line = String.format(Locale.US, "%s %.1f%%", line, percent);
            if (State.etaSeconds > 0) line += " · " + getString(R.string.eta, clock(State.etaSeconds));
        }
        if (status == State.IDLE) line = getString(R.string.status_idle);
        statusView.setText(line);

        List<String> tail = State.logTail(6);
        logView.setText(String.join("\n", tail));

        if (status != lastRenderedStatus) {
            lastRenderedStatus = status;
            if (status == State.DONE || status == State.ERROR) renderHistory();
        }
    }

    private void renderEngine() {
        new Thread(() -> {
            String text;
            try {
                Engine.ensureReady(this);
                String version = Engine.version() == null ? "?" : Engine.version();
                text = Engine.hasFfmpeg()
                        ? getString(R.string.engine_ready, version)
                        : getString(R.string.engine_no_ffmpeg, version);
            } catch (Throwable t) {
                text = getString(R.string.engine_missing,
                        t.getMessage() == null ? t.toString() : t.getMessage());
            }
            String finalText = text;
            runOnUiThread(() -> engineView.setText(finalText));
        }, "nazzel-engine-line").start();
    }

    private void renderHistory() {
        List<Job> jobs = new ArrayList<>();
        for (Job job : store.all()) {
            if (libraryOnly && !Job.DONE.equals(job.status)) continue;
            if (!searchQuery.isEmpty()) {
                // The link is searchable too: the desktop app matches title, host and URL,
                // and a row whose title the site rewrote is still findable by the address
                // it came from.
                if (!Arabic.contains(job.fileName, searchQuery)
                        && !Arabic.contains(job.title, searchQuery)
                        && !Arabic.contains(job.url, searchQuery)) continue;
            }
            jobs.add(job);
        }
        if (jobs.size() == lastHistorySize) return;
        lastHistorySize = jobs.size();
        historyList.removeAllViews();
        historyEmpty.setVisibility(jobs.isEmpty() ? View.VISIBLE : View.GONE);
        for (Job job : jobs) {
            historyList.addView(jobRow(job));
        }
    }

    private View jobRow(Job job) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackgroundResource(R.drawable.bg_card);
        int pad = dp(14);
        row.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(8);
        row.setLayoutParams(params);

        TextView name = new TextView(this);
        name.setText(job.fileName == null || job.fileName.isEmpty() ? job.title : job.fileName);
        name.setTextColor(getColor(R.color.text));
        name.setTextSize(13.5f);
        name.setMaxLines(2);
        row.addView(name);

        TextView meta = new TextView(this);
        meta.setText(statusLine(job));
        meta.setTextColor(getColor(colourFor(job)));
        meta.setTextSize(11.5f);
        meta.setPadding(0, dp(4), 0, 0);
        row.addView(meta);

        if (Job.DONE.equals(job.status) && job.fileUri != null && !job.fileUri.isEmpty()) {
            row.setOnClickListener(view -> openSaved(job.fileUri,
                    job.fileName == null || job.fileName.isEmpty() ? job.title : job.fileName));
        }
        row.setOnLongClickListener(view -> {
            showRowActions(job);
            return true;
        });
        if (Job.ERROR.equals(job.status) && job.url != null && job.url.startsWith("http")) {
            // A site the engine cannot extract is still a page the browser can open,
            // and the browser lists what that page actually fetches.
            Button open = new Button(this);
            open.setText(getString(R.string.open_in_browser));
            open.setAllCaps(false);
            open.setTextSize(12.5f);
            open.setTextColor(getColor(R.color.text));
            open.setBackgroundResource(R.drawable.bg_ghost);
            open.setStateListAnimator(null);
            LinearLayout.LayoutParams openParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
            openParams.topMargin = dp(8);
            open.setOnClickListener(view -> {
                Intent capture = new Intent(this, CaptureActivity.class);
                capture.putExtra("url", job.url);
                startActivity(capture);
            });
            row.addView(open, openParams);

            // The words the engine actually used, so a failure can be sent instead of
            // described. The screen shows a translation; this is the original.
            Button details = new Button(this);
            details.setText(getString(R.string.error_details));
            details.setAllCaps(false);
            details.setTextSize(12.5f);
            details.setTextColor(getColor(R.color.muted));
            details.setBackgroundResource(R.drawable.bg_ghost);
            details.setStateListAnimator(null);
            LinearLayout.LayoutParams detailsParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
            detailsParams.topMargin = dp(8);
            detailsParams.setMarginStart(dp(8));
            details.setOnClickListener(view -> copyJobDetails(job));
            row.addView(details, detailsParams);
        }
        if (Job.ERROR.equals(job.status) && job.errorAction != null
                && !Errors.NONE.equals(job.errorAction)) {
            Button fix = new Button(this);
            fix.setText(Errors.UPDATE.equals(job.errorAction)
                    ? getString(R.string.fix_update) : getString(R.string.fix_retry));
            fix.setAllCaps(false);
            fix.setTextSize(12.5f);
            fix.setTextColor(getColor(R.color.accent));
            fix.setBackgroundResource(R.drawable.bg_ghost);
            fix.setStateListAnimator(null);
            LinearLayout.LayoutParams fixParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
            fixParams.topMargin = dp(8);
            fix.setOnClickListener(view -> {
                if (Errors.UPDATE.equals(job.errorAction)) {
                    updateEngine();
                } else {
                    Intent intent = new Intent(this, DownloadService.class);
                    intent.setAction(DownloadService.ACTION_RETRY);
                    intent.putExtra(DownloadService.EXTRA_JOB, job.id);
                    startService(intent);
                }
            });
            row.addView(fix, fixParams);
        }
        return row;
    }

    private String statusLine(Job job) {
        switch (job.status) {
            case Job.RUNNING:
                return getString(R.string.status_running) + (job.percent >= 0
                        ? String.format(Locale.US, " %.0f%%", job.percent) : "");
            case Job.QUEUED:
                if (job.notBefore > System.currentTimeMillis()) {
                    return getString(R.string.status_scheduled, Scheduler.describe(job.notBefore));
                }
                return getString(R.string.status_idle) + " — في الطابور";
            case Job.PAUSED:
                return getString(R.string.status_paused);
            case Job.DONE:
                return getString(R.string.status_done) + " · " + humanBytes(job.bytes)
                        + (job.section == null || job.section.isEmpty()
                        ? "" : " · " + getString(R.string.section_tag));
            case Job.CANCELED:
                return getString(R.string.status_canceled);
            default:
                return job.error == null || job.error.isEmpty() ? getString(R.string.status_failed) : job.error;
        }
    }

    private int colourFor(Job job) {
        if (Job.DONE.equals(job.status)) return R.color.green;
        if (Job.ERROR.equals(job.status)) return R.color.red;
        if (Job.RUNNING.equals(job.status)) return R.color.accent;
        return R.color.muted;
    }

    /**
     * Video and audio open in the app's own player; anything else goes to whatever owns it.
     *
     * The type comes from the resolver, not from the text of the address: a finished
     * download is a MediaStore entry like content://media/external/downloads/1234, which
     * has no extension in it at all. Judging by the string sent every video to another
     * app, which is why the player looked like it did not work.
     */
    private void openSaved(String uriString, String title) {
        if (uriString == null || uriString.isEmpty()) {
            toast("مفيش ملف محفوظ للمهمة دي.");
            return;
        }
        Uri uri = Uri.parse(uriString);
        String mime = null;
        try {
            mime = getContentResolver().getType(uri);
        } catch (Exception ignored) {
            // A resolver that cannot answer falls through to the name.
        }
        if (mime == null || mime.isEmpty()) mime = mimeOf(title);
        boolean playable = mime != null && (mime.startsWith("video/") || mime.startsWith("audio/"));
        try {
            Intent intent;
            if (playable) {
                intent = new Intent(this, PlayerActivity.class);
                intent.putExtra(PlayerActivity.EXTRA_URI, uriString);
                intent.putExtra(PlayerActivity.EXTRA_TITLE, title);
                intent.putStringArrayListExtra(PlayerActivity.EXTRA_LIST, playableLibrary());
            } else {
                intent = new Intent(Intent.ACTION_VIEW);
                intent.setDataAndType(uri, mime == null ? "*/*" : mime);
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            startActivity(intent);
        } catch (Exception e) {
            toast("مفيش حاجة تقدر تفتح الملف ده — افتحه من مجلد التنزيلات.");
        }
    }

    /** What to make of a shared link: the same choices as the sheet in the capture screen. */
    private void askQualityThenDownload(String url) {
        String[] labels = getResources().getStringArray(R.array.quality_names);
        String[] values = {"best", "1080", "720", "480", "audio"};
        new android.app.AlertDialog.Builder(this)
                .setTitle(getString(R.string.share_pick))
                .setItems(labels, (dialog, which) -> {
                    Intent intent = new Intent(this, DownloadService.class);
                    intent.setAction(DownloadService.ACTION_START);
                    intent.putExtra(DownloadService.EXTRA_URL, url);
                    intent.putExtra(DownloadService.EXTRA_QUALITY, values[which]);
                    intent.putExtra(DownloadService.EXTRA_PLAYLIST, false);
                    intent.putExtra(DownloadService.EXTRA_SUBS, subtitleValue());
                    intent.putExtra(DownloadService.EXTRA_TRANSCRIPT, transcriptCheck.isChecked());
                    startForegroundService(intent);
                    render();
                })
                .show();
    }

    /** The failure as the engine wrote it, plus the last lines of the job log. */
    private void copyJobDetails(Job job) {
        StringBuilder text = new StringBuilder();
        text.append("nazzel ").append(Updater.currentVersion(this)).append('\n');
        text.append("url: ").append(job.url).append('\n');
        text.append("quality: ").append(job.quality).append(" · ffmpeg: ")
                .append(Engine.hasFfmpeg()).append('\n');
        text.append("error: ").append(job.error == null ? "" : job.error).append('\n');
        text.append("--- log ---\n");
        for (String line : State.logTail(40)) text.append(line).append('\n');
        android.content.ClipboardManager clipboard =
                (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (clipboard == null) return;
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("nazzel error", text.toString()));
        toast(getString(R.string.error_details_copied));
    }

    /** Everything finished and playable, in queue order, so the player can move between them. */
    private ArrayList<String> playableLibrary() {
        ArrayList<String> list = new ArrayList<>();
        for (Job job : store.all()) {
            if (!Job.DONE.equals(job.status) || job.fileUri == null || job.fileUri.isEmpty()) continue;
            String type = mimeOf(job.fileName == null ? job.title : job.fileName);
            if (type != null && (type.startsWith("video/") || type.startsWith("audio/"))) {
                list.add(job.fileUri);
            }
        }
        return list;
    }

    /** What a file name says it is, for when the resolver has no answer. */
    static String mimeOf(String name) {
        if (name == null) return null;
        String lower = name.toLowerCase(Locale.US);
        if (lower.endsWith(".mp4") || lower.endsWith(".m4v")) return "video/mp4";
        if (lower.endsWith(".mkv")) return "video/x-matroska";
        if (lower.endsWith(".webm")) return "video/webm";
        if (lower.endsWith(".m4a")) return "audio/mp4";
        if (lower.endsWith(".mp3")) return "audio/mpeg";
        if (lower.endsWith(".opus")) return "audio/opus";
        if (lower.endsWith(".ogg") || lower.endsWith(".oga")) return "audio/ogg";
        if (lower.endsWith(".flac")) return "audio/flac";
        return null;
    }

    /**
     * How much room is left, and how much this app is holding as temporary files.
     * The number is measured, not estimated, and the tap clears only what is
     * disposable: the queue, the library and his finished downloads are untouched.
     */
    private void renderStorage() {
        new Thread(() -> {
            String text;
            try {
                android.os.StatFs stat = new android.os.StatFs(getFilesDir().getAbsolutePath());
                long free = stat.getAvailableBytes();
                long total = stat.getTotalBytes();
                long temp = sizeOf(getCacheDir()) + sizeOf(DownloadService.workDir(this));
                text = getString(R.string.storage_line, humanBytes(free), humanBytes(total), humanBytes(temp));
            } catch (Throwable t) {
                text = getString(R.string.storage_checking);
            }
            String finalText = text;
            runOnUiThread(() -> storageLine.setText(finalText));
        }, "nazzel-storage").start();
    }

    private void askToClearTemp() {
        new android.app.AlertDialog.Builder(this)
                .setTitle(getString(R.string.storage_clear_title))
                .setMessage(getString(R.string.storage_clear_body))
                .setNegativeButton(getString(R.string.cancel), null)
                .setPositiveButton(getString(R.string.storage_clear_yes), (dialog, which) -> clearTemp())
                .show();
    }

    private void clearTemp() {
        new Thread(() -> {
            deleteInside(getCacheDir());
            deleteInside(DownloadService.workDir(this));
            Prefs.clearUpdateReady(this);
            updateBanner.setVisibility(View.GONE);
            long left = sizeOf(getCacheDir()) + sizeOf(DownloadService.workDir(this));
            runOnUiThread(() -> {
                toast(getString(R.string.storage_cleared, humanBytes(left)));
                renderStorage();
            });
        }, "nazzel-clear-temp").start();
    }

    private static void deleteInside(java.io.File dir) {
        java.io.File[] children = dir == null ? null : dir.listFiles();
        if (children == null) return;
        for (java.io.File child : children) {
            if (child.isDirectory()) deleteInside(child);
            child.delete();
        }
    }

    private static long sizeOf(java.io.File file) {
        if (file == null || !file.exists()) return 0L;
        if (file.isFile()) return file.length();
        java.io.File[] children = file.listFiles();
        if (children == null) return 0L;
        long total = 0L;
        for (java.io.File child : children) total += sizeOf(child);
        return total;
    }

    private static final int REQUEST_EXPORT = 21;
    private static final int REQUEST_IMPORT = 22;

    /**
     * One file, two directions. Export writes it wherever he picks; import merges
     * what is in it and never deletes what he already has, so importing the same
     * file twice changes nothing.
     */
    private void askBackup() {
        new android.app.AlertDialog.Builder(this)
                .setTitle(getString(R.string.backup_title))
                .setMessage(getString(R.string.backup_body))
                .setNegativeButton(getString(R.string.backup_import), (dialog, which) -> {
                    Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    pick.addCategory(Intent.CATEGORY_OPENABLE);
                    pick.setType("*/*");
                    startActivityForResult(pick, REQUEST_IMPORT);
                })
                .setPositiveButton(getString(R.string.backup_export), (dialog, which) -> {
                    Intent create = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    create.addCategory(Intent.CATEGORY_OPENABLE);
                    create.setType("application/json");
                    create.putExtra(Intent.EXTRA_TITLE, "nazzel-backup-" + dayStamp() + ".json");
                    startActivityForResult(create, REQUEST_EXPORT);
                })
                .show();
    }

    /** The sites that answer only a real browser, not a request. */
    static boolean browserFirst(String url) {
        String lower = url == null ? "" : url.toLowerCase(Locale.US);
        return lower.contains("facebook.com/") || lower.contains("fb.watch/")
                || lower.contains("fb.me/") || lower.contains("//fb.com/");
    }

    private static String dayStamp() {
        java.util.Calendar now = java.util.Calendar.getInstance();
        return String.format(Locale.US, "%04d-%02d-%02d",
                now.get(java.util.Calendar.YEAR),
                now.get(java.util.Calendar.MONTH) + 1,
                now.get(java.util.Calendar.DAY_OF_MONTH));
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (requestCode == REQUEST_EXPORT) {
            new Thread(() -> {
                String message;
                try (java.io.OutputStream out = getContentResolver().openOutputStream(uri)) {
                    if (out == null) throw new java.io.IOException("مش قادر أفتح الملف للكتابة");
                    Backup.exportTo(this, out);
                    message = getString(R.string.backup_exported,
                            store.all().size(), WatchStore.get(this).all().size());
                } catch (Exception e) {
                    message = getString(R.string.backup_failed,
                            e.getMessage() == null ? e.toString() : e.getMessage());
                }
                String finalMessage = message;
                runOnUiThread(() -> toast(finalMessage));
            }, "nazzel-backup-export").start();
        } else if (requestCode == REQUEST_IMPORT) {
            new Thread(() -> {
                Backup.Result result;
                try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
                    if (in == null) throw new java.io.IOException("مش قادر أقرأ الملف");
                    result = Backup.importFrom(this, in);
                } catch (Exception e) {
                    result = new Backup.Result();
                    result.error = e.getMessage() == null ? e.toString() : e.getMessage();
                }
                Backup.Result finalResult = result;
                runOnUiThread(() -> {
                    if (finalResult.error != null) {
                        toast(getString(R.string.backup_failed, finalResult.error));
                        return;
                    }
                    if (finalResult.jobsAdded == 0 && finalResult.watchesAdded == 0) {
                        toast(getString(R.string.backup_nothing));
                    } else {
                        toast(getString(R.string.backup_imported,
                                finalResult.jobsAdded, finalResult.watchesAdded));
                    }
                    lastHistorySize = -1;
                    renderHistory();
                    Scheduler.armWatches(this);
                });
            }, "nazzel-backup-import").start();
        }
    }

    /** Counted as files land, so the numbers survive the queue being trimmed. */
    private void showStats() {
        Stats.Summary stats = Stats.summary(this);
        String body = getString(R.string.stats_today) + ": "
                + getString(R.string.stats_line, (int) stats.todayFiles, humanBytes(stats.todayBytes)) + "\n"
                + getString(R.string.stats_week) + ": "
                + getString(R.string.stats_line, (int) stats.weekFiles, humanBytes(stats.weekBytes)) + "\n"
                + getString(R.string.stats_total) + ": "
                + getString(R.string.stats_line, (int) stats.totalFiles, humanBytes(stats.totalBytes));
        new android.app.AlertDialog.Builder(this)
                .setTitle(getString(R.string.stats_title))
                .setMessage(body)
                .setPositiveButton(getString(R.string.close), null)
                .show();
    }

    /**
     * The lock, when he turned it on. A phone that cannot ask (no fingerprint, no
     * PIN) is never locked out of its own app: it opens, and the drawer row says
     * the lock is not available rather than pretending.
     */
    private void enforceLock() {
        if (!Prefs.lock(this)) {
            unlocked = true;
            return;
        }
        if (!Lock.available(this)) {
            unlocked = true;
            return;
        }
        Lock.ask(this, getString(R.string.lock_title), getString(R.string.lock_sub),
                () -> unlocked = true,
                () -> {
                    if (!unlocked) finish();
                });
    }

    private void paintLockRow() {
        if (lockRow == null) return;
        String state;
        if (!Lock.available(this)) {
            state = getString(R.string.lock_unavailable);
        } else {
            state = Prefs.lock(this) ? getString(R.string.lock_on) : getString(R.string.lock_off);
        }
        lockRow.setText(getString(R.string.nav_lock, state));
    }

    /** Turning it on is behind the same check it enforces, so it cannot be done for him. */
    private void toggleLock() {
        drawer.closeDrawers();
        if (!Lock.available(this)) {
            toast(getString(R.string.lock_unavailable));
            return;
        }
        boolean enable = !Prefs.lock(this);
        Lock.ask(this, getString(enable ? R.string.lock_enable_title : R.string.lock_disable_title),
                getString(R.string.lock_sub),
                () -> {
                    Prefs.setLock(this, enable);
                    unlocked = true;
                    paintLockRow();
                    toast(getString(enable ? R.string.lock_enabled : R.string.lock_disabled));
                },
                () -> toast(getString(R.string.lock_unchanged)));
    }

    /**
     * A link shared into Nazzel from another app lands in the field and waits.
     * Sharing is an intention to download, not the download itself, so nothing
     * starts until he presses the button.
     */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleShare(intent);
    }

    /**
     * A link shared from another app. The text is usually the link plus a title, so the
     * first http(s) word is taken rather than the whole string, and a trailing bracket
     * or comma from the share text is trimmed off. From there it is the same path as a
     * pasted link: the hidden capture for the sites that need a browser, the queue with
     * a quality sheet for everything else.
     */
    private void handleShare(Intent intent) {
        if (intent == null || !Intent.ACTION_SEND.equals(intent.getAction())) return;
        CharSequence shared = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
        if (shared == null) return;
        for (String token : shared.toString().split("\\s+")) {
            String clean = token.trim();
            if (clean.startsWith("http://") || clean.startsWith("https://")) {
                clean = clean.replaceAll("[)\\],.;\"']+$", "");
                urlField.setText(clean);
                if (browserFirst(clean)) {
                    Intent capture = new Intent(this, CaptureActivity.class);
                    capture.putExtra("url", clean);
                    startActivity(capture);
                } else {
                    askQualityThenDownload(clean);
                }
                return;
            }
        }
    }

    /** Long press on a row: the three things worth doing with a finished file. */
    private void showRowActions(Job job) {
        List<String> labels = new ArrayList<>();
        boolean queued = Job.QUEUED.equals(job.status) || Job.PAUSED.equals(job.status);
        labels.add(getString(R.string.action_open));
        if (queued) {
            labels.add(getString(R.string.action_promote));
            labels.add(getString(R.string.action_demote));
        }
        if (Job.DONE.equals(job.status)) {
            labels.add(getString(R.string.convert_action));
            labels.add(getString(R.string.action_rename));
            labels.add(getString(R.string.action_delete));
        }
        if (job.url != null && job.url.startsWith("http")) {
            labels.add(getString(R.string.action_watch));
            labels.add(getString(R.string.action_subs));
        }
        labels.add(getString(R.string.action_forget));
        labels.add(getString(R.string.action_remove));
        new android.app.AlertDialog.Builder(this)
                .setTitle(job.fileName == null || job.fileName.isEmpty() ? job.title : job.fileName)
                .setItems(labels.toArray(new String[0]), (dialog, which) -> {
                    String choice = labels.get(which);
                    if (choice.equals(getString(R.string.action_open))) {
                        if (Job.DONE.equals(job.status) && job.fileUri != null) {
                            openSaved(job.fileUri, job.fileName == null ? job.title : job.fileName);
                        }
                    } else if (choice.equals(getString(R.string.action_promote))) {
                        store.promote(job.id);
                        lastHistorySize = -1;
                        renderHistory();
                    } else if (choice.equals(getString(R.string.action_demote))) {
                        store.demote(job.id);
                        lastHistorySize = -1;
                        renderHistory();
                    } else if (choice.equals(getString(R.string.convert_action))) {
                        askConvert(job);
                    } else if (choice.equals(getString(R.string.action_rename))) {
                        askRename(job);
                    } else if (choice.equals(getString(R.string.action_delete))) {
                        askDelete(job);
                    } else if (choice.equals(getString(R.string.action_watch))) {
                        watchWithoutSaving(job);
                    } else if (choice.equals(getString(R.string.action_subs))) {
                        askSubtitlesOnly(job);
                    } else if (choice.equals(getString(R.string.action_forget))) {
                        // The record goes, the file stays where it is.
                        store.remove(job.id);
                        Scheduler.armNext(this);
                        lastHistorySize = -1;
                        renderHistory();
                        toast(getString(R.string.action_forgot));
                    } else {
                        store.remove(job.id);
                        Scheduler.armNext(this);
                        lastHistorySize = -1;
                        renderHistory();
                    }
                })
                .show();
    }

    /**
     * Watch it before deciding. The engine is asked for the direct address of the video
     * and the player opens that address, so nothing is written to the phone: it streams
     * from wherever the site serves it, and closing the player ends it.
     */
    private void watchWithoutSaving(Job job) {
        toast(getString(R.string.watch_preparing));
        new Thread(() -> {
            String direct = null;
            String failure = null;
            try {
                Engine.ensureReady(this);
                com.yausername.youtubedl_android.YoutubeDLRequest request =
                        new com.yausername.youtubedl_android.YoutubeDLRequest(job.url);
                request.addOption("-g");
                request.addOption("-f", "best");
                com.yausername.youtubedl_android.YoutubeDLResponse response =
                        com.yausername.youtubedl_android.YoutubeDL.getInstance().execute(request);
                if (response.getExitCode() == 0) {
                    for (String line : response.getOut().split("\\s+")) {
                        if (line.startsWith("http")) {
                            direct = line.trim();
                            break;
                        }
                    }
                } else {
                    failure = response.getErr();
                }
            } catch (Throwable t) {
                failure = t.getMessage() == null ? t.toString() : t.getMessage();
            }
            final String url = direct;
            final String why = failure;
            runOnUiThread(() -> {
                if (url == null) {
                    toast(getString(R.string.watch_failed,
                            Errors.translate(why == null ? "مفيش رابط" : why).text));
                    return;
                }
                Intent player = new Intent(this, PlayerActivity.class);
                player.putExtra(PlayerActivity.EXTRA_URI, url);
                player.putExtra(PlayerActivity.EXTRA_TITLE, job.title);
                startActivity(player);
            });
        }, "nazzel-watch").start();
    }

    /** The words alone, as an .srt, without downloading the video again. */
    private void askSubtitlesOnly(Job job) {
        String[] options = {
                getString(R.string.subs_ar_en),
                getString(R.string.subs_ar),
                getString(R.string.subs_en),
        };
        String[] langs = {"ar,en", "ar", "en"};
        new android.app.AlertDialog.Builder(this)
                .setTitle(getString(R.string.action_subs))
                .setItems(options, (dialog, which) -> {
                    Job subtitleJob = new Job("job-" + System.currentTimeMillis(), job.url);
                    subtitleJob.title = job.title;
                    subtitleJob.subsOnly = true;
                    subtitleJob.subtitles = langs[which];
                    subtitleJob.quality = "best";
                    store.add(subtitleJob);
                    Intent intent = new Intent(this, DownloadService.class);
                    intent.setAction(DownloadService.ACTION_START);
                    startForegroundService(intent);
                    lastHistorySize = -1;
                    renderHistory();
                    toast(getString(R.string.subs_queued));
                })
                .show();
    }

    /** What to turn it into. The source is never touched; a new file appears beside it. */
    private void askConvert(Job job) {
        if (job.fileUri == null || job.fileUri.isEmpty()) {
            toast(getString(R.string.convert_failed, "مفيش ملف"));
            return;
        }
        String[] options = {
                getString(R.string.convert_1080),
                getString(R.string.convert_720),
                getString(R.string.convert_480),
                getString(R.string.convert_mp3),
                getString(R.string.convert_opus),
                getString(R.string.convert_gif),
        };
        String[] formats = {"1080", "720", "480", "mp3", "opus", "gif"};
        new android.app.AlertDialog.Builder(this)
                .setTitle(getString(R.string.convert_title))
                .setItems(options, (dialog, which) -> {
                    ConvertService.start(this, job.fileUri,
                            job.fileName == null ? job.title : job.fileName, formats[which]);
                    toast(getString(R.string.convert_running));
                })
                .show();
    }

    private void askRename(Job job) {
        EditText input = new EditText(this);
        input.setText(job.fileName == null ? job.title : job.fileName);
        input.setTextSize(14f);
        input.setSingleLine(true);
        int pad = dp(18);
        input.setPadding(pad, pad, pad, pad);
        new android.app.AlertDialog.Builder(this)
                .setTitle(getString(R.string.rename_title))
                .setView(input)
                .setNegativeButton(getString(R.string.cancel), null)
                .setPositiveButton(getString(R.string.save), (dialog, which) -> renameFile(job, input.getText().toString().trim()))
                .show();
    }

    /**
     * Renaming goes through MediaStore, which owns the published file; the job row
     * is updated only after the store accepted the new name.
     */
    private void renameFile(Job job, String typed) {
        if (typed.isEmpty() || job.fileUri == null) return;
        String current = job.fileName == null ? "" : job.fileName;
        String name = typed;
        int dot = current.lastIndexOf('.');
        if (dot > 0 && !name.contains(".")) name = name + current.substring(dot);
        android.content.ContentValues values = new android.content.ContentValues();
        values.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name);
        try {
            int rows = getContentResolver().update(Uri.parse(job.fileUri), values, null, null);
            if (rows <= 0) throw new IllegalStateException("MediaStore رفض الاسم");
            job.fileName = name;
            store.save();
            lastHistorySize = -1;
            renderHistory();
            toast(getString(R.string.renamed));
        } catch (Exception e) {
            toast(getString(R.string.rename_failed, e.getMessage() == null ? e.toString() : e.getMessage()));
        }
    }

    private void askDelete(Job job) {
        String name = job.fileName == null || job.fileName.isEmpty() ? job.title : job.fileName;
        new android.app.AlertDialog.Builder(this)
                .setTitle(getString(R.string.delete_title))
                .setMessage(getString(R.string.delete_body, name))
                .setNegativeButton(getString(R.string.cancel), null)
                .setPositiveButton(getString(R.string.delete_yes), (dialog, which) -> deleteFile(job))
                .show();
    }

    private void deleteFile(Job job) {
        try {
            if (job.fileUri != null) getContentResolver().delete(Uri.parse(job.fileUri), null, null);
            store.remove(job.id);
            lastHistorySize = -1;
            renderHistory();
            toast(getString(R.string.deleted));
        } catch (Exception e) {
            toast(getString(R.string.delete_failed, e.getMessage() == null ? e.toString() : e.getMessage()));
        }
    }

    private void askForNotifications() {
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 10);
        }
    }

    /** Spinner rows in his typeface and his ink, in the dropdown and in the closed state. */
    private final class QualityAdapter extends android.widget.ArrayAdapter<String> {
        QualityAdapter(String[] values) {
            super(MainActivity.this, android.R.layout.simple_spinner_item, values);
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        }

        private TextView paint(TextView view) {
            view.setTextColor(getColor(R.color.text));
            view.setTextSize(13.5f);
            view.setTypeface(android.graphics.Typeface.createFromAsset(getAssets(), "fonts/cairo.ttf"));
            return view;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            return paint((TextView) super.getView(position, convertView, parent));
        }

        @Override
        public View getDropDownView(int position, View convertView, ViewGroup parent) {
            return paint((TextView) super.getDropDownView(position, convertView, parent));
        }
    }

    private void toast(String message) {
        Toast toast = Toast.makeText(this, message, Toast.LENGTH_LONG);
        toast.setGravity(Gravity.BOTTOM, 0, dp(48));
        toast.show();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static String clock(long seconds) {
        if (seconds < 60) return seconds + " ث";
        long minutes = seconds / 60;
        if (minutes < 60) return minutes + " د";
        return (minutes / 60) + " س " + (minutes % 60) + " د";
    }

    private static String clockAgo(long at) {
        long minutes = Math.max(0, (System.currentTimeMillis() - at) / 60000);
        if (minutes < 1) return "دلوقتي";
        if (minutes < 60) return "من " + minutes + " دقيقة";
        long hours = minutes / 60;
        if (hours < 24) return "من " + hours + " ساعة";
        return "من " + (hours / 24) + " يوم";
    }

    private static String humanBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format(Locale.US, "%.0f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb);
        return String.format(Locale.US, "%.2f GB", mb / 1024.0);
    }
}
