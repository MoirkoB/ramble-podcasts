package app.singleshow.podcast;

import static org.junit.Assert.*;

import org.junit.Test;

public final class SubscriptionRulesTest {
    @Test
    public void keepsLegacyIdsButSeparatesTheSameGuidAcrossNewSubscriptions() {
        String id = "same-guid";
        assertEquals(id, Store.episodeId("old", id, true));
        String first = Store.episodeId("first", id, false);
        assertNotEquals(first, Store.episodeId("second", id, false));
        assertEquals(first, Store.episodeId("first", id, false));
        assertTrue(first.matches("[a-zA-Z0-9:_-]{1,100}"));
    }

    @Test
    public void onlyUnknownNewReleasesAreEligibleAfterTheBaseline() {
        assertFalse(Store.shouldAutoDownload(true, false, true, 300, 100));
        assertFalse(Store.shouldAutoDownload(false, true, true, 300, 100));
        assertFalse(Store.shouldAutoDownload(false, false, false, 300, 100));
        assertFalse(Store.shouldAutoDownload(false, false, true, 90, 100));
        assertTrue(Store.shouldAutoDownload(false, false, true, 300, 100));
        assertTrue(Store.shouldAutoDownload(false, false, true, Long.MIN_VALUE, 100));
    }
}
