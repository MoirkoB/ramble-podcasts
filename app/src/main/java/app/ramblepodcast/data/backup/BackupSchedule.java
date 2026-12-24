package app.ramblepodcast.data.backup;

import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.TimeUnit;

final class BackupSchedule {
    private BackupSchedule() {}

    static long intervalMillis(int days) {
        return days == 1 || days == 7 ? TimeUnit.DAYS.toMillis(days) : 0;
    }

    /** Compare against the exact bytes without retaining another backup in memory. */
    static boolean matches(InputStream input, byte[] expected) throws IOException {
        byte[] chunk = new byte[8192];
        int offset = 0;
        while (offset < expected.length) {
            int read = input.read(chunk, 0, Math.min(chunk.length, expected.length - offset));
            if (read <= 0) return false;
            for (int i = 0; i < read; i++) if (chunk[i] != expected[offset + i]) return false;
            offset += read;
        }
        return input.read() == -1;
    }
}
