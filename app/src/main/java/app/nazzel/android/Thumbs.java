package app.nazzel.android;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Playlist thumbnails: small, cached, and never in the way.
 *
 * A list of hundreds of rows cannot each hold a fresh network image, so this keeps
 * a small memory cache, a disk cache in the app's own folder, and four threads.
 * A row that scrolled away is not written into the recycled view: the tag check
 * is what makes that true.
 */
final class Thumbs {

    private static final int MAX_BYTES = 6 * 1024 * 1024;
    private static final LruCache<String, Bitmap> MEMORY = new LruCache<String, Bitmap>(MAX_BYTES) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };
    private static final ExecutorService POOL = Executors.newFixedThreadPool(4);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private Thumbs() {}

    static void load(Context context, String url, ImageView view) {
        view.setTag(url);
        if (url == null || url.isEmpty()) {
            view.setImageDrawable(null);
            return;
        }
        Bitmap cached = MEMORY.get(url);
        if (cached != null) {
            view.setImageBitmap(cached);
            return;
        }
        view.setImageDrawable(null);
        Context app = context.getApplicationContext();
        POOL.execute(() -> {
            Bitmap bitmap = fromDisk(app, url);
            if (bitmap == null) {
                bitmap = download(app, url);
            }
            if (bitmap == null) return;
            Bitmap result = bitmap;
            MEMORY.put(url, result);
            MAIN.post(() -> {
                if (url.equals(view.getTag())) view.setImageBitmap(result);
            });
        });
    }

    private static File fileFor(Context context, String url) {
        File dir = new File(context.getCacheDir(), "thumbs");
        if (!dir.isDirectory()) dir.mkdirs();
        return new File(dir, Integer.toHexString(url.hashCode()) + "-" + url.length() + ".img");
    }

    private static Bitmap fromDisk(Context context, String url) {
        File file = fileFor(context, url);
        if (!file.isFile()) return null;
        Bitmap bitmap = BitmapFactory.decodeFile(file.getAbsolutePath());
        if (bitmap == null) file.delete();
        return bitmap;
    }

    private static Bitmap download(Context context, String url) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(15000);
            connection.setRequestProperty("User-Agent", "nazzel-android");
            if (connection.getResponseCode() != 200) return null;
            try (InputStream in = connection.getInputStream()) {
                Bitmap bitmap = BitmapFactory.decodeStream(in);
                if (bitmap == null) return null;
                // The stills are 320x180; a phone row needs no more than this.
                Bitmap small = bitmap;
                if (bitmap.getWidth() > 480) {
                    int height = Math.max(1, Math.round(bitmap.getHeight() * 480f / bitmap.getWidth()));
                    small = Bitmap.createScaledBitmap(bitmap, 480, height, true);
                }
                try (FileOutputStream out = new FileOutputStream(fileFor(context, url))) {
                    small.compress(Bitmap.CompressFormat.JPEG, 80, out);
                } catch (Exception ignored) {
                    // A failed cache write is not a failed thumbnail.
                }
                return small;
            }
        } catch (Exception e) {
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }
}
