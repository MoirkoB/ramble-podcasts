package app.ramblepodcast.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class EpisodeArchiveTest {
    @Test
    public void retainedDownloadKeepsSyncIdentityArtworkAndChapterMetadata() throws Exception {
        List<String> artwork =
                Arrays.asList("https://example.com/episode.png", "https://example.com/show.png");
        Feed.Chapter chapter =
                new Feed.Chapter(1500L, "Intro", artwork.get(0), "https://example.com/notes");
        Feed.Episode original =
                new Feed.Episode(
                        "rss:derived",
                        "Title",
                        "Notes",
                        artwork.get(0),
                        "https://example.com/audio.mp3",
                        "",
                        "2025-03-04T00:00:00Z",
                        5_000L,
                        400L,
                        Collections.singletonList(chapter),
                        artwork,
                        "original-guid");
        Feed.Episode restored = EpisodeArchive.decode(original.id, EpisodeArchive.encode(original));
        assertEquals(original.id, restored.id);
        assertEquals(original.originalId, restored.originalId);
        assertEquals(original.artworkUrls, restored.artworkUrls);
        assertEquals(original.audio, restored.audio);
        assertEquals(original.lengthBytes, restored.lengthBytes);
        assertEquals(chapter.startMs, restored.embeddedChapters.get(0).startMs);
        assertEquals(chapter.artwork, restored.embeddedChapters.get(0).artwork);
        assertEquals(chapter.url, restored.embeddedChapters.get(0).url);
    }

    @Test
    public void olderArchivesStillDecodeWithoutOriginalIdOrVariants() throws Exception {
        Feed.Episode restored =
                EpisodeArchive.decode(
                        "saved-id",
                        "{\"title\":\"Old download\",\"artwork\":\"https://example.com/old.png\","
                                + "\"embedded\":[{\"time\":2,\"title\":\"Old chapter\"}]}");
        assertEquals("saved-id", restored.originalId);
        assertEquals(
                Collections.singletonList("https://example.com/old.png"), restored.artworkUrls);
        assertEquals("Old chapter", restored.embeddedChapters.get(0).title);
        assertEquals("", restored.embeddedChapters.get(0).url);
    }

    @Test
    public void indexesOnlyArchiveRecordsAndPreservesNamespacedIds() {
        Map<String, Object> preferences = new LinkedHashMap<>();
        preferences.put("archive:showA:rss:one", "a");
        preferences.put("archive:showA:two", "b");
        preferences.put("archive:showB:two", "c");
        preferences.put("archive:showC:bad", 10L);
        preferences.put("archive::missing-show", "d");
        preferences.put("position:rss:one", 1L);
        Map<String, Map<String, String>> grouped = EpisodeArchive.bySubscription(preferences);
        assertEquals(
                Arrays.asList("rss:one", "two"), new ArrayList<>(grouped.get("showA").keySet()));
        assertEquals("a", grouped.get("showA").get("rss:one"));
        assertEquals("c", grouped.get("showB").get("two"));
        assertFalse(grouped.containsKey("showC"));
        assertEquals(2, grouped.size());
    }

    @Test
    public void newestFirstSortPreservesTieOrderAndKeepsUnknownDatesLast() {
        Feed.Episode older = episode("older", "2024-01-01T00:00:00Z");
        Feed.Episode newer = episode("newer", "2025-01-01T00:00:00Z");
        Feed.Episode sameDate = episode("same-date", "2025-01-01T00:00:00Z");
        Feed.Episode unknown = episode("unknown", "");
        List<Feed.Episode> episodes =
                new ArrayList<>(Arrays.asList(older, newer, unknown, sameDate));
        EpisodeDates.sort(episodes, false);
        assertEquals(Arrays.asList(newer, sameDate, older, unknown), episodes);
    }

    private static Feed.Episode episode(String id, String date) {
        return new Feed.Episode(id, id, "", "", "", "", date, -1, Collections.emptyList());
    }
}
