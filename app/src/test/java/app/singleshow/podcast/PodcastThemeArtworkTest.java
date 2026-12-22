package app.singleshow.podcast;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.List;

public final class PodcastThemeArtworkTest {
    private static Store.Subscription show(String key, String artwork, boolean active) {
        return new Store.Subscription(key, key, key, artwork, active);
    }

    @Test
    public void combinedFeedUsesBrandButChosenShowUsesItsCover() {
        List<Store.Subscription> shows =
                List.of(show("one", "cover-a", true), show("two", "cover-b", true));
        assertEquals("", PodcastThemeArtwork.choose(shows, null));
        assertEquals("cover-b", PodcastThemeArtwork.choose(shows, "two"));
        assertEquals("cover-a", PodcastThemeArtwork.choose(shows, "one"));
    }

    @Test
    public void oneActiveShowKeepsItsColorsAndDisabledShowsNeverSupplyArtwork() {
        List<Store.Subscription> shows =
                List.of(show("one", "cover-a", false), show("two", "cover-b", true));
        assertEquals("cover-b", PodcastThemeArtwork.choose(shows, null));
        assertEquals("cover-b", PodcastThemeArtwork.choose(shows, "one"));
        assertEquals("", PodcastThemeArtwork.choose(List.of(show("one", "cover-a", false)), "one"));
    }
}
