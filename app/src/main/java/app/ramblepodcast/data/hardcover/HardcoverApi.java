package app.ramblepodcast.data.hardcover;

import app.ramblepodcast.playback.ListeningProgress;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import javax.net.ssl.HttpsURLConnection;

/** Official Hardcover GraphQL and OAuth endpoints. No credential ever goes to ABS or a redirect. */
public final class HardcoverApi {
    public static final String ISSUER = "https://api.hardcover.app";
    public static final String REDIRECT = "app.ramblepodcast:/hardcover/oauth";
    public static final String SCOPES =
            "read:me:content read:library read:catalog:data write:library";
    public static final String AUTHORIZE = "https://hardcover.app/oauth2/authorize";
    static final String TOKEN = ISSUER + "/oauth2/token";
    static final String REVOKE = ISSUER + "/oauth2/revoke";
    static final String GRAPHQL = ISSUER + "/v1/graphql";
    static final String ME = "query RambleAccount { me { id username } }";
    static final String READ_FIELDS =
            "id user_book_id started_at finished_at paused_at progress progress_pages progress_seconds "
                    + "edition { id title reading_format_id pages audio_seconds }";
    static final String BOOK_FIELDS =
            "id user_id status_id book { id title contributions { author { name } "
                    + "contributor_role { name } contribution } } active_reads:user_book_reads(where:{started_at:{_is_null:false},finished_at:{_is_null:true},paused_at:{_is_null:true}},order_by:{id:desc},limit:2) { "
                    + READ_FIELDS
                    + " } latest_read:user_book_reads(order_by:{id:desc},limit:1) { "
                    + READ_FIELDS
                    + " }";
    static final String CURRENT =
            "query RambleCurrent($offset:Int!) { me { id user_books("
                    + "where:{status_id:{_eq:2}},order_by:{id:asc},limit:50,offset:$offset) { "
                    + BOOK_FIELDS
                    + " } } }";
    static final String LOOKUP =
            "query RambleRead($id:Int!) { user_books_by_pk(id:$id) { " + BOOK_FIELDS + " } }";
    static final String UPDATE =
            "mutation RambleProgress($id:Int!,$read:DatesReadInput!) { "
                    + "update_user_book_read(id:$id,object:$read) { id error user_book_read { "
                    + READ_FIELDS
                    + " } } }";

    public static final class Failure extends IOException {
        public final int status;

