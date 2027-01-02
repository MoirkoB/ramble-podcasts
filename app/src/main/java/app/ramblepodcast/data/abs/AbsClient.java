package app.ramblepodcast.data.abs;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

/** Audiobookshelf's account-scoped API. No bearer credentials in URLs or redirects. */
public final class AbsClient {
    private static final Pattern ITEM_ID = Pattern.compile("[A-Za-z0-9_-]{1,128}");
    private static final Pattern YEAR = Pattern.compile("[0-9]{4}");
    private static final Pattern SERIES_NUMBER =
            Pattern.compile("[+-]?(?:[0-9]+(?:\\.[0-9]+)?|\\.[0-9]+)");
    private static final Pattern FILE_ROUTE =
            Pattern.compile("/api/items/[A-Za-z0-9_-]+/file/[A-Za-z0-9_-]+");
    private static final Pattern UNESCAPED_PERCENT = Pattern.compile("%(?![0-9a-fA-F]{2})");

    public interface TokenChange {
        void save(String access, String refresh) throws Exception;
    }

    public static final class Credentials {
        public final String user, access, refresh;

        Credentials(String user, String access, String refresh) {
            this.user = user;
            this.access = access;
            this.refresh = refresh;
        }
    }

    private final String base;
    private volatile String access;
    private String refresh;
    private final TokenChange change;

    interface Transport {
        byte[] send(
                String base,
                String method,
                String path,
                JSONObject body,
                String bearer,
                String refresh,
                boolean login,
                int limit)
                throws Exception;
    }

    private final Transport transport;
    private static final ThreadLocal<Integer> QUICK_TIMEOUT = new ThreadLocal<>();

    public static <T> T quick(java.util.concurrent.Callable<T> operation) throws Exception {
        Integer old = QUICK_TIMEOUT.get();
        QUICK_TIMEOUT.set(1600);
        try {
            return operation.call();
        } finally {
            if (old == null) QUICK_TIMEOUT.remove();
            else QUICK_TIMEOUT.set(old);
        }
    }

    public AbsClient(String base, String access, String refresh, TokenChange change) {
        this(base, access, refresh, change, AbsClient::httpRequest);
    }

    AbsClient(String base, String access, String refresh, TokenChange change, Transport transport) {
        this.base = base;
        this.access = access;
        this.refresh = refresh;
        this.change = change;
        this.transport = transport;
    }

