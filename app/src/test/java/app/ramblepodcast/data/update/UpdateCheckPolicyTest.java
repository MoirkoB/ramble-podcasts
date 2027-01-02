package app.ramblepodcast.data.update;

import static org.junit.Assert.*;

import app.ramblepodcast.data.update.UpdateCheckPolicy.Frequency;

import org.junit.Test;

public class UpdateCheckPolicyTest {
    private static final long HOUR = 60L * 60 * 1000;
    private static final long LAST = 1_800_000_000_000L;

    @Test
    public void preservesDailyDefaultAndRecoversUnknownSetting() {
        assertEquals(Frequency.DAILY, Frequency.fromPreference(null));
        assertEquals(Frequency.DAILY, Frequency.fromPreference("obsolete"));
        for (Frequency frequency : Frequency.values()) {
            assertEquals(frequency, Frequency.fromPreference(frequency.name()));
        }
    }

    @Test
    public void intervalsHaveExactBoundaries() {
        assertEquals(HOUR, Frequency.HOURLY.intervalMillis);
        assertEquals(24 * HOUR, Frequency.DAILY.intervalMillis);
        assertEquals(7 * 24 * HOUR, Frequency.WEEKLY.intervalMillis);
        assertEquals(30 * 24 * HOUR, Frequency.MONTHLY.intervalMillis);
        for (Frequency frequency : Frequency.values()) {
            assertFalse(UpdateCheckPolicy.shouldCheck(false, true, frequency, LAST, LAST));
            assertFalse(
                    UpdateCheckPolicy.shouldCheck(
                            false, true, frequency, LAST, LAST + frequency.intervalMillis - 1));
            assertTrue(
                    UpdateCheckPolicy.shouldCheck(
                            false, true, frequency, LAST, LAST + frequency.intervalMillis));
        }
    }

    @Test
    public void manualChecksBypassDisabledAndInterval() {
        for (Frequency frequency : Frequency.values()) {
            assertTrue(UpdateCheckPolicy.shouldCheck(true, false, frequency, LAST, LAST));
            assertTrue(UpdateCheckPolicy.shouldCheck(true, true, frequency, LAST, LAST));
            assertFalse(
                    UpdateCheckPolicy.shouldCheck(
                            false, false, frequency, LAST, LAST + frequency.intervalMillis));
            assertFalse(UpdateCheckPolicy.shouldCheck(false, false, frequency, 0, LAST));
        }
    }

    @Test
    public void firstCheckAndClockRollbackRemainEligible() {
        assertTrue(UpdateCheckPolicy.shouldCheck(false, true, Frequency.DAILY, 0, LAST));
        assertTrue(UpdateCheckPolicy.shouldCheck(false, true, Frequency.DAILY, LAST, LAST - 1));
        assertFalse(UpdateCheckPolicy.shouldCheck(false, false, Frequency.DAILY, LAST, LAST - 1));
    }

    @Test
    public void changingFrequencyUsesSameLastCheck() {
        long now = LAST + 2 * HOUR;
        assertFalse(UpdateCheckPolicy.shouldCheck(false, true, Frequency.DAILY, LAST, now));
        assertTrue(UpdateCheckPolicy.shouldCheck(false, true, Frequency.HOURLY, LAST, now));
        assertFalse(UpdateCheckPolicy.shouldCheck(false, true, Frequency.MONTHLY, LAST, now));
    }
}
