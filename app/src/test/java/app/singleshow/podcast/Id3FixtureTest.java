package app.singleshow.podcast;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

public final class Id3FixtureTest {
    @Test
    public void readsAndSortsBothId3Versions() throws Exception {
        for (int version : new int[] {3, 4}) {
            String title = "Λεπτομέρειες ".repeat(20);
            byte[] data =
                    tag(
                            version,
                            concat(chapter(version, 20123, title), chapter(version, 0, "Opening")));
            List<Feed.Chapter> list = Id3Chapters.parse(new ByteArrayInputStream(data));
            verify(list.size() == 2, "chapter count v" + version);
            verify(
                    list.get(0).startMs == 0 && list.get(0).title.equals("Opening"),
                    "order v" + version);
            verify(
                    list.get(1).startMs == 20123 && list.get(1).title.equals(title.trim()),
                    "title v" + version);
            verify(
                    Id3Chapters.parse(
                                    new ByteArrayInputStream(Arrays.copyOf(data, data.length - 1)))
                            .isEmpty(),
                    "truncation v" + version);
        }
    }

    @Test
    public void handlesExtendedHeadersAndRejectsOversizeTags() throws Exception {
        byte[] raw = tag(4, chapter(4, 0, "Works after extended header"));
        byte[] ex =
                tag(
                        4,
                        concat(
                                new byte[] {0, 0, 0, 6, 1, 0},
                                Arrays.copyOfRange(raw, 10, raw.length)));
        ex[5] = 0x40;
        verify(Id3Chapters.parse(new ByteArrayInputStream(ex)).size() == 1, "extended header");
        byte[] oversized =
                concat(new byte[] {'I', 'D', '3', 4, 0, 0}, size(3000000, true), new byte[] {44});
        ByteArrayInputStream input = new ByteArrayInputStream(oversized);
        verify(Id3Chapters.parse(input).isEmpty() && input.available() == 1, "large tags not read");
    }

    private static byte[] chapter(int v, int start, String t) {
        byte[] text =
                v == 3 ? t.getBytes(StandardCharsets.UTF_16) : t.getBytes(StandardCharsets.UTF_8);
        byte[] title = frame(v, "TIT2", concat(new byte[] {v == 3 ? (byte) 1 : (byte) 3}, text));
        byte[] info = concat(new byte[] {'c', 0}, size(start, false), new byte[12], title);
        return frame(v, "CHAP", info);
    }

    private static byte[] frame(int v, String name, byte[] payload) {
        return concat(
                name.getBytes(StandardCharsets.US_ASCII),
                size(payload.length, v == 4),
                new byte[2],
                payload);
    }

    private static byte[] tag(int v, byte[] body) {
        return concat(new byte[] {'I', 'D', '3', (byte) v, 0, 0}, size(body.length, true), body);
    }

    private static byte[] size(int n, boolean synch) {
        return synch
                ? new byte[] {
                    (byte) (n >> 21 & 127),
                    (byte) (n >> 14 & 127),
                    (byte) (n >> 7 & 127),
                    (byte) (n & 127)
                }
                : new byte[] {(byte) (n >> 24), (byte) (n >> 16), (byte) (n >> 8), (byte) n};
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) out.writeBytes(part);
        return out.toByteArray();
    }

    private static void verify(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
}
