package app.nazzel.android;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.util.Log;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Locale;

/**
 * The receiving half of the local sync: a small server on the local network that
 * accepts one backup file from another phone on the same Wi-Fi.
 *
 * It is advertised over mDNS, so the other device finds it by name and never by
 * typing an address. It refuses anything without the code it is showing, and it
 * merges what it receives instead of replacing what is already here.
 *
 * Nothing leaves the local network: the server binds to the Wi-Fi address, and
 * the only thing it accepts is the backup file, which carries the queue, the
 * settings and the follows - never a download.
 */
final class SyncServer {

    interface Listener {
        void onReady(String serviceName, String code);

        void onFailed(String message);

        void onImported(Backup.Result result);
    }

    private static final String TAG = "NazzelSync";
    private static final String SERVICE_TYPE = "_nazzel._tcp.";

    private final Context context;
    private final Listener listener;
    private final String code;
    private final String deviceName;

    private ServerSocket socket;
    private NsdManager.RegistrationListener registration;
    private volatile boolean running;

    SyncServer(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        this.code = String.format(Locale.US, "%04d", new SecureRandom().nextInt(10000));
        this.deviceName = "Nazzel " + android.os.Build.MODEL;
    }

    String code() {
        return code;
    }

    void start() {
        try {
            socket = new ServerSocket(0);
        } catch (IOException e) {
            listener.onFailed("مش قادر أفتح منفذ على الشبكة: " + e.getMessage());
            return;
        }
        running = true;
        register(socket.getLocalPort());
        Thread thread = new Thread(this::accept, "nazzel-sync-server");
        thread.setDaemon(true);
        thread.start();
        listener.onReady(deviceName, code);
    }

    private void register(int port) {
        NsdServiceInfo info = new NsdServiceInfo();
        info.setServiceName(deviceName);
        info.setServiceType(SERVICE_TYPE);
        info.setPort(port);
        NsdManager manager = (NsdManager) context.getSystemService(Context.NSD_SERVICE);
        if (manager == null) {
            listener.onFailed("الجهاز مش بيدعم الإعلان على الشبكة المحلية.");
            return;
        }
        registration = new NsdManager.RegistrationListener() {
            @Override
            public void onServiceRegistered(NsdServiceInfo serviceInfo) {
                Log.i(TAG, "advertising " + serviceInfo.getServiceName());
            }

            @Override
            public void onRegistrationFailed(NsdServiceInfo serviceInfo, int errorCode) {
                listener.onFailed("مش قادر أعلن على الشبكة (خطأ " + errorCode + ").");
            }

            @Override
            public void onServiceUnregistered(NsdServiceInfo serviceInfo) {
            }

            @Override
            public void onUnregistrationFailed(NsdServiceInfo serviceInfo, int errorCode) {
            }
        };
        try {
            manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, registration);
        } catch (Exception e) {
            listener.onFailed("مش قادر أعلن على الشبكة: " + e.getMessage());
        }
    }

    private void accept() {
        while (running) {
            try (Socket client = socket.accept()) {
                client.setSoTimeout(15000);
                handle(client);
            } catch (IOException e) {
                if (running) Log.w(TAG, "accept: " + e.getMessage());
            }
        }
    }

    /** One request: a POST with the code in a header and the backup in the body. */
    private void handle(Socket client) throws IOException {
        InputStream in = new BufferedInputStream(client.getInputStream());
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        int previous = -1;
        int current;
        while ((current = in.read()) != -1) {
            head.write(current);
            int size = head.size();
            if (size >= 4) {
                byte[] bytes = head.toByteArray();
                if (bytes[size - 4] == '\r' && bytes[size - 3] == '\n'
                        && bytes[size - 2] == '\r' && bytes[size - 1] == '\n') break;
            }
            previous = current;
        }
        String headerText = head.toString(StandardCharsets.UTF_8.name());
        String[] lines = headerText.split("\r\n");
        String requestLine = lines.length > 0 ? lines[0] : "";
        String supplied = "";
        int length = 0;
        for (String line : lines) {
            String lower = line.toLowerCase(Locale.US);
            if (lower.startsWith("x-nazzel-code:")) {
                supplied = line.substring(line.indexOf(':') + 1).trim();
            } else if (lower.startsWith("content-length:")) {
                try {
                    length = Integer.parseInt(line.substring(line.indexOf(':') + 1).trim());
                } catch (NumberFormatException ignored) {
                    length = 0;
                }
            }
        }

        OutputStream out = client.getOutputStream();
        if (!requestLine.startsWith("POST")) {
            respond(out, 405, "{\"error\":\"method\"}");
            return;
        }
        if (!code.equals(supplied)) {
            respond(out, 403, "{\"error\":\"code\"}");
            return;
        }
        if (length <= 0 || length > 4 * 1024 * 1024) {
            respond(out, 400, "{\"error\":\"size\"}");
            return;
        }
        byte[] body = new byte[length];
        int read = 0;
        while (read < length) {
            int got = in.read(body, read, length - read);
            if (got <= 0) break;
            read += got;
        }
        Backup.Result result = Backup.importFrom(context, new java.io.ByteArrayInputStream(body));
        if (result.error != null) {
            respond(out, 400, "{\"error\":\"" + result.error.replace('"', ' ') + "\"}");
            return;
        }
        respond(out, 200, "{\"jobs\":" + result.jobsAdded + ",\"watches\":" + result.watchesAdded + "}");
        listener.onImported(result);
    }

    private void respond(OutputStream out, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        String head = "HTTP/1.1 " + status + " " + (status == 200 ? "OK" : "No")
                + "\r\nContent-Type: application/json\r\nContent-Length: " + bytes.length
                + "\r\nConnection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.UTF_8));
        out.write(bytes);
        out.flush();
    }

    void stop() {
        running = false;
        try {
            if (socket != null) socket.close();
        } catch (IOException ignored) {
            // Closing a listener that is already gone is not a problem.
        }
        if (registration != null) {
            try {
                NsdManager manager = (NsdManager) context.getSystemService(Context.NSD_SERVICE);
                if (manager != null) manager.unregisterService(registration);
            } catch (Exception ignored) {
                // Already unregistered.
            }
            registration = null;
        }
    }
}
