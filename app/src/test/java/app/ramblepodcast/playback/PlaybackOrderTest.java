package app.ramblepodcast.playback;

import static org.junit.Assert.*;

import app.ramblepodcast.data.Feed;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;
import java.util.function.Function;

public final class PlaybackOrderTest {
    @Test
    public void audiobooksUseLengthAndCompletionWhilePodcastsRemainChronological() {
        Feed.Episode longBook = new Feed.Episode("abs:long", "Long", "", "", "", "", "", 20000, List.of());
        Feed.Episode shortBook = new Feed.Episode("abs:short", "Short", "", "", "", "", "", 5000, List.of());
        Feed.Episode finished = new Feed.Episode("abs:finished", "Finished", "", "", "", "", "", 1000, List.of());
        Feed.Episode later = episode("later", "2025-03-01T00:00:00Z");
        Feed.Episode earlier = episode("earlier", "2025-01-01T00:00:00Z");
        List<Feed.Episode> input = List.of(longBook, later, finished, shortBook, earlier);
        Function<String,String> owner = id -> id.startsWith("abs:") ? "book-source" : "rss-source";
        assertEquals(List.of(shortBook,longBook),
                PlaybackOrder.visibleEpisodes(input,"book-source",owner,id -> id.equals("abs:finished")));
        assertEquals(List.of(earlier,later,shortBook,longBook),
                PlaybackOrder.visibleEpisodes(input,null,owner,id -> id.equals("abs:finished")));
        String id = "abs:" + "a".repeat(64);
        assertEquals(id, PlaybackOrder.episodeId(PlaybackOrder.carMediaId("show:"+"b".repeat(64),id)));
    }

    @Test
    public void followsVisibleSortAndNeverWrapsOrFindsUnlistedItems() {
        List<String> visible = List.of("sorted-first", "sorted-third", "sorted-second");
        assertEquals("sorted-third", nextForOnePodcast(visible, "sorted-first", id -> true));
        assertEquals("sorted-second", nextForOnePodcast(visible, "sorted-third", id -> true));
        assertNull(nextForOnePodcast(visible, "sorted-second", id -> true));
        assertNull(nextForOnePodcast(visible, "hidden", id -> true));
        assertNull(nextForOnePodcast(List.of(), "hidden", id -> true));
    }

    @Test
    public void skipsRemovedItemsInTheSameList() {
        assertEquals("c", nextForOnePodcast(List.of("a", "b", "c"), "a", id -> !id.equals("b")));
        assertNull(nextForOnePodcast(List.of("a", "b"), "a", id -> false));
    }

    private static String nextForOnePodcast(
            List<String> list, String current, java.util.function.Predicate<String> available) {
        return PlaybackOrder.nextInPodcast(list, current, id -> "same-show", available);
    }

    @Test
    public void anotherShowStopsAutoPlayInsteadOfJumpingPastIt() {
        List<String> mixed = List.of("a1", "a2", "b1", "a3");
        assertEquals(
                "a2",
                PlaybackOrder.nextInPodcast(mixed, "a1", id -> id.substring(0, 1), id -> true));
        assertNull(PlaybackOrder.nextInPodcast(mixed, "a2", id -> id.substring(0, 1), id -> true));
        assertNull(
                PlaybackOrder.nextInPodcast(
                        mixed, "a2", id -> id.substring(0, 1), id -> !id.equals("b1")));
        assertNull(
                PlaybackOrder.nextInPodcast(
                        mixed, "a1", id -> id.substring(0, 1), id -> !id.equals("a2")));
    }

    @Test
    public void missingPodcastIdentityCannotAutoPlay() {
        assertNull(PlaybackOrder.nextInPodcast(List.of("a", "b"), "a", id -> "", id -> true));
        assertNull(
                PlaybackOrder.nextInPodcast(
                        List.of("a", "b"), "a", id -> id.equals("a") ? "known" : "", id -> true));
    }

    @Test
    public void phoneAndCarListOnlyUnplayedOldestFirst() {
        Feed.Episode first = episode("first", "2025-01-01T00:00:00Z");
        Feed.Episode played = episode("played", "2025-02-01T00:00:00Z");
        Feed.Episode other = episode("other", "2025-03-01T00:00:00Z");
        Feed.Episode last = episode("last", "2025-04-01T00:00:00Z");
        Feed.Episode undated = episode("undated", "");
        List<Feed.Episode> feed = List.of(last, undated, other, played, first);
        java.util.function.Function<String, String> podcast = id -> id.equals("other") ? "b" : "a";
        java.util.function.Predicate<String> listened = id -> id.equals("played");
        List<Feed.Episode> ordered = PlaybackOrder.oldestFirst(feed);
        assertEquals(
                List.of(first, other, last, undated),
                PlaybackOrder.filterEpisodes(ordered, null, podcast, listened));
        assertEquals(
                List.of(first, last, undated),
                PlaybackOrder.filterEpisodes(ordered, "a", podcast, listened));
        assertEquals(
                List.of(first, other, last, undated),
                PlaybackOrder.visibleEpisodes(feed, null, podcast, listened));
        assertEquals(List.of(last, undated, other, played, first), feed);
    }

