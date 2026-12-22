package app.singleshow.podcast;

import static org.junit.Assert.*;

import org.junit.Test;

public final class CarPodcastRouteTest {
    private static final String KEY =
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    @Test
    public void showsHaveOpaqueIdsAndKeepTheirKeyAcrossPages() {
        assertEquals(KEY, CarPodcastRoute.parseShow(CarPodcastRoute.show(KEY, 0)).key);
        CarPodcastRoute next = CarPodcastRoute.parseShow(CarPodcastRoute.show(KEY, 45));
        assertEquals(KEY, next.key);
        assertEquals(45, next.offset);
        assertNull(CarPodcastRoute.parseShow(CarPodcastRoute.show(KEY, 1)));
        assertNull(
                CarPodcastRoute.parseShow(
                        "browse:show:https://example.invalid/feed?token=private"));
        assertNull(CarPodcastRoute.parseShow("browse:show:" + KEY + ":45:90"));
    }

    @Test
    public void podcastPagesHaveBoundedOffsets() {
        assertEquals(0, CarPodcastRoute.podcastsOffset(CarPodcastRoute.PODCASTS));
        assertEquals(42, CarPodcastRoute.podcastsOffset(CarPodcastRoute.podcasts(42)));
        assertEquals(-1, CarPodcastRoute.podcastsOffset(CarPodcastRoute.podcasts(0) + ":-42"));
        assertEquals(-1, CarPodcastRoute.podcastsOffset(CarPodcastRoute.podcasts(10)));
        assertEquals(-1, CarPodcastRoute.podcastsOffset("browse:episodes:42"));
    }
}
