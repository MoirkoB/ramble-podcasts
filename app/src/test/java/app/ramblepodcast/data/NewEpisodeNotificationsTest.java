package app.ramblepodcast.data;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.Arrays;

public final class NewEpisodeNotificationsTest {
    @Test
    public void firstScanAndPreviouslySeenOrOlderEpisodesDoNotAlert() {
        assertFalse(Store.isNewRelease(true, false, 300, 100));
        assertFalse(Store.isNewRelease(false, true, 300, 100));
        assertFalse(Store.isNewRelease(false, false, 90, 100));
        assertTrue(Store.isNewRelease(false, false, 100, 100));
        assertTrue(Store.isNewRelease(false, false, 300, 100));
        assertTrue(Store.isNewRelease(false, false, Long.MIN_VALUE, 100));
    }

    @Test
    public void groupAcrossPodcastsAndPreviousUndismissedScan() {
        NewEpisodeNotifications.Batch batch = new NewEpisodeNotifications.Batch();
        batch.add("Show A", "Episode 1");
        assertEquals(1, batch.count);
        assertEquals("Episode 1", batch.singleTitle);
        assertEquals("Show A", batch.singleShow);
        batch.add("Show B", "Episode 2");
        batch.appendPrevious(3, Arrays.asList("Show C · Episode 3", "Show D · Episode 4"));
        assertEquals(5, batch.count);
        assertEquals(
                Arrays.asList(
                        "Show A · Episode 1",
                        "Show B · Episode 2",
                        "Show C · Episode 3",
                        "Show D · Episode 4"),
                batch.lines);
    }

    @Test
    public void limitPreviewWithoutLosingCountOrRepostingEmptyBatch() {
        NewEpisodeNotifications.Batch batch = new NewEpisodeNotifications.Batch();
        batch.appendPrevious(5, Arrays.asList("Previous"));
        assertEquals(0, batch.count);
        for (int i = 0; i < 10; i++) batch.add(" Podcast\nName ", "Episode " + i);
        batch.appendPrevious(21, Arrays.asList("Previous"));
        assertEquals(31, batch.count);
        assertEquals(6, batch.lines.size());
        assertEquals("Podcast Name · Episode 0", batch.lines.get(0));
    }
}
