package app.singleshow.podcast;

import static org.junit.Assert.*;

import org.junit.Test;

public final class CarEpisodeRouteTest {
    @Test
    public void unplayedUsesOldestFirstAndKeepsSortAcrossPages() {
        CarEpisodeRoute first = CarEpisodeRoute.parse("browse:unplayed");
        assertFalse(first.newestFirst);
        assertEquals(0, first.offset);
        assertEquals("unplayed-oldest", first.scope());
        assertEquals("browse:unplayed:oldest:45", first.nextPage());
        CarEpisodeRoute legacy = CarEpisodeRoute.parse("browse:unplayed:45");
        assertEquals(first.scope(), legacy.scope());
        assertEquals("browse:unplayed:oldest:90", legacy.nextPage());
        CarEpisodeRoute reversed = CarEpisodeRoute.parse("browse:unplayed:newest");
        assertTrue(reversed.newestFirst);
        assertEquals("unplayed-newest", reversed.scope());
        assertEquals("browse:unplayed:newest:45", reversed.nextPage());
        assertEquals(reversed.scope(), CarEpisodeRoute.parse(reversed.nextPage()).scope());
    }

    @Test
    public void eachSectionKeepsItsOwnPlaybackOrder() {
        String key = "a".repeat(64);
        for (String[] pair :
                new String[][] {
                    {"browse:episodes", "all"}, {"browse:played", "played"},
                    {"browse:downloads", "downloads"}, {"browse:show:" + key, "show:" + key}
                }) {
            CarEpisodeRoute page = CarEpisodeRoute.parse(pair[0]);
            assertEquals(pair[1], page.scope());
            assertEquals(pair[0] + ":45", page.nextPage());
            CarEpisodeRoute next = CarEpisodeRoute.parse(page.nextPage());
            assertEquals(45, next.offset);
            assertEquals(page.scope(), next.scope());
            assertEquals(page.showKey, next.showKey);
        }
    }

    @Test
    public void rejectsUnknownRoutesAndInvalidOffsets() {
        for (String id :
                new String[] {
                    null,
                    "browse:home",
                    "browse:show:private",
                    "browse:episodes:",
                    "browse:played:0",
                    "browse:unplayed:oldest:44",
                    "browse:unplayed:newest:-45",
                    "browse:downloads:newest:45",
                    "browse:unplayed:unknown:45",
                    "browse:episodes:100035",
                    "browse:played:9999999999999999"
                }) assertNull(id, CarEpisodeRoute.parse(id));
    }
}