        Failure(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    interface Transport {
        JSONObject post(String url, String contentType, String token, String body) throws Exception;
    }

    private final Transport transport;

    public HardcoverApi() {
        this(HardcoverApi::httpsPost);
    }

    HardcoverApi(Transport transport) {
        this.transport = transport;
    }

    public static String randomValue() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String challenge(String verifier) throws Exception {
        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(
                        MessageDigest.getInstance("SHA-256")
                                .digest(verifier.getBytes(StandardCharsets.US_ASCII)));
    }

    public static String authorizationUrl(String clientId, String state, String verifier)
            throws Exception {
        return AUTHORIZE
                + "?"
                + form(
                        "client_id",
                        clientId,
                        "redirect_uri",
                        REDIRECT,
                        "response_type",
                        "code",
                        "state",
                        state,
                        "code_challenge",
                        challenge(verifier),
                        "code_challenge_method",
                        "S256",
                        "scope",
                        SCOPES);
    }

    /**
     * Validate the exact registered redirect, one state and issuer; never accept an implicit token.
     */
    static String callbackCode(String address, String expectedState) throws Exception {
        if (address == null || address.length() > 8192)
            throw new IOException("Hardcover sign-in could not be verified. Try again.");
        URI uri = new URI(address);
        if (!REDIRECT.equals(
                        new URI(uri.getScheme(), uri.getAuthority(), uri.getPath(), null, null)
                                .toString())
                || uri.getRawFragment() != null
                || uri.getRawQuery() == null)
            throw new IOException("Hardcover sign-in could not be verified. Try again.");
        Map<String, String> parameters = new HashMap<>();
        for (String part : uri.getRawQuery().split("&")) {
            int separator = part.indexOf('=');
            if (separator <= 0) continue;
            String name = URLDecoder.decode(part.substring(0, separator), "UTF-8");
            String value = URLDecoder.decode(part.substring(separator + 1), "UTF-8");
            if (parameters.put(name, value) != null)
                throw new IOException("Hardcover sign-in could not be verified. Try again.");
        }
        if (!expectedState.equals(parameters.get("state")) || !ISSUER.equals(parameters.get("iss")))
            throw new IOException("Hardcover sign-in could not be verified. Try again.");
        if (parameters.containsKey("error")) return null;
        String code = parameters.get("code");
        if (code == null || code.isEmpty())
            throw new IOException("Hardcover sign-in could not be verified. Try again.");
        return code;
    }

    public JSONObject exchange(String clientId, String code, String verifier) throws Exception {
        return token(
                form(
                        "client_id",
                        clientId,
                        "grant_type",
                        "authorization_code",
                        "code",
                        code,
                        "redirect_uri",
                        REDIRECT,
                        "code_verifier",
                        verifier));
    }

    public JSONObject refresh(String clientId, String refresh) throws Exception {
        return token(
                form(
                        "client_id",
                        clientId,
                        "grant_type",
                        "refresh_token",
                        "refresh_token",
                        refresh));
    }

    private JSONObject token(String body) throws Exception {
        JSONObject result = transport.post(TOKEN, "application/x-www-form-urlencoded", null, body);
        if (!result.optString("access_token").startsWith("hc_at_")
                || !result.optString("refresh_token").startsWith("hc_rt_")
                || result.optLong("expires_in") <= 0)
            throw new Failure(400, "Invalid Hardcover authorization response.");
        return result.put(
                "expires_at",
                System.currentTimeMillis()
                        + Math.min(result.getLong("expires_in"), 7L * 24 * 3600) * 1000);
    }

    public void revoke(String clientId, String token) throws Exception {
        transport.post(
                REVOKE,
                "application/x-www-form-urlencoded",
                null,
                form("client_id", clientId, "token", token, "token_type_hint", "refresh_token"));
    }

    public JSONObject account(String token) throws Exception {
        JSONArray me = graphql(token, ME, new JSONObject()).getJSONArray("me");
        if (me.length() != 1 || me.getJSONObject(0).getInt("id") <= 0)
            throw new Failure(400, "Could not identify your Hardcover account.");
        return me.getJSONObject(0);
    }

    public static final class Read {
        public final int libraryId, bookId, userId, readId, editionId, percent, total, status;
        public final String title, authors, editionTitle;
        public final boolean audio, open, finished;

        Read(
                int libraryId,
                int bookId,
                int userId,
                int readId,
                int editionId,
                int percent,
                int total,
                int status,
                String title,
                String authors,
                String editionTitle,
                boolean audio,
                boolean open,
                boolean finished) {
            this.libraryId = libraryId;
            this.bookId = bookId;
            this.userId = userId;
            this.readId = readId;
            this.editionId = editionId;
            this.percent = percent;
            this.total = total;
            this.status = status;
            this.title = title;
            this.authors = authors;
            this.editionTitle = editionTitle;
            this.audio = audio;
            this.open = open;
            this.finished = finished;
        }

        public boolean eligible() {
            return status == 2 && open && total > 0 && editionId > 0 && readId > 0;
        }

        public String editionLabel() {
            if (total <= 0) return "Edition length unavailable";
            return (audio
                            ? (total / 3600 + "h " + (total % 3600 / 60) + "m audiobook")
                            : total + " pages")
                    + (editionTitle.isEmpty() || editionTitle.equals(title)
                            ? ""
                            : " · " + editionTitle);
        }
    }

    public List<Read> current(String token, int accountId) throws Exception {
        List<Read> result = new ArrayList<>();
        // Paginate the actual personal library rather than sending its contents to another service.
        for (int offset = 0; offset < 10000; offset += 50) {
            JSONArray me =
                    graphql(token, CURRENT, new JSONObject().put("offset", offset))
                            .getJSONArray("me");
            if (me.length() != 1 || me.getJSONObject(0).getInt("id") != accountId)
                throw new Failure(401, "Hardcover account changed.");
            JSONArray page = me.getJSONObject(0).getJSONArray("user_books");
            for (int i = 0; i < page.length(); i++) {
                Read row = parse(page.getJSONObject(i));
                if (row.userId != accountId) throw new Failure(401, "Hardcover account changed.");
                result.add(row);
            }
            if (page.length() < 50) return result;
        }
        throw new Failure(400, "Hardcover returned too many reading entries.");
    }

    public Read lookup(String token, int libraryId, int accountId) throws Exception {
        JSONObject entry =
                graphql(token, LOOKUP, new JSONObject().put("id", libraryId))
                        .optJSONObject("user_books_by_pk");
        if (entry == null) return null;
        Read read = parse(entry);
        if (read.userId != accountId || read.libraryId != libraryId)
            throw new Failure(401, "Hardcover account changed.");
        return read;
    }

    static Read parse(JSONObject entry) throws Exception {
        JSONObject book = entry.getJSONObject("book");
        String title = book.getString("title");
        List<String> authors = new ArrayList<>();
        JSONArray contributions = book.optJSONArray("contributions");
        if (contributions != null)
            for (int i = 0; i < contributions.length(); i++) {
                JSONObject item = contributions.getJSONObject(i);
                JSONObject role = item.optJSONObject("contributor_role");
                String name =
                        role == null
                                ? item.optString("contribution", "")
                                : role.optString("name", "");
                // A narrator/editor is not the author. A missing role is not safe for automatic
                // matching.
                if (!"author".equals(normalize(name))) continue;
                JSONObject author = item.optJSONObject("author");
                if (author != null && !author.optString("name", "").trim().isEmpty())
                    authors.add(author.getString("name"));
            }
        String credits = String.join(", ", authors);
        JSONArray reads = entry.getJSONArray("active_reads");
        JSONObject chosen = null;
        int openCount = 0;
        for (int i = 0; i < reads.length(); i++) {
            JSONObject r = reads.getJSONObject(i);
            if (!r.isNull("started_at") && r.isNull("finished_at") && r.isNull("paused_at")) {
                if (chosen == null) chosen = r;
                openCount++;
            }
        }
        JSONArray latest = entry.getJSONArray("latest_read");
        if (chosen == null && latest.length() > 0) chosen = latest.getJSONObject(0);
        // Treat an inconsistent nested session as unavailable, even if its edition is valid.
        if (chosen != null && chosen.optInt("user_book_id", -1) != entry.getInt("id")) {
            chosen = null;
            openCount = 0;
        }
        JSONObject edition = chosen == null ? null : chosen.optJSONObject("edition");
        boolean audio = edition != null && edition.optInt("reading_format_id", -1) == 2;
        int format = edition == null ? -1 : edition.optInt("reading_format_id", -1);
        // Print and ebook are 1 and 4; unknown formats cannot be safely converted.
        int total =
                edition == null
                        ? 0
                        : audio
                                ? edition.optInt("audio_seconds", 0)
                                : (format == 1 || format == 4) ? edition.optInt("pages", 0) : 0;
        boolean finished = chosen != null && !chosen.isNull("finished_at");
        return new Read(
                entry.getInt("id"),
                book.getInt("id"),
                entry.getInt("user_id"),
                chosen == null ? 0 : chosen.getInt("id"),
                edition == null ? 0 : edition.getInt("id"),
                chosen == null ? -1 : readPercent(chosen, total, audio),
                total,
                entry.getInt("status_id"),
                title,
                credits,
                edition == null ? "" : edition.optString("title", ""),
                audio,
                openCount == 1,
                finished);
    }

    static int readPercent(JSONObject read, int total, boolean audio) {
        if (!read.isNull("finished_at")) return 100;
        // The official SDK writes progress as a percentage (0..100) with the equivalent unit.
        double saved = read.optDouble("progress", Double.NaN);
        int position = read.optInt(audio ? "progress_seconds" : "progress_pages", -1);
        if (total <= 0 || position < 0) return -1;
        if (Double.isFinite(saved) && saved >= 0 && saved <= 100) {
            int percent = (int) Math.floor(saved);
            // Honor an explicit percentage only when its corresponding unit agrees. This keeps
            // 99% of a 50-page edition at 99% instead of 98%, and tolerates older fraction fields.
            long expected = (percent * (long) total + 99) / 100;
            if (percent < 100) expected = Math.min(expected, total - 1L);
            if (position == expected) return percent;
        }
        return Math.min(100, (int) (position * 100L / total));
    }

    public static int wholePercent(long position, long duration, boolean finished) {
        int percent = ListeningProgress.percentage(position, duration, finished);
        return finished ? percent : Math.min(99, percent);
    }

    /** Latest official SDK math: round unit upward, except never complete a sub-100% read. */
    static JSONObject progressFields(int percent, int total, boolean audio) throws Exception {
        if (percent < 0 || percent > 100 || total <= 0)
            throw new IllegalArgumentException("Invalid reading progress.");
        long position = (percent * (long) total + 99) / 100;
        if (percent < 100) position = Math.min(position, total - 1L);
        return new JSONObject()
                .put("progress", percent)
                .put(audio ? "progress_seconds" : "progress_pages", position);
    }

    public void update(String token, Read read, int percent) throws Exception {
        if (!read.eligible()) throw new Failure(400, "Hardcover read is not in progress.");
        JSONObject payload = progressFields(percent, read.total, read.audio);
        JSONObject response =
                graphql(token, UPDATE, new JSONObject().put("id", read.readId).put("read", payload))
                        .getJSONObject("update_user_book_read");
        JSONObject saved = response.optJSONObject("user_book_read");
        String unit = read.audio ? "progress_seconds" : "progress_pages";
        if (!response.isNull("error"))
            throw new Failure(400, "Hardcover rejected the progress update.");
        if (saved == null
                || saved.optInt("id") != read.readId
                || saved.optInt("user_book_id") != read.libraryId
                || saved.optJSONObject("edition") == null
                || saved.getJSONObject("edition").optInt("id") != read.editionId
                || saved.optLong(unit, -1) != payload.getLong(unit)
                || readPercent(saved, read.total, read.audio) != percent)
            throw new Failure(
                    409, "Hardcover did not confirm the requested percentage. Retrying later.");
    }

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    static String normalize(String value) {
        if (value == null) return "";
        String normalized = Normalizer.normalize(value, Normalizer.Form.NFKC).trim();
        return WHITESPACE.matcher(normalized).replaceAll(" ").toLowerCase(Locale.ROOT);
    }

    /** Unambiguous exact title+author match, never a title-only fuzzy guess. */
    public static Read uniqueMatch(String title, String authors, List<Read> entries) {
        String t = normalize(title), a = normalize(authors);
        if (t.isEmpty() || a.isEmpty()) return null;
        Read match = null;
        for (Read entry : entries) {
            if (!t.equals(normalize(entry.title)) || !a.equals(normalize(entry.authors))) continue;
            if (match != null || !entry.eligible()) return null;
            match = entry;
        }
        return match;
    }

    JSONObject graphql(String token, String query, JSONObject variables) throws Exception {
        JSONObject response =
                transport.post(
                        GRAPHQL,
                        "application/json",
                        token,
                        new JSONObject()
                                .put("query", query)
                                .put("variables", variables)
                                .toString());
        JSONArray errors = response.optJSONArray("errors");
        if (errors != null && errors.length() > 0)
            throw new Failure(400, "Hardcover could not complete the request.");
        JSONObject data = response.optJSONObject("data");
        if (data == null) throw new Failure(400, "Invalid Hardcover response.");
        return data;
    }

    static String form(String... fields) throws Exception {
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < fields.length; i += 2) {
            if (i > 0) body.append('&');
            body.append(URLEncoder.encode(fields[i], "UTF-8"))
                    .append('=')
                    .append(URLEncoder.encode(fields[i + 1], "UTF-8"));
        }
        return body.toString();
    }

