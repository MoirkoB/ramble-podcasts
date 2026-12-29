package app.ramblepodcast.data.backup;

import android.content.SharedPreferences;

import app.ramblepodcast.data.StableIds;
import app.ramblepodcast.data.SubscriptionVisibility;
import app.ramblepodcast.playback.PodcastSpeed;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A versioned portable backup. Device-specific document grants, media, and jobs are not exported.
 */
public final class BackupCodec {
    static final String FORMAT = "ramble-backup";
    static final int VERSION = 1;
    private static final int LIMIT = 16 * 1024 * 1024;
    private static final int MAX_FEEDS = 2000;
    private static final String ID = "[a-zA-Z0-9:_-]{1,100}";
    public static final Set<String> FLAGS =
            Collections.unmodifiableSet(
                    new HashSet<>(
                            Arrays.asList(
                                    "autoDownload",
                                    "wifi",
                                    "autoDelete",
                                    "swapUnfoldedPlayer",
                                    "openPlayerOnLaunch",
                                    "audiobookChapterProgress",
                                    "newEpisodeNotifications")));

    public static final class FeedRecord {
        public final String url, title, alias;
        public final SubscriptionVisibility visibility;
        public final boolean legacy;

        public FeedRecord(
                String url,
                String title,
                String alias,
                SubscriptionVisibility visibility,
                boolean legacy) {
            this.url = url;
            this.title = title;
            this.alias = alias;
            this.visibility = visibility;
            this.legacy = legacy;
        }
    }

    public static final class Document {
        public final List<FeedRecord> feeds;
        public final Map<String, Object> library, player;
        public final String detachedLegacyKey;

        public Document(
                List<FeedRecord> feeds, Map<String, Object> library, Map<String, Object> player) {
            this(feeds, library, player, "");
        }

        public Document(
                List<FeedRecord> feeds,
                Map<String, Object> library,
                Map<String, Object> player,
                String detachedLegacyKey) {
            this.feeds = feeds;
            this.library = library;
            this.player = player;
            this.detachedLegacyKey = detachedLegacyKey;
        }
    }

    private BackupCodec() {}

    public static byte[] write(Document backup) throws IOException {
        try {
            JSONArray feeds = new JSONArray();
            for (FeedRecord f : backup.feeds)
                feeds.put(
                        f.visibility.write(
                                new JSONObject()
                                        .put("url", f.url)
                                        .put("title", f.title)
                                        .put("alias", f.alias)
                                        .put("legacy", f.legacy)));
            validateDetachedLegacyKey(backup.detachedLegacyKey, backup.feeds);
            JSONObject root =
                    new JSONObject()
                            .put("format", FORMAT)
                            .put("version", VERSION)
                            .put("feeds", feeds)
                            .put("library", object(backup.library))
                            // Keep the empty field for compatibility with older Ramble versions.
                            .put("episodeList", new JSONObject())
                            .put("player", object(backup.player));
            if (!backup.detachedLegacyKey.isEmpty())
                root.put("detachedLegacyKey", backup.detachedLegacyKey);
            byte[] data = root.toString().getBytes(StandardCharsets.UTF_8);
            if (data.length > LIMIT) throw new IOException("Backup is too large.");
            return data;
        } catch (JSONException bad) {
            throw new IOException("Couldn’t create a backup.", bad);
        }
    }

    private static JSONObject object(Map<String, Object> entries) throws JSONException {
        JSONObject out = new JSONObject();
        for (Map.Entry<String, Object> pair : entries.entrySet()) {
            Object value = pair.getValue();
            if (value instanceof Collection<?>) value = new JSONArray((Collection<?>) value);
            out.put(pair.getKey(), value);
        }
        return out;
    }

