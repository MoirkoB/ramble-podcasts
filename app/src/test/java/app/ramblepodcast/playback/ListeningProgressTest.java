package app.ramblepodcast.playback;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class ListeningProgressTest {
    @Test
    public void wholeBookTenthsDoNotResetAtChapterBoundaries() {
        assertEquals(359, ListeningProgress.percentageTenths(3590, 10000, false));
        assertEquals(999, ListeningProgress.percentageTenths(99999, 100000, false));
        assertEquals(1000, ListeningProgress.percentageTenths(100000, 100000, false));
        assertEquals(1000, ListeningProgress.percentageTenths(0, 0, true));
        assertEquals(-1, ListeningProgress.percentageTenths(200, 0, false));
        assertEquals(0, ListeningProgress.percentageTenths(-1000, 100000, false));
    }

    @Test
    public void wholeBookPercentageIsClampedAndDoesNotRoundUpToCompletion() {
        assertEquals(37, ListeningProgress.percentage(37_500, 100_000, false));
        assertEquals(99, ListeningProgress.percentage(99_999, 100_000, false));
        assertEquals(100, ListeningProgress.percentage(100_001, 100_000, false));
        assertEquals(100, ListeningProgress.percentage(0, 0, true));
        assertEquals(0, ListeningProgress.percentage(-1, 100_000, false));
        assertEquals(-1, ListeningProgress.percentage(123, 0, false));
    }

    @Test
    public void inProgressRequiresAStartedUnfinishedEpisode() {
        assertFalse(ListeningProgress.inProgress(0, false));
        assertFalse(ListeningProgress.inProgress(-1, false));
        assertTrue(ListeningProgress.inProgress(1200, false));
        assertFalse(ListeningProgress.inProgress(1200, true));
    }

    @Test
    public void tracksPositionAndPlaybackSpeed() {
        assertEquals(.5f, ListeningProgress.fraction(4_000, 10_000, 500, 2f), .00001f);
        assertEquals(.4f, ListeningProgress.fraction(4_000, 10_000, 500, 0f), .00001f);
        assertEquals(.4f, ListeningProgress.fraction(4_000, 10_000, -500, 2f), .00001f);
    }

    @Test
    public void clampsEndsAndUnknownDuration() {
        assertEquals(1f, ListeningProgress.fraction(9_000, 10_000, 1_000, 2f), 0);
        assertEquals(0f, ListeningProgress.fraction(-100, 10_000, 0, 1f), 0);
        assertEquals(0f, ListeningProgress.fraction(5_000, 0, 0, 1f), 0);
    }

    @Test
    public void showsActualTimeRemainingAtTheCurrentSpeed() {
        assertEquals(1_800_000L, ListeningProgress.remainingAtSpeed(3_600_000, 0, 2f));
        assertEquals(3_688_000L, ListeningProgress.remainingAtSpeed(5_453_000, 1_765_000, 1f));
        assertEquals(3_352_727L, ListeningProgress.remainingAtSpeed(5_453_000, 1_765_000, 1.1f));
        assertEquals(1_000L, ListeningProgress.remainingAtSpeed(1_100, 0, 1.1f));
        assertEquals(4_000L, ListeningProgress.remainingAtSpeed(3_000, 1_000, .5f));
        assertEquals(2_000L, ListeningProgress.remainingAtSpeed(3_000, 1_000, Float.NaN));
        assertEquals(0L, ListeningProgress.remainingAtSpeed(1_000, 1_001, 1.25f));
    }
}
