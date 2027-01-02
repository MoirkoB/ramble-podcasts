package app.ramblepodcast.data.abs;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** A book is offline-playable only if all track files and the committed manifest are present. */
public final class OfflineBook {
    private static final int MAX_TRACKS = 10_000;
    private static final int MAX_MANIFEST_BYTES = 8 * 1024 * 1024;

    public final List<AbsClient.Track> tracks;
    public final JSONArray chapters;
    public final long bytes;
    public final File cover;

    private OfflineBook(List<AbsClient.Track> tracks, JSONArray chapters, long bytes, File cover) {
        this.tracks = Collections.unmodifiableList(tracks);
        this.chapters = chapters;
        this.bytes = bytes;
        this.cover = cover;
    }

    public static File trackFile(File directory, int index) {
        return new File(directory, "track-" + index + ".audio");
    }

    public static JSONObject plan(List<AbsClient.Track> tracks) throws Exception {
        JSONArray array = new JSONArray();
        for (AbsClient.Track track : tracks)
            array.put(
                    new JSONObject()
                            .put("offset", track.offset)
                            .put("duration", track.duration)
                            .put("url", track.url)
                            .put("size", track.size)
                            .put("revision", track.revision));
        return new JSONObject().put("tracks", array);
    }

    public static void atomicJson(File file, JSONObject object) throws IOException {
        atomicBytes(file, object.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static void atomicBytes(File file, byte[] bytes) throws IOException {
        File temporary = new File(file.getPath() + ".tmp");
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(temporary)) {
            out.write(bytes);
            out.getFD().sync();
        }
        atomicMove(temporary, file);
    }

    static void atomicMove(File from, File to) throws IOException {
        try {
            Files.move(
                    from.toPath(),
                    to.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
            if (!from.renameTo(to))
                throw new IOException("Couldn’t commit audiobook file.", unsupported);
        }
    }

    private static boolean validTrack(long offset, long duration, long size, long end, long bytes) {
        return offset >= 0
                && Math.abs(offset - end) <= 25
                && duration > 0
                && size > 0
                && Long.MAX_VALUE - bytes >= size
                && Long.MAX_VALUE - offset >= duration;
    }

    public static void commit(File directory, List<AbsClient.Track> tracks, JSONArray chapters)
            throws Exception {
        JSONArray array = new JSONArray();
        if (tracks.isEmpty() || tracks.size() > MAX_TRACKS)
            throw new IOException("Invalid audiobook track count.");
        long end = 0, bytes = 0;
        for (int i = 0; i < tracks.size(); i++) {
            AbsClient.Track t = tracks.get(i);
            File file = trackFile(directory, i);
            long size = file.length();
            if (!file.isFile()
                    || !validTrack(t.offset, t.duration, size, end, bytes)
                    || (t.size > 0 && size != t.size))
                throw new IOException("Incomplete audiobook download.");
            end = t.offset + t.duration;
            bytes += size;
            array.put(
                    new JSONObject()
                            .put("offset", t.offset)
                            .put("duration", t.duration)
                            .put("bytes", size));
        }
        JSONObject manifest =
                new JSONObject()
                        .put("tracks", array)
                        .put("chapters", chapters == null ? new JSONArray() : chapters);
        byte[] encoded = manifest.toString().getBytes(StandardCharsets.UTF_8);
        if (encoded.length > MAX_MANIFEST_BYTES)
            throw new IOException("Audiobook manifest is too large.");
        atomicBytes(new File(directory, "book.json"), encoded);
    }

    public static OfflineBook read(File directory) {
        File manifest = new File(directory, "book.json");
        if (!manifest.isFile() || manifest.length() > MAX_MANIFEST_BYTES) return null;
        try {
            JSONObject data =
                    new JSONObject(
                            new String(
                                    Files.readAllBytes(manifest.toPath()), StandardCharsets.UTF_8));
            JSONArray array = data.getJSONArray("tracks");
            if (array.length() == 0 || array.length() > MAX_TRACKS) return null;
            List<AbsClient.Track> tracks = new ArrayList<>(array.length());
            long bytes = 0, end = 0;
            for (int i = 0; i < array.length(); i++) {
                JSONObject t = array.getJSONObject(i);
                long offset = t.getLong("offset"),
                        duration = t.getLong("duration"),
                        size = t.getLong("bytes");
                File file = trackFile(directory, i);
                if (!validTrack(offset, duration, size, end, bytes)
                        || !file.isFile()
                        || file.length() != size) return null;
                tracks.add(
                        new AbsClient.Track(
                                offset, duration, file.toURI().toASCIIString(), size, 0));
                bytes += size;
                end = offset + duration;
            }
            File artwork = new File(directory, "cover");
            return new OfflineBook(
                    tracks,
                    data.optJSONArray("chapters"),
                    bytes,
                    artwork.isFile() && artwork.length() > 0 ? artwork : null);
        } catch (Exception invalid) {
            return null;
        }
    }
}
