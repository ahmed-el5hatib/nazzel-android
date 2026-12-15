package app.nazzel.android;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * The sending half: find the other phone on this Wi-Fi, then hand it one backup file.
 *
 * Discovery is mDNS, which is what makes the setup step "both phones on the same
 * Wi-Fi" rather than "type this IP address". A network that isolates its clients -
 * guest Wi-Fi, most public hotspots, some routers with a guest network - cannot
 * resolve the other device at all, and the screen says that instead of spinning.
 */
final class SyncClient {

    static final class Device {
        final String name;
        final String host;
        final int port;

        Device(String name, String host, int port) {
            this.name = name;
            this.host = host;
            this.port = port;
        }
    }

    interface Discovery {
        void onFound(List<Device> devices);

        void onFailed(String message);
    }

    private static final String SERVICE_TYPE = "_nazzel._tcp.";

    private SyncClient() {}

    /** Looks for advertising phones for a bounded time, then answers with what it found. */
    static void discover(Context context, Discovery callback) {
        NsdManager manager = (NsdManager) context.getSystemService(Context.NSD_SERVICE);
        if (manager == null) {
            callback.onFailed("الجهاز مش بيدعم البحث على الشبكة المحلية.");
            return;
        }
        List<Device> found = new ArrayList<>();
        NsdManager.DiscoveryListener listener = new NsdManager.DiscoveryListener() {
            @Override
            public void onDiscoveryStarted(String serviceType) {
            }

            @Override
            public void onServiceFound(NsdServiceInfo serviceInfo) {
                if (!SERVICE_TYPE.equals(serviceInfo.getServiceType())) return;
                manager.resolveService(serviceInfo, new NsdManager.ResolveListener() {
                    @Override
                    public void onResolveFailed(NsdServiceInfo info, int errorCode) {
                    }

                    @Override
                    public void onServiceResolved(NsdServiceInfo info) {
                        InetAddress address = info.getHost();
                        if (address == null) return;
                        synchronized (found) {
                            found.add(new Device(info.getServiceName(), address.getHostAddress(), info.getPort()));
                        }
                    }
                });
            }

            @Override
            public void onServiceLost(NsdServiceInfo serviceInfo) {
            }

            @Override
            public void onDiscoveryStopped(String serviceType) {
            }

            @Override
            public void onStartDiscoveryFailed(String serviceType, int errorCode) {
                callback.onFailed("مش قادر أبدأ البحث (خطأ " + errorCode + ").");
            }

            @Override
            public void onStopDiscoveryFailed(String serviceType, int errorCode) {
            }
        };
        try {
            manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener);
        } catch (Exception e) {
            callback.onFailed("مش قادر أبدأ البحث: " + e.getMessage());
            return;
        }
        new Thread(() -> {
            try {
                Thread.sleep(6000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            try {
                manager.stopServiceDiscovery(listener);
            } catch (Exception ignored) {
                // Stopping a discovery that already stopped is not a problem.
            }
            List<Device> snapshot;
            synchronized (found) {
                snapshot = new ArrayList<>(found);
            }
            callback.onFound(snapshot);
        }, "nazzel-sync-discover").start();
    }

    /** Sends the backup. The reply is the number of things the other side merged in. */
    static String push(Device device, String code, byte[] payload) {
        HttpURLConnection connection = null;
        try {
            URL url = new URL("http://" + device.host + ":" + device.port + "/push");
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(20000);
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(payload.length);
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("X-Nazzel-Code", code);
            try (OutputStream out = connection.getOutputStream()) {
                out.write(payload);
                out.flush();
            }
            int status = connection.getResponseCode();
            InputStream stream = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
            String body = stream == null ? "" : read(stream);
            if (status == 403) return "الكود مش مظبوط على الجهاز التاني.";
            if (status != 200) return "الجهاز التاني رفض: " + body;
            return body;
        } catch (java.net.SocketTimeoutException e) {
            return "الجهاز التاني مش بيرد — غالبًا الشبكة بتفصل الأجهزة عن بعضها.";
        } catch (Exception e) {
            return "مش قادر أوصل للجهاز التاني: " + (e.getMessage() == null ? e.toString() : e.getMessage());
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static String read(InputStream in) throws Exception {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int read;
        while ((read = in.read(chunk)) > 0) buffer.write(chunk, 0, read);
        return new String(buffer.toByteArray(), StandardCharsets.UTF_8);
    }
}
