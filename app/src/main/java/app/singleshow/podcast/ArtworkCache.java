package app.singleshow.podcast;

import static app.singleshow.podcast.PodcastHttp.fetch;
import static app.singleshow.podcast.PodcastHttp.isSafe;
import static app.singleshow.podcast.StableIds.hash;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import app.singleshow.podcast.PodcastHttp.Response;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Disk thumbnails are bounded. The larger preview is decoded only while the viewer is open. */
final class ArtworkCache {
    private static final int IMAGE_LIMIT = 12 * 1024 * 1024;
    private static final long RETRY_DELAY_MS = 35_000;
    private final File directory;
    private final Map<String, Long> artFailures = new ConcurrentHashMap<>();
    private final Object[] artLocks = new Object[12];

    ArtworkCache(File directory) {
        this.directory = directory;
        for (int i = 0; i < artLocks.length; i++) artLocks[i] = new Object();
    }

    File artFile(String url) {
        if (url.isEmpty()) return null;
        String fetchUrl = PodcastHttp.preferHttps(url);
        if (!isSafe(fetchUrl)) return null;
        String id = hash(fetchUrl);
        long now = android.os.SystemClock.elapsedRealtime();
        synchronized (artLocks[(id.hashCode() & Integer.MAX_VALUE) % artLocks.length]) {
            File result = new File(directory, id + ".jpg");
            if (result.isFile()) {
                result.setLastModified(System.currentTimeMillis());
                return result;
            }
            Long failed = artFailures.get(id);
            if (failed != null && now - failed < RETRY_DELAY_MS) return null;
            if (artFailures.size() > 128)
                artFailures.entrySet().removeIf(entry -> now - entry.getValue() >= RETRY_DELAY_MS);
            if (artFailures.size() > 256) artFailures.clear();
            File file = loadArtwork(fetchUrl, result);
            if (file == null) artFailures.put(id, now);
            else artFailures.remove(id);
            return file;
        }
    }

    /** Fetch a sharper copy only while the user is viewing the artwork. */
    Bitmap openArtworkPreview(String url) {
        try {
            url = PodcastHttp.preferHttps(url);
            if (!isSafe(url)) return null;
            Response response = fetch(url, IMAGE_LIMIT, "image/*");
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(response.bytes, 0, response.bytes.length, bounds);
            int sample = ArtworkPreviewSize.sample(bounds.outWidth, bounds.outHeight);
            if (sample == 0) return null;
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            return BitmapFactory.decodeByteArray(response.bytes, 0, response.bytes.length, options);
        } catch (Exception ignored) {
            return null;
        }
    }

    private File loadArtwork(String url, File result) {
        try {
            Response resp = fetch(url, IMAGE_LIMIT, "image/*");
            BitmapFactory.Options size = new BitmapFactory.Options();
            size.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(resp.bytes, 0, resp.bytes.length, size);
            if (size.outWidth < 1
                    || size.outHeight < 1
                    || (long) size.outWidth * size.outHeight > 96_000_000L) return null;
            BitmapFactory.Options options = new BitmapFactory.Options();
            while (Math.max(size.outWidth, size.outHeight) / Math.max(1, options.inSampleSize)
                    > 720) options.inSampleSize = Math.max(2, options.inSampleSize * 2);
            Bitmap bitmap =
                    BitmapFactory.decodeByteArray(resp.bytes, 0, resp.bytes.length, options);
            if (bitmap == null) return null;
            File tmp = null;
            try {
                directory.mkdirs();
                tmp = File.createTempFile("img-", ".tmp", directory);
                try (FileOutputStream output = new FileOutputStream(tmp)) {
                    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 89, output)) return null;
                }
                if (!tmp.renameTo(result) && !result.isFile()) return null;
                pruneArt();
                return result;
            } finally {
                bitmap.recycle();
                if (tmp != null) tmp.delete();
            }
        } catch (Exception ignored) {
            return null;
        }
    }

    private synchronized void pruneArt() {
        File[] images = directory.listFiles((dir, name) -> name.endsWith(".jpg"));
        if (images == null || images.length <= 240) return;
        Arrays.sort(images, Comparator.comparingLong(File::lastModified));
        for (int i = 0; i < images.length - 220; i++) images[i].delete();
    }
}
