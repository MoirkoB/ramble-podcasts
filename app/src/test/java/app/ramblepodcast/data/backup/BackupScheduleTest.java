package app.ramblepodcast.data.backup;

import static org.junit.Assert.*;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;

public final class BackupScheduleTest {
    @Test
    public void onlyDailyAndWeeklyScheduleWork() {
        assertEquals(0, BackupSchedule.intervalMillis(-1));
        assertEquals(0, BackupSchedule.intervalMillis(0));
        assertEquals(0, BackupSchedule.intervalMillis(2));
        assertEquals(TimeUnit.DAYS.toMillis(1), BackupSchedule.intervalMillis(1));
        assertEquals(TimeUnit.DAYS.toMillis(7), BackupSchedule.intervalMillis(7));
    }

    @Test
    public void checkReadbackRejectsTruncationStaleBytesAndLeftoverData() throws Exception {
        byte[] expected = new byte[9000];
        Arrays.fill(expected, (byte) 42);
        assertTrue(BackupSchedule.matches(new ByteArrayInputStream(expected), expected));
        assertFalse(
                BackupSchedule.matches(
                        new ByteArrayInputStream(Arrays.copyOf(expected, 8999)), expected));
        assertFalse(
                BackupSchedule.matches(
                        new ByteArrayInputStream(Arrays.copyOf(expected, 9001)), expected));
        byte[] stale = expected.clone();
        stale[8500] = 0;
        assertFalse(BackupSchedule.matches(new ByteArrayInputStream(stale), expected));
    }
}
