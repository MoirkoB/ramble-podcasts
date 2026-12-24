package app.ramblepodcast.data;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Metadata retained for downloaded episodes after they leave their RSS feed. */
final class EpisodeArchive {
    private static final String PREFIX = "archive:";

    private EpisodeArchive() {}

    static Map<String, Map<String, String>> bySubscription(Map<String, ?> preferences) {
        Map<String, Map<String, String>> archives = new HashMap<>();
        for (Map.Entry<String, ?> entry : preferences.entrySet()) {
            String key = entry.getKey();
            if (!key.startsWith(PREFIX) || !(entry.getValue() instanceof String)) continue;
            int separator = key.indexOf(':', PREFIX.length());
            if (separator <= PREFIX.length() || separator == key.length() - 1) continue;
            String subscription = key.substring(PREFIX.length(), separator);
            String episode = key.substring(separator + 1);
            archives.computeIfAbsent(subscription, ignored -> new LinkedHashMap<>())
                    .put(episode, (String) entry.getValue());
        }
        return archives;
    }

    static String encode(Feed.Episode episode) {
        try {
            JSONObject record =
                    new JSONObject()
                            .put("id", episode.id)
                            .put("originalId", episode.originalId)
                            .put("title", episode.title)
                            .put("description", episode.description)
                            .put("artwork", episode.artwork)
                            .put("artworkUrls", new JSONArray(episode.artworkUrls))
                            .put("audio", episode.audio)
                            .put("chapters", episode.chapters)
                            .put("date", episode.date)
                            .put("duration", episode.durationMs)
                            .put("size", episode.lengthBytes);
            JSONArray embedded = new JSONArray();
            for (Feed.Chapter chapter : episode.embeddedChapters) {
                embedded.put(
                        new JSONObject()
                                .put("time", chapter.startMs)
                                .put("title", chapter.title)
                                .put("artwork", chapter.artwork)
                                .put("url", chapter.url));
            }
            return record.put("embedded", embedded).toString();
        } catch (JSONException e) {
            throw new IllegalStateException("Episode contains invalid archive metadata", e);
        }
    }

    static Feed.Episode decode(String episodeId, String json) throws JSONException {
        JSONObject record = new JSONObject(json);
        List<Feed.Chapter> embedded = new ArrayList<>();
        JSONArray entries = record.optJSONArray("embedded");
        if (entries != null) {
            for (int i = 0; i < entries.length(); i++) {
                JSONObject chapter = entries.getJSONObject(i);
                embedded.add(
                        new Feed.Chapter(
                                chapter.getLong("time"),
                                chapter.getString("title"),
                                chapter.optString("artwork"),
                                chapter.optString("url")));
            }
        }
        String artwork = record.optString("artwork");
        List<String> artworkUrls = new ArrayList<>();
        JSONArray variants = record.optJSONArray("artworkUrls");
        if (variants != null) {
            for (int i = 0; i < variants.length(); i++) {
                String url = variants.optString(i);
                if (!url.isEmpty()) artworkUrls.add(url);
            }
        }
        if (artworkUrls.isEmpty() && !artwork.isEmpty()) artworkUrls.add(artwork);
        String originalId = record.optString("originalId", episodeId);
        if (originalId.isEmpty()) originalId = episodeId;
        return new Feed.Episode(
                episodeId,
                record.getString("title"),
                record.optString("description"),
                artwork,
                record.optString("audio"),
                record.optString("chapters"),
                record.optString("date"),
                record.optLong("duration", -1),
                record.optLong("size", -1),
                embedded,
                artworkUrls,
                originalId);
    }
}
