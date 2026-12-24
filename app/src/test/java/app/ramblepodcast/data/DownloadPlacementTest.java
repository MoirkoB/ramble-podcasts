package app.ramblepodcast.data;

import static org.junit.Assert.*;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;

public final class DownloadPlacementTest {
    @Test
    public void copiedBytesMatchOnReadback() throws Exception {
        byte[] source = new byte[300000];
        for (int i = 0; i < source.length; i++) source[i] = (byte) i;
        ByteArrayOutputStream destination = new ByteArrayOutputStream();
        String actual =
                TransferCheck.digest(
                        new ByteArrayInputStream(source), destination, source.length, () -> true);
        String readBack =
                TransferCheck.digest(
                        new ByteArrayInputStream(destination.toByteArray()),
                        null,
                        source.length,
                        () -> true);
        assertEquals(actual, readBack);
        byte[] changed = destination.toByteArray();
        changed[527] ^= 1;
        assertNotEquals(
                actual,
                TransferCheck.digest(
                        new ByteArrayInputStream(changed), null, source.length, () -> true));
    }

    @Test
    public void truncatedOrOversizedOutputIsNotVerified() {
        assertThrows(
                IOException.class,
                () ->
                        TransferCheck.digest(
                                new ByteArrayInputStream(new byte[5]), null, 6, () -> true));
        assertThrows(
                IOException.class,
                () ->
                        TransferCheck.digest(
                                new ByteArrayInputStream(new byte[7]), null, 6, () -> true));
    }

    @Test
    public void cancelledTransferStopsWriting() {
        AtomicInteger checks = new AtomicInteger();
        ByteArrayOutputStream destination = new ByteArrayOutputStream();
        assertThrows(
                IOException.class,
                () ->
                        TransferCheck.digest(
                                new ByteArrayInputStream(new byte[900000]),
                                destination,
                                900000,
                                () -> checks.incrementAndGet() <= 2));
        assertTrue(destination.size() > 0 && destination.size() < 900000);
    }

    @Test
    public void namesAreSafeDistinctAndKeepTheAudioType() {
        Feed.Episode episode =
                new Feed.Episode(
                        "deadbeef01",
                        " ../A/B: Test? ",
                        "",
                        "",
                        "https://example.test/secure/podcast.M4A?secret=value",
                        "",
                        "",
                        0,
                        Collections.emptyList());
        AudioName first = AudioName.forEpisode(episode, "application/octet-stream", episode.id);
        AudioName second = AudioName.forEpisode(episode, "application/octet-stream", episode.id);
        assertTrue(first.title.endsWith(".m4a"));
        assertTrue(first.title.startsWith("A B Test - deadbeef"));
        for (String invalid : new String[] {"/", "\\", "?", "secret", ":"})
            assertFalse(first.title.contains(invalid));
        assertNotEquals(first.title, second.title);
        assertEquals("audio/mp4", first.mime);
    }
}
