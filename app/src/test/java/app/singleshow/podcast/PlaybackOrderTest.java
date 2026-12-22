package app.singleshow.podcast;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.List;

public final class PlaybackOrderTest {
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
        return PlaybackOrder.nextInPodcast(list, current, 1, id -> "same-show", available);
    }

    @Test
    public void anotherShowStopsAutoPlayInsteadOfJumpingPastIt() {
        List<String> mixed = List.of("a1", "a2", "b1", "a3");
        assertEquals(
                "a2",
                PlaybackOrder.nextInPodcast(mixed, "a1", 1, id -> id.substring(0, 1), id -> true));
        assertNull(
                PlaybackOrder.nextInPodcast(mixed, "a2", 1, id -> id.substring(0, 1), id -> true));
        assertNull(
                PlaybackOrder.nextInPodcast(
                        mixed, "a2", 1, id -> id.substring(0, 1), id -> !id.equals("b1")));
        assertNull(
                PlaybackOrder.nextInPodcast(
                        mixed, "a1", 1, id -> id.substring(0, 1), id -> !id.equals("a2")));
    }

    @Test
    public void missingPodcastIdentityCannotAutoPlay() {
        assertNull(PlaybackOrder.nextInPodcast(List.of("a", "b"), "a", 1, id -> "", id -> true));
        assertNull(
                PlaybackOrder.nextInPodcast(
                        List.of("a", "b"),
                        "a",
                        1,
                        id -> id.equals("a") ? "known" : "",
                        id -> true));
    }

    @Test
    public void newestFirstWalksToTheNewerAdjacentEpisodeWithoutCrossingShows() {
        List<String> visible = List.of("history279", "wan", "pine", "history278", "history277");
        java.util.function.Function<String, String> podcast =
                id -> id.startsWith("history") ? "history" : id;
        assertEquals(
                "history278",
                PlaybackOrder.nextInPodcast(visible, "history277", -1, podcast, id -> true));
        assertNull(PlaybackOrder.nextInPodcast(visible, "history278", -1, podcast, id -> true));
        assertNull(PlaybackOrder.nextInPodcast(visible, "wan", -1, podcast, id -> true));
    }

    @Test
    public void feedAndCarOrderUseKnownDatesButUnknownDatesDoNotForceAReversal() {
        var dates = java.util.Map.of("new", 200L, "old", 100L);
        assertEquals(
                -1,
                PlaybackOrder.chronologicalDirection(
                        List.of("x", "new", "old", "y"),
                        id -> dates.getOrDefault(id, Long.MIN_VALUE)));
        assertEquals(
                1,
                PlaybackOrder.chronologicalDirection(
                        List.of("old", "new"), id -> dates.getOrDefault(id, Long.MIN_VALUE)));
        assertEquals(
                1, PlaybackOrder.chronologicalDirection(List.of("x", "y"), id -> Long.MIN_VALUE));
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
}
