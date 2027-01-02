package app.ramblepodcast.artwork;

import static app.ramblepodcast.data.PodcastHttp.fetch;
import static app.ramblepodcast.data.PodcastHttp.isSafe;
import static app.ramblepodcast.data.StableIds.hash;

import android.graphics.Bitmap;

import app.ramblepodcast.data.PodcastHttp;
import app.ramblepodcast.data.PodcastHttp.Response;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Disk thumbnails are bounded. The larger preview is decoded only while the viewer is open. */
public final class ArtworkCache {
    private static final int IMAGE_LIMIT = 12 * 1024 * 1024;
    private static final long RETRY_DELAY_MS = 35_000;
    private final File directory;
    private final Map<String, Long> artFailures = new ConcurrentHashMap<>();
    private final Object[] artLocks = new Object[12];

    public ArtworkCache(File directory) {
        this.directory = directory;
        for (int i = 0; i < artLocks.length; i++) artLocks[i] = new Object();
    }

    public File artFile(String url) {
        if (url.isEmpty()) return null;
        String fetchUrl = PodcastHttp.preferHttps(url);
        if (!isSafe(fetchUrl)) return null;
        return artFile(fetchUrl, () -> fetch(fetchUrl, IMAGE_LIMIT, "image/*").bytes);
    }

    /** Authenticated sources supply their own bounded, origin-scoped fetch. */
    public File artFile(String cacheKey, java.util.concurrent.Callable<byte[]> fetchBytes) {
        String id = hash(cacheKey);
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
            File file = loadArtwork(fetchBytes, result);
            if (file == null) artFailures.put(id, now);
            else artFailures.remove(id);
            return file;
        }
    }

    /** Fetch a sharper copy only while the user is viewing the artwork. */
    public Bitmap openArtworkPreview(String url) {
        try {
            url = PodcastHttp.preferHttps(url);
            if (!isSafe(url)) return null;
            Response response = fetch(url, IMAGE_LIMIT, "image/*");
            return ArtworkBitmaps.decodePreview(response.bytes);
        } catch (Exception ignored) {
            return null;
        }
    }

    public Bitmap openArtworkPreview(java.util.concurrent.Callable<byte[]> fetchBytes) {
        try {
            return ArtworkBitmaps.decodePreview(fetchBytes.call());
        } catch (Exception ignored) {
            return null;
        }
    }

    private File loadArtwork(java.util.concurrent.Callable<byte[]> fetchBytes, File result) {
        try {
            Bitmap bitmap = ArtworkBitmaps.decodeThumbnail(fetchBytes.call());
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
