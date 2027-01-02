package app.ramblepodcast.data;

import static org.junit.Assert.*;

import org.junit.Test;

public final class FinishedDownloadsTest {
    @Test
    public void onlyExplicitlyFinishedDownloadsAreEligible() {
        assertTrue(FinishedDownloads.eligible(true, true, "rss:finished", null, null));
        assertTrue(FinishedDownloads.eligible(true, true, "abs:finished", null, null));
        assertFalse(FinishedDownloads.eligible(false, true, "rss:finished", null, null));
        assertFalse(FinishedDownloads.eligible(true, false, "abs:unfinished", null, null));
        assertFalse(FinishedDownloads.eligible(true, true, "", null, null));
    }

    @Test
    public void protectsOpenedAndSyncProtectedItemsEvenIfMarkedFinished() {
        assertFalse(FinishedDownloads.eligible(true, true, "abs:book", null, "abs:book"));
        assertFalse(FinishedDownloads.eligible(true, true, "rss:episode", "rss:episode", null));
        assertTrue(FinishedDownloads.eligible(true, true, "abs:other", "rss:episode", "abs:book"));
    }
}