    public static Document read(InputStream input) throws IOException {
        if (input == null) throw new IOException("Couldn’t open the backup.");
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int n; (n = input.read(buffer)) != -1; ) {
                if (n > LIMIT - bytes.size()) throw new IOException("Backup is too large.");
                bytes.write(buffer, 0, n);
            }
            JSONObject root = new JSONObject(bytes.toString("UTF-8"));
            if (!FORMAT.equals(root.optString("format")) || root.optInt("version", -1) != VERSION)
                throw new IOException("This isn’t a supported Ramble backup.");
            JSONArray records = root.getJSONArray("feeds");
            if (records.length() > MAX_FEEDS)
                throw new IOException("This backup contains too many subscriptions.");
            Set<String> urls = new LinkedHashSet<>();
            List<FeedRecord> feeds = new ArrayList<>(records.length());
            boolean legacy = false;
            for (int i = 0; i < records.length(); i++) {
                JSONObject f = records.getJSONObject(i);
                String url = f.getString("url").trim();
                if (url.isEmpty() || url.length() > 8192 || !urls.add(url))
                    throw new IOException("This backup has invalid or duplicate feed links.");
                boolean old = f.getBoolean("legacy");
                if (old && legacy)
                    throw new IOException("This backup has conflicting old subscription IDs.");
                legacy |= old;
                feeds.add(
                        new FeedRecord(
                                url,
                                clean(f.optString("title"), 220),
                                clean(f.optString("alias"), 100),
                                SubscriptionVisibility.read(f, f.getBoolean("active")),
                                old));
            }
            String detachedLegacyKey = "";
            if (root.has("detachedLegacyKey")) {
                Object value = root.get("detachedLegacyKey");
                if (!(value instanceof String) || ((String) value).isEmpty())
                    throw new IOException("This backup has an invalid old subscription ID.");
                detachedLegacyKey = (String) value;
            }
            validateDetachedLegacyKey(detachedLegacyKey, feeds);
            return new Document(
                    feeds,
                    filterObject(root.getJSONObject("library"), "library"),
                    filterObject(root.getJSONObject("player"), "player"),
                    detachedLegacyKey);
        } catch (JSONException | StackOverflowError bad) {
            throw new IOException("Couldn’t read this Ramble backup.", bad);
        }
    }

    private static void validateDetachedLegacyKey(String key, List<FeedRecord> feeds)
            throws IOException {
        if (key.isEmpty()) return;
        if (!key.matches("[0-9a-f]{64}"))
            throw new IOException("This backup has an invalid old subscription ID.");
        for (FeedRecord feed : feeds) {
            if (feed.legacy || key.equals(StableIds.hash(feed.url)))
                throw new IOException("This backup has conflicting old subscription IDs.");
        }
    }

    public static String clean(String value, int limit) {
        String trimmed = value.trim();
        if (trimmed.length() <= limit) return trimmed;
        int end = Character.isHighSurrogate(trimmed.charAt(limit - 1)) ? limit - 1 : limit;
        return trimmed.substring(0, end);
    }

    public static Map<String, Object> filter(Map<String, ?> from, String kind) {
        Map<String, Object> copy = new LinkedHashMap<>();
        for (Map.Entry<String, ?> pair : from.entrySet()) {
            Object value = cleanField(kind, pair.getKey(), pair.getValue());
            if (value != null) copy.put(pair.getKey(), value);
        }
        return copy;
    }

    private static Map<String, Object> filterObject(JSONObject from, String kind)
            throws JSONException {
        Map<String, Object> values = new LinkedHashMap<>();
        java.util.Iterator<String> keys = from.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            Object value = from.get(key);
            if (value instanceof JSONArray) {
                JSONArray items = (JSONArray) value;
                if (items.length() > 100_000) continue;
                List<String> set = new ArrayList<>(items.length());
                for (int i = 0; i < items.length(); i++)
                    if (items.opt(i) instanceof String) set.add(items.getString(i));
                value = set;
            }
            Object filtered = cleanField(kind, key, value);
            if (filtered != null) values.put(key, filtered);
        }
        return values;
    }

    private static Object cleanField(String kind, String key, Object value) {
        if ("player".equals(kind)) {
            return PodcastSpeed.accepts(key) ? PodcastSpeed.read(value) : null;
        }
        if (!"library".equals(kind)) return null;
        if (key.startsWith("pos:abs:") || key.startsWith("duration:abs:") || key.startsWith("played:abs:")) return null;
        if ("last".equals(key) && value instanceof String && ((String) value).startsWith("abs:")) return null;
        if (FLAGS.contains(key)) return value instanceof Boolean ? value : null;
        if ("last".equals(key))
            return value instanceof String && ((String) value).matches(ID) ? value : null;
        if ((key.startsWith("pos:") || key.startsWith("duration:"))
                && key.substring(key.indexOf(':') + 1).matches(ID))
            return value instanceof Number && ((Number) value).longValue() >= 0
                    ? ((Number) value).longValue()
                    : null;
        if (key.startsWith("played:") && key.substring(7).matches(ID))
            return value instanceof Boolean ? value : null;
        if (key.equals("newest") || key.matches("newest:[0-9a-f]{64}"))
            return value instanceof Number ? ((Number) value).longValue() : null;
        if ((key.equals("seen") || key.matches("seen:[0-9a-f]{64}"))
                && value instanceof Collection<?>) {
            Set<String> seen = new LinkedHashSet<>();
            for (Object id : (Collection<?>) value) {
                if (id instanceof String && ((String) id).matches(ID)) seen.add((String) id);
                if (seen.size() >= 100_000) break;
            }
            return seen;
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    public static void apply(SharedPreferences.Editor editor, Map<String, Object> fields) {
        for (Map.Entry<String, Object> pair : fields.entrySet()) {
            String k = pair.getKey();
            Object v = pair.getValue();
            if (v instanceof String) editor.putString(k, (String) v);
            else if (v instanceof Boolean) editor.putBoolean(k, (Boolean) v);
            else if (v instanceof Integer) editor.putInt(k, (Integer) v);
            else if (v instanceof Long) editor.putLong(k, (Long) v);
            else if (v instanceof Float) editor.putFloat(k, (Float) v);
            else if (v instanceof Set<?>) editor.putStringSet(k, (Set<String>) v);
        }
    }
}
