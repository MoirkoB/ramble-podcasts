package app.ramblepodcast.playback;

import static org.junit.Assert.*;

import app.ramblepodcast.data.Feed;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class CarBrowseRouteTest {
    private static final String SHOW_A = "a".repeat(64);
    private static final String SHOW_B = "b".repeat(64);

    @Test
    public void allEpisodesRetainsScopeAcrossPages() {
        CarBrowseRoute first = CarBrowseRoute.parseEpisodes(CarBrowseRoute.EPISODES);
        assertNull(first.showKey);
        assertEquals(0, first.offset);
        assertEquals("unplayed-oldest", first.scope());
        assertEquals("browse:episodes:45", first.nextPage());
        CarBrowseRoute next = CarBrowseRoute.parseEpisodes(first.nextPage());
        assertEquals(first.scope(), next.scope());
        assertEquals(45, next.offset);
        assertEquals("browse:episodes:90", next.nextPage());
    }

    @Test
    public void podcastPagesHaveDistinctScopes() {
        CarBrowseRoute a = CarBrowseRoute.parseEpisodes(CarBrowseRoute.show(SHOW_A, 0));
        CarBrowseRoute b = CarBrowseRoute.parseEpisodes(CarBrowseRoute.show(SHOW_B, 0));
        assertNotEquals(a.scope(), b.scope());
        assertEquals(SHOW_A, a.showKey);
        CarBrowseRoute next = CarBrowseRoute.parseEpisodes(a.nextPage());
        assertEquals(a.scope(), next.scope());
        assertEquals(SHOW_A, next.showKey);
        assertEquals(45, next.offset);
    }

    @Test
    public void bothListsExcludePlayedAndSortOldestFirst() {
        Feed.Episode aOld = episode("a-old", "2025-01-01T00:00:00Z");
        Feed.Episode aNew = episode("a-new", "2025-03-01T00:00:00Z");
        Feed.Episode aPlayed = episode("a-played", "2025-02-01T00:00:00Z");
        Feed.Episode b = episode("b", "2025-02-15T00:00:00Z");
        Feed.Episode unknown = episode("a-unknown", "");
        List<Feed.Episode> input = Arrays.asList(unknown, aNew, b, aPlayed, aOld);
        Map<String, String> owners =
                Map.of(
                        aOld.id,
                        SHOW_A,
                        aNew.id,
                        SHOW_A,
                        aPlayed.id,
                        SHOW_A,
                        unknown.id,
                        SHOW_A,
                        b.id,
                        SHOW_B);
        Set<String> listened = Set.of(aPlayed.id);
        CarBrowseRoute all = CarBrowseRoute.parseEpisodes(CarBrowseRoute.EPISODES);
        CarBrowseRoute show = CarBrowseRoute.parseEpisodes(CarBrowseRoute.show(SHOW_A, 0));
        assertEquals(
                List.of(aOld, b, aNew, unknown),
                all.unplayedEpisodes(input, owners::get, listened::contains));
        assertEquals(
                List.of(aOld, aNew, unknown),
                show.unplayedEpisodes(input, owners::get, listened::contains));
        List<String> allOrder =
                all.unplayedEpisodes(input, owners::get, listened::contains).stream()
                        .map(episode -> episode.id)
                        .collect(java.util.stream.Collectors.toList());
        List<String> showOrder =
                show.unplayedEpisodes(input, owners::get, listened::contains).stream()
                        .map(episode -> episode.id)
                        .collect(java.util.stream.Collectors.toList());
        assertNull(PlaybackOrder.immediateNext(allOrder, aOld.id, owners::get, id -> true));
        assertEquals(
                aNew.id, PlaybackOrder.immediateNext(showOrder, aOld.id, owners::get, id -> true));
        assertNull(
                PlaybackOrder.immediateNext(
                        showOrder, aOld.id, owners::get, id -> !id.equals(aNew.id)));
        assertEquals(List.of(), show.unplayedEpisodes(input, owners::get, id -> true));
        assertEquals(List.of(unknown, aNew, b, aPlayed, aOld), input);
    }

    @Test
    public void rejectsRemovedRoutesAndInvalidOffsets() {
        for (String id :
                new String[] {
                    null,
                    "browse:home",
                    "browse:downloads",
                    "browse:played",
                    "browse:unplayed",
                    "browse:unplayed:newest",
                    "browse:show:private",
                    "browse:episodes:",
                    "browse:episodes:0",
                    "browse:episodes:44",
                    "browse:episodes:-45",
                    "browse:episodes:045",
                    "browse:episodes:100035",
                    "browse:episodes:9999999999999999"
                }) assertNull(id, CarBrowseRoute.parseEpisodes(id));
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
                Collections.emptyList());
    }

    private static final String KEY =
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    @Test
    public void showsHaveOpaqueIdsAndKeepTheirKeyAcrossPages() {
        assertEquals(KEY, CarBrowseRoute.parseShow(CarBrowseRoute.show(KEY, 0)).showKey);
        CarBrowseRoute next = CarBrowseRoute.parseShow(CarBrowseRoute.show(KEY, 45));
        assertEquals(KEY, next.showKey);
        assertEquals(45, next.offset);
        assertNull(CarBrowseRoute.parseShow(CarBrowseRoute.show(KEY, 1)));
        assertNull(
                CarBrowseRoute.parseShow("browse:show:https://example.invalid/feed?token=private"));
        assertNull(CarBrowseRoute.parseShow("browse:show:" + KEY + ":45:90"));
    }

    @Test
    public void podcastPagesHaveBoundedOffsets() {
        assertEquals(0, CarBrowseRoute.podcastsOffset(CarBrowseRoute.PODCASTS));
        assertEquals(42, CarBrowseRoute.podcastsOffset(CarBrowseRoute.podcasts(42)));
        assertEquals(-1, CarBrowseRoute.podcastsOffset(CarBrowseRoute.podcasts(0) + ":-42"));
        assertEquals(-1, CarBrowseRoute.podcastsOffset(CarBrowseRoute.podcasts(10)));
        assertEquals(-1, CarBrowseRoute.podcastsOffset("browse:episodes:42"));
    }
}