    @Test
    public void manualSkipUsesVisibleOrderAndNeverSelectsPlayedOrMissingEpisodes() {
        List<String> order = List.of("old", "played", "missing", "new", "newest");
        java.util.function.Predicate<String> available =
                id -> !id.equals("played") && !id.equals("missing");
        assertEquals("new", PlaybackOrder.adjacent(order, "old", true, available));
        assertEquals("old", PlaybackOrder.adjacent(order, "new", false, available));
        assertNull(PlaybackOrder.adjacent(order, "newest", true, available));
        assertNull(PlaybackOrder.adjacent(order, "old", false, available));
        assertNull(PlaybackOrder.adjacent(order, "hidden", true, available));
    }

    @Test
    public void cachedChronologicalIdsRebuildOnlyForNewFeedAndFilterAtSkipTime() {
        Feed.Episode older = episode("older", "2025-01-01T00:00:00Z");
        Feed.Episode anchor = episode("anchor", "2025-02-01T00:00:00Z");
        Feed.Episode newer = episode("newer", "2025-03-01T00:00:00Z");
        Feed.Episode undated = episode("undated", "");
        Feed snapshot = new Feed("Show", "", List.of(newer, undated, older, anchor));
        PlaybackOrder.OldestIds cache = new PlaybackOrder.OldestIds();
        List<String> ids = cache.forFeed(snapshot);
        assertEquals(List.of("older", "anchor", "newer", "undated"), ids);
        assertSame(ids, cache.forFeed(snapshot));
        assertEquals("newer", PlaybackOrder.adjacent(ids, "anchor", true, id -> true));
        assertEquals(
                "undated",
                PlaybackOrder.adjacent(ids, "anchor", true, id -> !id.equals("newer")));
        assertNull(PlaybackOrder.adjacent(ids, "anchor", true, id -> id.equals("older")));
        assertEquals(
                List.of("anchor", "undated"),
                cache.forFeed(new Feed("Show", "", List.of(undated, anchor))));
        assertTrue(cache.forFeed(null).isEmpty());
    }

    private static Feed.Episode episode(String id, String date) {
        return new Feed.Episode(
                id,
                id,
                "",
                "",
                "https://example.test/episode.mp3",
                "",
                date,
                -1,
                java.util.Collections.emptyList());
    }

    @Test
    public void carPlaybackIdentifiesTheActualTabOrShowWithoutChangingEpisodeIdentity() {
        String episode = "rss:" + "e".repeat(64);
        String scope = "show:" + "a".repeat(64);
        String scoped = PlaybackOrder.carMediaId(scope, episode);
        assertEquals(scope, PlaybackOrder.scopeOf(scoped));
        assertEquals(episode, PlaybackOrder.episodeId(scoped));
        assertEquals(
                "downloads", PlaybackOrder.scopeOf(PlaybackOrder.carMediaId("downloads", episode)));
        assertNull(PlaybackOrder.scopeOf(episode));
        assertEquals(episode, PlaybackOrder.episodeId(episode));
        assertNull(PlaybackOrder.scopeOf("queue|phone|" + episode));
        assertNull(PlaybackOrder.scopeOf("queue|all|https://example.net/private"));
    }

    private static final Function<String, String> SHOW = id -> id.startsWith("a") ? "one" : "two";

    @Test
    public void carAutoPlayFollowsGivenOrder() {
        assertEquals(
                "a2",
                PlaybackOrder.immediateNext(Arrays.asList("a1", "a2"), "a1", SHOW, id -> true));
        assertEquals(
                "a1",
                PlaybackOrder.immediateNext(Arrays.asList("a2", "a1"), "a2", SHOW, id -> true));
        assertNull(PlaybackOrder.immediateNext(Arrays.asList("a2", "a1"), "a1", SHOW, id -> true));
    }

    @Test
    public void neverSkipsTheImmediateRow() {
        assertNull(
                PlaybackOrder.immediateNext(
                        Arrays.asList("a1", "b1", "a2"), "a1", SHOW, id -> true));
        assertNull(
                PlaybackOrder.immediateNext(
                        Arrays.asList("a1", "a2", "a3"), "a1", SHOW, id -> !"a2".equals(id)));
        assertNull(
                PlaybackOrder.immediateNext(
                        Arrays.asList("a1", "a2"), "missing", SHOW, id -> true));
    }
}
