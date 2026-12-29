package app.ramblepodcast.data;

import static org.junit.Assert.*;

import org.junit.Test;

public final class DownloadProgressTest {
    @Test
    public void byteProgressIsAccurateAcrossLargeAndMultiFileDownloads() {
        assertEquals(0f, DownloadProgress.fraction(0, 100), 0f);
        assertEquals(.25f, DownloadProgress.fraction(1024, 4096), 0f);
        assertEquals(.5f, DownloadProgress.fraction(4_000_000_000L, 8_000_000_000L), 0f);
        assertEquals(1f, DownloadProgress.fraction(100, 100), 0f);
        assertEquals(1f, DownloadProgress.fraction(101, 100), 0f);
    }

    @Test
    public void missingSizesStayIndeterminate() {
        assertNull(DownloadProgress.fraction(-1, 100));
        assertNull(DownloadProgress.fraction(5, 0));
        assertNull(DownloadProgress.fraction(5, -1));
    }
}
