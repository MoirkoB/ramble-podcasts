package app.ramblepodcast.data.abs;

import static org.junit.Assert.*;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;
import java.util.List;

public class OfflineBookTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    private AbsClient.Track track(long offset, long duration, long bytes) {
        return new AbsClient.Track(
                offset, duration, "http://localhost/api/items/book/file/1", bytes, 42);
    }

    @Test
    public void twoTracksAreNotReadyUntilEveryFileAndManifestAreCommitted() throws Exception {
        File dir = folder.newFolder();
        List<AbsClient.Track> tracks = List.of(track(0, 40000, 4), track(40000, 60000, 5));
        Files.write(OfflineBook.trackFile(dir, 0).toPath(), new byte[] {1, 2, 3, 4});
        assertNull(OfflineBook.read(dir));
        try {
            OfflineBook.commit(dir, tracks, new JSONArray());
            fail("missing track");
        } catch (java.io.IOException expected) {
        }
        Files.write(OfflineBook.trackFile(dir, 1).toPath(), new byte[] {5, 6, 7, 8, 9});
        assertNull(OfflineBook.read(dir)); // all bytes present is not a committed book
        JSONArray chapters =
                new JSONArray().put(new JSONObject().put("start", 40).put("title", "Second"));
        OfflineBook.commit(dir, tracks, chapters);
        OfflineBook ready = OfflineBook.read(dir);
        assertNotNull(ready);
        assertEquals(9, ready.bytes);
        assertEquals(2, ready.tracks.size());
        assertTrue(ready.tracks.get(0).url.startsWith("file:"));
        assertEquals(1, AbsClient.trackAt(ready.tracks, 40000));
        assertEquals(15000, 55000 - ready.tracks.get(1).offset);
        assertEquals("Second", ready.chapters.getJSONObject(0).getString("title"));
        assertFalse(
                new String(
                                Files.readAllBytes(new File(dir, "book.json").toPath()),
                                java.nio.charset.StandardCharsets.UTF_8)
                        .contains("http://"));
        Files.write(OfflineBook.trackFile(dir, 1).toPath(), new byte[] {0});
        assertNull(
                OfflineBook.read(dir)); // corrupt/incomplete track is never presented as downloaded
    }

    @Test
    public void singleTrackWithUnknownRemoteSizeUsesVerifiedLocalBytes() throws Exception {
        File dir = folder.newFolder();
        Files.write(OfflineBook.trackFile(dir, 0).toPath(), new byte[] {4, 5, 6});
        OfflineBook.commit(dir, List.of(track(0, 80000, -1)), null);
        OfflineBook ready = OfflineBook.read(dir);
        assertNotNull(ready);
        assertEquals(3, ready.bytes);
        assertEquals(0, ready.chapters.length());
        assertEquals(80000, ready.tracks.get(0).duration);
    }

    @Test
    public void differentRemoteRevisionInvalidatesPlan() throws Exception {
        AbsClient.Track a = new AbsClient.Track(0, 45000, "http://localhost/file/1", 10, 4);
        AbsClient.Track b = new AbsClient.Track(0, 45000, "http://localhost/file/1", 10, 5);
        assertNotEquals(
                OfflineBook.plan(List.of(a)).toString(), OfflineBook.plan(List.of(b)).toString());
    }

    @Test
    public void malformedOffsetsCannotBecomePlayable() throws Exception {
        File dir = folder.newFolder();
        Files.write(OfflineBook.trackFile(dir, 0).toPath(), new byte[] {1});
        Files.write(OfflineBook.trackFile(dir, 1).toPath(), new byte[] {2});
        List<AbsClient.Track> invalid = List.of(track(0, 1000, 1), track(2000, 1000, 1));
        assertThrows(java.io.IOException.class, () -> OfflineBook.commit(dir, invalid, null));
        assertFalse(new File(dir, "book.json").exists());

        // Older versions could write a malformed manifest. Keep rejecting it on read.
        JSONArray bad = new JSONArray();
        for (AbsClient.Track t : invalid)
            bad.put(
                    new JSONObject()
                            .put("offset", t.offset)
                            .put("duration", t.duration)
                            .put("bytes", 1));
        OfflineBook.atomicJson(new File(dir, "book.json"), new JSONObject().put("tracks", bad));
        assertNull(OfflineBook.read(dir));
    }

    @Test
    public void invalidReplacementLeavesCommittedBookIntact() throws Exception {
        File dir = folder.newFolder();
        Files.write(OfflineBook.trackFile(dir, 0).toPath(), new byte[] {1});
        OfflineBook.commit(dir, List.of(track(0, 1000, 1)), null);
        assertThrows(java.io.IOException.class, () -> OfflineBook.commit(dir, List.of(), null));
        assertThrows(
                java.io.IOException.class,
                () -> OfflineBook.commit(dir, List.of(track(0, 0, 1)), null));
        assertEquals(1000, OfflineBook.read(dir).tracks.get(0).duration);
    }
}
