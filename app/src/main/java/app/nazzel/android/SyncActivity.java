package app.nazzel.android;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.util.List;

/**
 * The two phones, on the same Wi-Fi, in the same room.
 *
 * One side receives, one side sends. There is no account, no server and no
 * address to type: the receiver advertises itself on the network and shows a
 * four digit code, and the sender picks the device it sees and types that code.
 * What travels is the backup file - queue, settings, follows - never a download.
 */
public class SyncActivity extends Activity {

    private SyncServer server;
    private TextView status;
    private TextView codeView;
    private LinearLayout devices;
    private Button receive;
    private Button send;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_sync);
        status = findViewById(R.id.syncStatus);
        codeView = findViewById(R.id.syncCode);
        devices = findViewById(R.id.syncDevices);
        receive = findViewById(R.id.syncReceive);
        send = findViewById(R.id.syncSend);

        findViewById(R.id.syncClose).setOnClickListener(view -> finish());
        receive.setOnClickListener(view -> startReceiving());
        send.setOnClickListener(view -> startSending());
    }

    private void startReceiving() {
        devices.removeAllViews();
        if (server != null) return;
        status.setText(getString(R.string.sync_starting));
        server = new SyncServer(this, new SyncServer.Listener() {
            @Override
            public void onReady(String serviceName, String code) {
                runOnUiThread(() -> {
                    codeView.setVisibility(View.VISIBLE);
                    codeView.setText(getString(R.string.sync_code_is, code));
                    status.setText(getString(R.string.sync_receiving, serviceName));
                });
            }

            @Override
            public void onFailed(String message) {
                runOnUiThread(() -> {
                    status.setText(message);
                    server = null;
                });
            }

            @Override
            public void onImported(Backup.Result result) {
                runOnUiThread(() -> {
                    status.setText(getString(R.string.sync_received,
                            result.jobsAdded, result.watchesAdded));
                    lastHistorySizeHint();
                });
            }
        });
        server.start();
        receive.setEnabled(false);
    }

    /** The queue and the follows changed, so the window behind this one has to re-read them. */
    private void lastHistorySizeHint() {
        Toast toast = Toast.makeText(this, getString(R.string.sync_received_hint), Toast.LENGTH_LONG);
        toast.setGravity(Gravity.BOTTOM, 0, dp(48));
        toast.show();
    }

    private void startSending() {
        if (server != null) {
            server.stop();
            server = null;
            receive.setEnabled(true);
            codeView.setVisibility(View.GONE);
        }
        devices.removeAllViews();
        status.setText(getString(R.string.sync_searching));
        SyncClient.discover(this, new SyncClient.Discovery() {
            @Override
            public void onFound(List<SyncClient.Device> found) {
                runOnUiThread(() -> {
                    if (found.isEmpty()) {
                        status.setText(getString(R.string.sync_none_found));
                        return;
                    }
                    status.setText(getString(R.string.sync_pick));
                    for (SyncClient.Device device : found) devices.addView(deviceRow(device));
                });
            }

            @Override
            public void onFailed(String message) {
                runOnUiThread(() -> status.setText(message));
            }
        });
    }

    private View deviceRow(SyncClient.Device device) {
        Button button = new Button(this);
        button.setText(device.name);
        button.setAllCaps(false);
        button.setTextSize(13f);
        button.setTextColor(getColor(R.color.text));
        button.setBackgroundResource(R.drawable.bg_card);
        button.setStateListAnimator(null);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        params.topMargin = dp(8);
        button.setLayoutParams(params);
        button.setOnClickListener(view -> askCode(device));
        return button;
    }

    private void askCode(SyncClient.Device device) {
        EditText input = new EditText(this);
        input.setHint(getString(R.string.sync_code_hint));
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setTextSize(16f);
        int pad = dp(18);
        input.setPadding(pad, pad, pad, pad);
        new android.app.AlertDialog.Builder(this)
                .setTitle(device.name)
                .setMessage(getString(R.string.sync_code_explain))
                .setView(input)
                .setNegativeButton(getString(R.string.cancel), null)
                .setPositiveButton(getString(R.string.sync_send_now), (dialog, which) ->
                        sendTo(device, input.getText().toString().trim()))
                .show();
    }

    private void sendTo(SyncClient.Device device, String code) {
        if (code.length() != 4) {
            status.setText(getString(R.string.sync_code_bad));
            return;
        }
        status.setText(getString(R.string.sync_sending));
        new Thread(() -> {
            String reply;
            try {
                ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                Backup.exportTo(this, buffer);
                reply = SyncClient.push(device, code, buffer.toByteArray());
            } catch (Exception e) {
                reply = "مش قادر أجهّز الملف: " + (e.getMessage() == null ? e.toString() : e.getMessage());
            }
            String finalReply = reply;
            runOnUiThread(() -> status.setText(finalReply.startsWith("{")
                    ? getString(R.string.sync_sent_ok)
                    : finalReply));
        }, "nazzel-sync-send").start();
    }

    @Override
    protected void onDestroy() {
        if (server != null) {
            server.stop();
            server = null;
        }
        super.onDestroy();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
