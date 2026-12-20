package app.singleshow.podcast;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/** Advance a long redirect chain without fetching the audio body or bypassing any redirect. */
final class DownloadRedirects {
    private static final int PREFIX_HOPS = 5;
    private static final int TIMEOUT_MS = 45_000;

    private DownloadRedirects() {}

    static String advance(String original, String userAgent, Predicate<String> allowed,
                          BooleanSupplier active) throws IOException {
        URL url = new URL(original);
        Set<String> visited = new HashSet<>();
        long started = System.nanoTime();
        for (int i = 0; i < PREFIX_HOPS; i++) {
            String address = url.toExternalForm();
            if (!active.getAsBoolean() || !allowed.test(address) || !visited.add(address))
                throw new IOException("Download redirect rejected");
            long left = TIMEOUT_MS - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
            if (left <= 0) throw new IOException("Download redirect timed out");
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout((int) Math.min(left, 12_000));
            conn.setReadTimeout((int) Math.min(left, 12_000));
            conn.setRequestProperty("User-Agent", userAgent);
            conn.setRequestProperty("Range", "bytes=0-0");
            conn.setRequestProperty("Accept-Encoding", "identity");
            try {
                int code = conn.getResponseCode();
                if (code == 200 || code == 206) return address;
                String next = conn.getHeaderField("Location");
                if (!(code == 301 || code == 302 || code == 303 || code == 307 || code == 308) || next == null)
                    throw new IOException("Download host returned HTTP " + code);
                url = new URL(url, next);
            } finally {
                conn.disconnect();
            }
        }
        String checkpoint = url.toExternalForm();
        if (!active.getAsBoolean() || !allowed.test(checkpoint) || visited.contains(checkpoint))
            throw new IOException("Download redirect rejected");
        return checkpoint;
    }
}
