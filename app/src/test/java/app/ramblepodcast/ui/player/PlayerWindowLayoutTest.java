package app.ramblepodcast.ui.player;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class PlayerWindowLayoutTest {
    @Test
    public void wideTallWindowsHaveSeparatePlayerAndNotes() {
        assertTrue(PlayerWindowLayout.useDualPane(674, 720));
        assertTrue(PlayerWindowLayout.useDualPane(720, 674));
        assertTrue(PlayerWindowLayout.useDualPane(600, 400));
    }

    @Test
    public void shortNarrowWindowsUseCompactPlayback() {
        assertTrue(PlayerWindowLayout.useCompactPlayer(360, 312));
        assertTrue(PlayerWindowLayout.useCompactPlayer(384, 399));
        assertTrue(PlayerWindowLayout.useCompactPlayer(820, 240));
        assertFalse(PlayerWindowLayout.useCompactPlayer(384, 400));
        assertFalse(PlayerWindowLayout.useCompactPlayer(480, 340));
        assertFalse(PlayerWindowLayout.useCompactPlayer(674, 720));
    }

    @Test
    public void thumbCoverOnlyAppliesToSmallSquareWindowsAndFitsFullArtwork() {
        assertTrue(PlayerWindowLayout.useCoverSplit(360, 344));
        assertTrue(PlayerWindowLayout.useCoverSplit(320, 280));
        assertFalse(PlayerWindowLayout.useCoverSplit(360, 850));
        assertFalse(PlayerWindowLayout.useCoverSplit(720, 780));
        assertFalse(PlayerWindowLayout.useCoverSplit(800, 240));
        assertEquals(120f, PlayerWindowLayout.coverArtSize(360, 120), .001f);
        assertEquals(70f, PlayerWindowLayout.coverArtSize(320, 70), .001f);
        assertEquals(129.6f, PlayerWindowLayout.coverArtSize(360, 200), .001f);
        assertEquals(0f, PlayerWindowLayout.coverArtSize(360, -1), 0f);
    }

    @Test
    public void narrowOrShortWindowsKeepTheSlidingSheet() {
        assertFalse(PlayerWindowLayout.useDualPane(384, 870));
        assertFalse(PlayerWindowLayout.useDualPane(870, 384));
        assertFalse(PlayerWindowLayout.useDualPane(599, 800));
    }
}
