package app.ramblepodcast.data;

import app.ramblepodcast.BuildConfig;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.util.zip.GZIPInputStream;

/** Shared request policy for feeds, chapters, audio links and artwork. */
public final class PodcastHttp {
    public static final String USER_AGENT = "Ramble/" + BuildConfig.VERSION_NAME + " Android";
    private static final int MAX_REQUESTS = 6;
    private static final int DEADLINE_MS = 55_000;

    private PodcastHttp() {}

    public static boolean isRedirect(int code) {
        return code == 301 || code == 302 || code == 303 || code == 307 || code == 308;
    }

    /** Only for OPML and artwork. Never rewrite a signed playback URL. */
    public static String preferHttps(String url) {
        if (url.regionMatches(true, 0, "http://", 0, 7) && !isSafe(url))
            return "https://" + url.substring(7);
        return url;
    }

    public static boolean isSafe(String raw) {
        try {
            URI u = new URI(raw);
            return u.getHost() != null
                    && u.getRawUserInfo() == null
                    && ("https".equalsIgnoreCase(u.getScheme())
                            || BuildConfig.DEBUG
                                    && "http".equalsIgnoreCase(u.getScheme())
                                    && (u.getHost().equals("127.0.0.1")
                                            || u.getHost().equals("10.0.2.2")));
        } catch (Exception ignored) {
            return false;
        }
    }

    public static Response fetch(String requested, int limit, String accept) throws Exception {
        URL url = new URL(requested);
        long deadline = android.os.SystemClock.elapsedRealtime() + DEADLINE_MS;
        for (int redirects = 0; redirects < MAX_REQUESTS; redirects++) {
            if (!isSafe(url.toString())) throw new IOException("TLS required");
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(12_000);
            conn.setReadTimeout(15_000);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.setRequestProperty("Accept", accept);
            try {
                int code = conn.getResponseCode();
                if (isRedirect(code) && conn.getHeaderField("Location") != null) {
                    url = new URL(url, conn.getHeaderField("Location"));
                    continue;
                }
                if (code < 200 || code >= 300) throw new HttpFailure(code);
                try (InputStream raw = conn.getInputStream();
                        InputStream in =
                                "gzip".equalsIgnoreCase(conn.getContentEncoding())
                                        ? new GZIPInputStream(raw)
                                        : raw;
                        ByteArrayOutputStream data = new ByteArrayOutputStream()) {
                    byte[] b = new byte[16 * 1024];
                    int n;
                    int count = 0;
                    while ((n = in.read(b)) != -1) {
                        count += n;
                        if (count > limit || android.os.SystemClock.elapsedRealtime() > deadline)
                            throw new IOException("Response limit");
                        data.write(b, 0, n);
                    }
                    return new Response(data.toByteArray(), url.toString(), conn.getContentType());
                }
            } finally {
                conn.disconnect();
            }
        }
        throw new IOException("Redirect limit");
    }

    public static final class Response {
        public final byte[] bytes;
        public final String url, type;

        public Response(byte[] bytes, String url, String type) {
            this.bytes = bytes;
            this.url = url;
            this.type = type == null ? "" : type;
        }
    }

    public static final class HttpFailure extends IOException {
        public final int status;

        public HttpFailure(int status) {
            this.status = status;
        }
    }
}