    private static JSONObject httpsPost(String address, String type, String token, String body)
            throws Exception {
        // Only fixed, official HTTPS endpoints, never follow cross-host redirects.
        if (!GRAPHQL.equals(address) && !TOKEN.equals(address) && !REVOKE.equals(address))
            throw new IOException("Unexpected Hardcover endpoint.");
        HttpsURLConnection conn = (HttpsURLConnection) new URL(address).openConnection();
        try {
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(12000);
            conn.setReadTimeout(30000);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", type);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("User-Agent", "Ramble Android");
            if (token != null) conn.setRequestProperty("Authorization", "Bearer " + token);
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            conn.setFixedLengthStreamingMode(bytes.length);
            try (java.io.OutputStream out = conn.getOutputStream()) {
                out.write(bytes);
            }
            int status = conn.getResponseCode();
            if (status < 200 || status >= 300) {
                String message =
                        status == 401
                                ? "Reconnect Hardcover."
                                : status == 403
                                        ? "Hardcover permission denied. Reconnect with the required permissions."
                                        : status == 429
                                                ? "Hardcover rate limit reached. Retrying later."
                                                : status >= 500
                                                        ? "Hardcover is temporarily unavailable."
                                                        : "Hardcover request failed.";
                throw new Failure(status, message);
            }
            ByteArrayOutputStream result = new ByteArrayOutputStream();
            try (InputStream input = conn.getInputStream()) {
                byte[] buffer = new byte[8192];
                int n;
                while ((n = input.read(buffer)) != -1) {
                    if (result.size() + n > 4 * 1024 * 1024)
                        throw new IOException("Hardcover response too large.");
                    result.write(buffer, 0, n);
                }
            }
            if (result.size() == 0 && REVOKE.equals(address)) return new JSONObject();
            return new JSONObject(result.toString("UTF-8"));
        } finally {
            conn.disconnect();
        }
    }
}