    public static String server(String raw) throws IOException {
        try {
            URI uri = URI.create(raw.trim().replaceAll("/+$", ""));
            if (!("https".equalsIgnoreCase(uri.getScheme())
                            || "http".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null
                    || uri.getRawUserInfo() != null
                    || uri.getRawQuery() != null
                    || uri.getRawFragment() != null) throw new IllegalArgumentException();
            return uri.toString();
        } catch (RuntimeException e) {
            throw new IOException("Enter a valid Audiobookshelf server address.");
        }
    }

    /**
     * Cleartext is an explicit choice for a LAN/Tailscale server, not a public HTTP origin. Resolve
     * MagicDNS on the device; neither a literal IP nor a particular DNS suffix is required.
     */
    static boolean privateAddress(InetAddress address) {
        if (address.isLoopbackAddress()
                || address.isSiteLocalAddress()
                || address.isLinkLocalAddress()) return true;
        byte[] raw = address.getAddress();
        if (address instanceof Inet4Address) {
            int a = raw[0] & 255, b = raw[1] & 255;
            return a == 100 && b >= 64 && b <= 127; // Tailscale/shared address space 100.64/10
        }
        return address instanceof Inet6Address
                && (raw[0] & 0xFE) == 0xFC; // ULA, including Tailscale
    }

    private static void ensurePrivateHttp(String base) throws IOException {
        URI uri = URI.create(base);
        if (!"http".equalsIgnoreCase(uri.getScheme())) return;
        InetAddress[] addresses = InetAddress.getAllByName(uri.getHost());
        if (addresses.length == 0) throw new IOException("Private Audiobookshelf host not found.");
        for (InetAddress address : addresses)
            if (!privateAddress(address))
                throw new IOException(
                        "HTTP is available for private LAN or Tailscale addresses only.");
    }

    static boolean validId(String value) {
        return value != null && ITEM_ID.matcher(value).matches();
    }

    public static boolean numericSequence(String value) {
        return SERIES_NUMBER.matcher(value).matches();
    }

    public static String id(String value) throws IOException {
        if (!validId(value)) throw new IOException("Invalid Audiobookshelf item ID.");
        return value;
    }

    public static Credentials login(String base, String user, String password, String apiKey)
            throws Exception {
        return login(base, user, password, apiKey, AbsClient::httpRequest);
    }

    static Credentials login(
            String base, String user, String password, String apiKey, Transport transport)
            throws Exception {
        AbsClient client = new AbsClient(base, apiKey.trim(), "", null, transport);
        if (!apiKey.trim().isEmpty()) {
            JSONObject me = client.json("GET", "/api/me", null);
            return new Credentials(id(me.getString("id")), apiKey.trim(), "");
        }
        JSONObject body = new JSONObject().put("username", user.trim()).put("password", password);
        JSONObject result =
                new JSONObject(
                        new String(
                                client.request("POST", "/login", body, "", "", true, 16 << 20),
                                StandardCharsets.UTF_8));
        JSONObject account = result.getJSONObject("user");
        String access =
                account.isNull("accessToken")
                        ? account.optString("token", "")
                        : account.optString("accessToken", "");
        if (access.isEmpty()) throw new IOException("No Audiobookshelf access token.");
        return new Credentials(
                id(account.getString("id")),
                access,
                account.isNull("refreshToken") ? "" : account.optString("refreshToken", ""));
    }

    private byte[] request(
            String method,
            String path,
            JSONObject body,
            String bearer,
            String refreshToken,
            boolean login,
            int limit)
            throws Exception {
        return transport.send(base, method, path, body, bearer, refreshToken, login, limit);
    }

    private static byte[] httpRequest(
            String base,
            String method,
            String path,
            JSONObject body,
            String bearer,
            String refreshToken,
            boolean login,
            int limit)
            throws Exception {
        // Only origin-relative API routes supplied by our code; no arbitrary redirects.
        if (!path.startsWith("/") || path.startsWith("//"))
            throw new IOException("Invalid ABS route.");
        ensurePrivateHttp(base);
        URL endpoint = new URL(base + path);
        // A private tailnet address should not send cleartext credentials through an HTTP proxy.
        HttpURLConnection conn =
                (HttpURLConnection)
                        ("http".equalsIgnoreCase(endpoint.getProtocol())
                                ? endpoint.openConnection(java.net.Proxy.NO_PROXY)
                                : endpoint.openConnection());
        conn.setInstanceFollowRedirects(false);
        Integer quick = QUICK_TIMEOUT.get();
        conn.setConnectTimeout(quick == null ? 12000 : quick);
        conn.setReadTimeout(quick == null ? 15000 : quick);
        conn.setRequestMethod(method);
        conn.setUseCaches(false);
        long deadline = System.nanoTime() + 55_000_000_000L;
        if (!bearer.isEmpty()) conn.setRequestProperty("Authorization", "Bearer " + bearer);
        if (!refreshToken.isEmpty()) conn.setRequestProperty("x-refresh-token", refreshToken);
        if (login) conn.setRequestProperty("x-return-tokens", "true");
        try {
            if (body != null) {
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json");
                try (java.io.OutputStream out = conn.getOutputStream()) {
                    out.write(body.toString().getBytes(StandardCharsets.UTF_8));
                }
            }
            int status = conn.getResponseCode();
            if (status < 200 || status >= 300) throw new HttpError(status);
            try (InputStream input = conn.getInputStream();
                    ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buf = new byte[16384];
                for (int n; (n = input.read(buf)) != -1; ) {
                    if (out.size() + n > limit || System.nanoTime() > deadline)
                        throw new IOException("Audiobookshelf response limit.");
                    out.write(buf, 0, n);
                }
                return out.toByteArray();
            }
        } finally {
            conn.disconnect();
        }
    }

    public static final class HttpError extends IOException {
        public final int status;

        HttpError(int status) {
            super("Audiobookshelf HTTP " + status);
            this.status = status;
        }
    }

    private byte[] authorized(String method, String path, JSONObject body, int limit)
            throws Exception {
        String attempted = access;
        try {
            return request(method, path, body, attempted, "", false, limit);
        } catch (HttpError e) {
            if (e.status != 401) throw e;
            synchronized (this) {
                if (attempted.equals(access)) {
                    if (refresh.isEmpty()) throw e;
                    JSONObject account =
                            new JSONObject(
                                            new String(
                                                    request(
                                                            "POST",
                                                            "/auth/refresh",
                                                            null,
                                                            "",
                                                            refresh,
                                                            false,
                                                            16 << 20),
                                                    StandardCharsets.UTF_8))
                                    .getJSONObject("user");
                    String next = account.getString("accessToken"),
                            rotation = account.optString("refreshToken", "");
                    if (next.isEmpty() || rotation.isEmpty() || "null".equals(rotation))
                        throw new IOException("Sign in to Audiobookshelf again.");
                    if (change != null) change.save(next, rotation);
                    access = next;
                    refresh = rotation;
                }
            }
            return request(method, path, body, access, "", false, limit);
        }
    }

    public JSONObject json(String method, String path, JSONObject body) throws Exception {
        byte[] response = authorized(method, path, body, 24 << 20);
        return response.length == 0
                ? new JSONObject()
                : new JSONObject(new String(response, StandardCharsets.UTF_8));
    }

    public String accessToken() {
        return access;
    }

    public byte[] cover(String book) throws Exception {
        return authorized("GET", "/api/items/" + id(book) + "/cover?width=720", null, 12 << 20);
    }

    /**
     * Publication order uses ABS metadata, never the date a book was added to the server. A
     * year-only release sorts at the start of that year; unknown releases remain undated.
     */
    static String releaseDate(JSONObject metadata) {
        String date =
                metadata.isNull("publishedDate")
                        ? ""
                        : metadata.optString("publishedDate", "").trim();
        if (!date.isEmpty()) {
            try {
                return java.time.LocalDate.parse(date)
                        .atStartOfDay(java.time.ZoneOffset.UTC)
                        .toInstant()
                        .toString();
            } catch (java.time.DateTimeException ignored) {
            }
            try {
                return java.time.OffsetDateTime.parse(date).toInstant().toString();
            } catch (java.time.DateTimeException ignored) {
            }
        }
        String year =
                metadata.isNull("publishedYear")
                        ? ""
                        : metadata.optString("publishedYear", "").trim();
        if (YEAR.matcher(year).matches() && !year.equals("0000")) {
            return java.time.Year.parse(year)
                    .atDay(1)
                    .atStartOfDay(java.time.ZoneOffset.UTC)
                    .toInstant()
                    .toString();
        }
        return "";
    }

    private static final class SeriesInfo {
        final String name, sequence;

        SeriesInfo(String name, String sequence) {
            this.name = name;
            this.sequence = sequence;
        }
    }

    private static String text(JSONObject value, String key) {
        return value.isNull(key) ? "" : value.optString(key, "").trim();
    }

    // Expanded ABS metadata returns an ordered array of series memberships. A book appears
    // once in Ramble, under its first listed series, even if it belongs to multiple series.
    private static SeriesInfo structuredSeries(JSONObject metadata) {
        if (metadata == null) return null;
        JSONArray series = metadata.optJSONArray("series");
        if (series == null) return null;
        for (int i = 0; i < series.length(); i++) {
            JSONObject entry = series.optJSONObject(i);
            if (entry == null || text(entry, "name").isEmpty()) continue;
            return new SeriesInfo(text(entry, "name"), text(entry, "sequence"));
        }
        return new SeriesInfo("", "");
    }

    private SeriesInfo seriesInfo(JSONObject metadata, String bookId) {
        SeriesInfo structured = structuredSeries(metadata);
        if (structured != null) return structured;
        // ABS's minified response uses "Series name #sequence" for one series, and
        // comma-joins multiple memberships. Do not split names containing commas blindly.
        String label = text(metadata, "seriesName");
        if (label.isEmpty()) return new SeriesInfo("", "");
        int separator = label.lastIndexOf(" #");
        if (!label.contains(",") && separator > 0) {
            String sequence = label.substring(separator + 2).trim();
            if (numericSequence(sequence))
                return new SeriesInfo(label.substring(0, separator).trim(), sequence);
        }
        // Only ambiguous or unnumbered minified labels need an expanded item lookup.
        // Failure of optional metadata must not discard the book or the rest of the library.
        try {
            structured = structuredSeries(detail(bookId).optJSONObject("metadata"));
            if (structured != null) return structured;
        } catch (Exception ignored) {
        }
        return label.contains(",") ? new SeriesInfo("", "") : new SeriesInfo(label, "");
    }

    /** All accessible audio book libraries, paged. Pure ebook items are omitted. */
    public JSONArray books() throws Exception {
        JSONArray result = new JSONArray();
        JSONArray libraries = json("GET", "/api/libraries", null).getJSONArray("libraries");
        for (int l = 0; l < libraries.length(); l++) {
            JSONObject lib = libraries.getJSONObject(l);
            if (!"book".equals(lib.optString("mediaType"))) continue;
            String library = id(lib.getString("id"));
            for (int page = 0; page < 500; page++) {
                JSONObject batch =
                        json(
                                "GET",
                                "/api/libraries/"
                                        + library
                                        + "/items?limit=100&page="
                                        + page
                                        + "&minified=1&collapseseries=0",
                                null);
                JSONArray items = batch.getJSONArray("results");
                for (int i = 0; i < items.length(); i++) {
                    JSONObject item = items.optJSONObject(i);
                    if (item == null) continue;
                    JSONObject media = item.optJSONObject("media");
                    if (media == null) continue;
                    JSONObject metadata = media.optJSONObject("metadata");
                    if (metadata == null) continue;
                    long duration = millis(media.optDouble("duration", 0));
                    if (duration <= 0
                            || item.optBoolean("isMissing")
                            || item.optBoolean("isInvalid")) continue;
                    String bookId = id(item.getString("id"));
                    SeriesInfo series = seriesInfo(metadata, bookId);
                    result.put(
                            new JSONObject()
                                    .put("id", bookId)
                                    .put(
                                            "title",
                                            metadata.isNull("title")
                                                    ? "Untitled audiobook"
                                                    : metadata.optString(
                                                            "title", "Untitled audiobook"))
                                    .put(
                                            "author",
                                            metadata.isNull("authorName")
                                                    ? ""
                                                    : metadata.optString("authorName", ""))
                                    .put(
                                            "description",
                                            metadata.isNull("description")
                                                    ? ""
                                                    : metadata.optString("description", ""))
                                    .put("seriesName", series.name)
                                    .put("seriesSequence", series.sequence)
                                    .put("date", releaseDate(metadata))
                                    .put("duration", duration)
                                    .put("size", media.optLong("size", -1)));
                }
                if (items.length() < 100
                        || (page + 1L) * 100 >= batch.optLong("total", Long.MAX_VALUE)) break;
                if (page == 499) throw new IOException("Audiobookshelf library too large.");
            }
        }
        return result;
    }

    public JSONArray progress() throws Exception {
        return json("GET", "/api/me", null).getJSONArray("mediaProgress");
    }

    public JSONObject progress(String book) throws Exception {
        try {
            JSONObject result = json("GET", "/api/me/progress/" + id(book), null);
            // Only a 404 identifies a missing record. An empty successful response is ambiguous.
            if (result.length() == 0
                    || !result.isNull("episodeId")
                    || (result.has("libraryItemId") && !book.equals(result.opt("libraryItemId")))) {
                throw new IOException("Unexpected audiobook progress response.");
            }
            return result;
        } catch (HttpError e) {
            if (e.status == 404) return new JSONObject();
            throw e;
        }
    }

    public void update(
            String book,
            long position,
            long duration,
            boolean finished,
            JSONObject remote,
            long writeTime)
            throws Exception {
        // Only write completion state for an explicit completion/reset, not ordinary position
        // updates.
        authorized(
                "PATCH",
                "/api/me/progress/" + id(book),
                AbsProgress.payload(position, duration, finished, remote, writeTime),
                1 << 20);
    }

    public JSONObject detail(String book) throws Exception {
        return json("GET", "/api/items/" + id(book) + "?expanded=1", null).getJSONObject("media");
    }

    public boolean canDownload() throws Exception {
        JSONObject permissions = json("GET", "/api/me", null).optJSONObject("permissions");
        return permissions != null && permissions.optBoolean("download", false);
    }

    /**
     * Download a file belonging to this authenticated server, never a redirect or external host.
     */
    public long downloadTrack(
            Track track,
            java.io.File part,
            java.io.File complete,
            java.util.function.BooleanSupplier active)
            throws Exception {
        ensurePrivateHttp(base);
        String url = track.url;
        if (!url.startsWith(base + "/")) throw new IOException("Unexpected audiobook destination.");
        String route = url.substring(base.length());
        // The current server distinguishes direct streaming and permission-checked downloads.
        String downloadUrl = FILE_ROUTE.matcher(route).matches() ? url + "/download" : url;
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                return AbsTransfer.fetch(
                        new URL(downloadUrl), access, part, complete, track.size, active);
            } catch (HttpError failure) {
                if (failure.status == 404 && !downloadUrl.equals(url)) {
                    // Older versions may lack the dedicated route. The caller has already
                    // checked the account's download permission, so direct file access is valid.
                    downloadUrl = url;
                    try {
                        return AbsTransfer.fetch(
                                new URL(url), access, part, complete, track.size, active);
                    } catch (HttpError retry) {
                        failure = retry;
                    }
                }
                if (failure.status != 401 || attempt != 0) throw failure;
                // A small authorized request rotates expired modern access tokens.
                if (!canDownload()) throw new HttpError(403);
            }
        }
        throw new IOException("Couldn’t download audiobook track.");
    }

    public static long millis(double seconds) {
        return Double.isFinite(seconds) && seconds > 0 && seconds < 315360000
                ? Math.round(seconds * 1000)
                : 0;
    }

    public static final class Track {
        public final long offset, duration, size, revision;
        public final String url;

        public Track(long offset, long duration, String url) {
            this(offset, duration, url, -1, 0);
        }

        public Track(long offset, long duration, String url, long size, long revision) {
            this.offset = offset;
            this.duration = duration;
            this.url = url;
            this.size = size;
            this.revision = revision;
        }
    }

    public List<Track> tracks(JSONObject media) throws Exception {
        // The native player uses this same user-selected endpoint and disables redirects.
        // Validate private HTTP DNS again before giving it the stream.
        ensurePrivateHttp(base);
        JSONArray raw = media.getJSONArray("tracks");
        List<Track> result = new ArrayList<>(raw.length());
        String host = URI.create(base).getHost();
        for (int i = 0; i < raw.length(); i++) {
            JSONObject t = raw.getJSONObject(i);
            String path = t.getString("contentUrl");
            // Direct-play URLs are relative to the server's base (including reverse-proxy subpath).
            if (!path.startsWith("/") || path.startsWith("//") || path.contains("\\"))
                throw new IOException("Unexpected Audiobookshelf audio URL.");
            // Legacy servers use filenames (which can include spaces, ellipses and #);
            // modern servers use item/file IDs. Preserve valid escapes without treating
            // literal filename characters as URL query or fragment delimiters.
            String encoded =
                    UNESCAPED_PERCENT
                            .matcher(path)
                            .replaceAll("%25")
                            .replace(" ", "%20")
                            .replace("#", "%23")
                            .replace("?", "%3F");
            URI relative = URI.create(encoded);
            for (String segment : relative.getPath().split("/"))
                if (segment.equals(".") || segment.equals("..") || segment.contains("\\"))
                    throw new IOException("Unexpected Audiobookshelf audio path.");
            String url = URI.create(base + relative.toASCIIString()).toASCIIString();
            URI uri = URI.create(url);
            if (!uri.getHost().equalsIgnoreCase(host) || uri.getRawUserInfo() != null)
                throw new IOException("Unexpected audiobook host.");
            long duration = millis(t.optDouble("duration", 0));
            if (duration <= 0) throw new IOException("Missing audiobook track length.");
            JSONObject metadata = t.optJSONObject("metadata");
            long size =
                    metadata == null
                            ? t.optLong("size", -1)
                            : metadata.optLong("size", t.optLong("size", -1));
            long revision = metadata == null ? 0 : metadata.optLong("mtimeMs", 0);
            result.add(
                    new Track(
                            millis(t.optDouble("startOffset", 0)), duration, url, size, revision));
        }
        result.sort(Comparator.comparingLong(t -> t.offset));
        if (result.isEmpty()) throw new IOException("No playable audiobook tracks.");
        long end = 0;
        for (Track track : result) {
            if (Math.abs(track.offset - end) > 25)
                throw new IOException("Invalid audiobook track offsets.");
            end = track.offset + track.duration;
        }
        return result;
    }

    public static int trackAt(List<Track> tracks, long position) {
        int selected = 0;
        for (int i = 1; i < tracks.size(); i++) {
            if (tracks.get(i).offset > position) break;
            selected = i;
        }
        return selected;
    }
}
