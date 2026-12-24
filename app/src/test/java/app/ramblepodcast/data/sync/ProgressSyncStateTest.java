package app.ramblepodcast.data.sync;

import static org.junit.Assert.*;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

public final class ProgressSyncStateTest {
    private static final String A = "a".repeat(32), B = "b".repeat(32);
    private static final String EP = "1".repeat(64), OTHER = "2".repeat(64);

    @Test
    public void combinesIndependentEditsAndAllowsNewerRewindOrUnplayed() {
        Map<String, ProgressSyncState.Entry> result = new HashMap<>();
        ProgressSyncState.merge(
                result, Map.of(EP, new ProgressSyncState.Entry(A, 100, 10000, 10000, true)));
        ProgressSyncState.merge(
                result,
                Map.of(
                        EP,
                        new ProgressSyncState.Entry(B, 200, 0, 10000, false),
                        OTHER,
                        new ProgressSyncState.Entry(B, 100, 200, 900, false)));
        assertFalse(result.get(EP).played);
        assertEquals(0, result.get(EP).position);
        assertEquals(200, result.get(OTHER).position);
    }

    @Test
    public void initialImportKeepsExistingProgressAndVersionTiesConverge() {
        assertTrue(
                new ProgressSyncState.Entry(A, 0, 300, 800, false)
                        .newerThan(new ProgressSyncState.Entry(B, 0, 125, 800, false)));
        ProgressSyncState.Entry a = new ProgressSyncState.Entry(A, 100, 500, 800, true);
        ProgressSyncState.Entry b = new ProgressSyncState.Entry(B, 100, 125, 800, false);
        assertTrue(b.newerThan(a));
        assertFalse(a.newerThan(b));
    }

    @Test
    public void formatRoundTripsAndRejectsMismatchedOwnerOrFutureClock() throws Exception {
        byte[] bytes =
                ProgressSyncState.encode(
                        A, Map.of(EP, new ProgressSyncState.Entry(A, 500, 300, 800, true)));
        assertTrue(ProgressSyncState.decode(A, bytes, 100).get(EP).sameProgress(300, 800, true));
        assertThrows(IOException.class, () -> ProgressSyncState.decode(B, bytes, 100));
        assertFalse(new String(bytes, StandardCharsets.UTF_8).contains("http"));
        byte[] future =
                ProgressSyncState.encode(
                        A, Map.of(EP, new ProgressSyncState.Entry(A, 999999999L, 0, 800, false)));
        assertThrows(IOException.class, () -> ProgressSyncState.decode(A, future, 100));
    }
}
