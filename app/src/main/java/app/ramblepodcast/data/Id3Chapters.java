package app.ramblepodcast.data;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** Extracts ordinary CHAP/TIT2 metadata from a bounded ID3v2.3/2.4 prefix, not audio bytes. */
public final class Id3Chapters {
    static final int PREFIX_LIMIT = 2 * 1024 * 1024;
    private static final int HEADER = 10;
    private static final int MAX_CHAPTERS = 4096;

    private Id3Chapters() {}

    public static List<Feed.Chapter> parse(InputStream input) throws IOException {
        byte[] header = new byte[HEADER];
        if (!readFully(input, header) || header[0] != 'I' || header[1] != 'D' || header[2] != '3')
            return Collections.emptyList();
        int version = header[3] & 255;
        if (version != 3 && version != 4) return Collections.emptyList();
        int size = synchsafe(header, 6);
        if (size <= 0 || size > PREFIX_LIMIT - HEADER) return Collections.emptyList();
        byte[] tag = new byte[size];
        if (!readFully(input, tag)) return Collections.emptyList();

        boolean globalUnsync = (header[5] & 0x80) != 0;
        if (globalUnsync && version == 3) tag = deunsync(tag, 0, tag.length);
        int start = 0;
        if ((header[5] & 0x40) != 0) {
            if (tag.length < 4) return Collections.emptyList();
            long extended = version == 4 ? synchsafe(tag, 0) : uint32(tag, 0) + 4;
            if (extended < 6 || extended > tag.length) return Collections.emptyList();
            start = (int) extended;
        }

        List<Feed.Chapter> result = new ArrayList<>();
        for (int p = start; p <= tag.length - HEADER; ) {
            if (!validFrameName(tag, p)) break;
            long length = version == 4 ? synchsafe(tag, p + 4) : uint32(tag, p + 4);
            int payload = p + HEADER;
            if (length < 0 || length > tag.length - payload) break;
            int end = payload + (int) length;
            if (length >= 17 && named(tag, p, "CHAP")) {
                int flags = tag[p + 9] & 255;
                if (version == 3 && (flags & 0xe0) == 0) {
                    add(result, tag, payload, end, false, false, version);
                } else if (version == 4 && (flags & 0x4c) == 0) {
                    // When a frame advertises a data length indicator it precedes the payload.
                    int offset = (flags & 1) == 0 ? 0 : 4;
                    if (payload + offset < end) {
                        add(
                                result,
                                tag,
                                payload + offset,
                                end,
                                globalUnsync || (flags & 2) != 0,
                                (flags & 1) != 0,
                                version);
                    }
                }
                if (result.size() >= MAX_CHAPTERS) break;
            }
            p = end;
        }
        result.sort(Comparator.comparingLong(c -> c.startMs));
        return Collections.unmodifiableList(result);
    }

    private static void add(
            List<Feed.Chapter> out,
            byte[] bytes,
            int start,
            int end,
            boolean unsync,
            boolean lengthIndicator,
            int version) {
        if (lengthIndicator && synchsafe(bytes, start - 4) < 0) return;
        if (unsync) {
            bytes = deunsync(bytes, start, end);
            start = 0;
            end = bytes.length;
        }
        int idEnd = start;
        while (idEnd < end && bytes[idEnd] != 0) idEnd++;
        if (idEnd > end - 17) return;
        long ms = uint32(bytes, idEnd + 1);
        if (ms == 0xffffffffL) return;
        String title = chapterTitle(bytes, idEnd + 17, end, version, unsync);
        if (title.isEmpty()) title = "Chapter " + (out.size() + 1);
        out.add(new Feed.Chapter(ms, title));
    }

    private static String chapterTitle(
            byte[] bytes, int start, int end, int version, boolean alreadyUnsynced) {
        for (int p = start; p <= end - HEADER; ) {
            if (!validFrameName(bytes, p)) break;
            long length = version == 4 ? synchsafe(bytes, p + 4) : uint32(bytes, p + 4);
            int content = p + HEADER;
            if (length < 0 || length > end - content) break;
            int subEnd = content + (int) length;
            if (length > 1 && named(bytes, p, "TIT2")) {
                int flags = bytes[p + 9] & 255;
                if (version == 3 && (flags & 0xe0) == 0) return decode(bytes, content, subEnd);
                if (version == 4 && (flags & 0x4c) == 0) {
                    if ((flags & 1) != 0) {
                        if (length <= 4 || synchsafe(bytes, content) < 0) return "";
                        content += 4;
                    }
                    if (!alreadyUnsynced && (flags & 2) != 0) {
                        byte[] decoded = deunsync(bytes, content, subEnd);
                        return decode(decoded, 0, decoded.length);
                    }
                    return decode(bytes, content, subEnd);
                }
            }
            p = subEnd;
        }
        return "";
    }

    private static String decode(byte[] bytes, int start, int end) {
        if (end <= start + 1) return "";
        Charset cs;
        switch (bytes[start]) {
            case 0:
                cs = StandardCharsets.ISO_8859_1;
                break;
            case 1:
                cs = StandardCharsets.UTF_16;
                break;
            case 2:
                cs = StandardCharsets.UTF_16BE;
                break;
            case 3:
                cs = StandardCharsets.UTF_8;
                break;
            default:
                return "";
        }
        String text = new String(bytes, start + 1, end - start - 1, cs);
        int zero = text.indexOf('\0');
        return (zero < 0 ? text : text.substring(0, zero)).trim();
    }

    private static byte[] deunsync(byte[] input, int start, int end) {
        byte[] output = new byte[end - start];
        int n = 0;
        for (int i = start; i < end; i++) {
            byte value = input[i];
            output[n++] = value;
            if ((value & 255) == 255 && i + 1 < end && input[i + 1] == 0) i++;
        }
        return n == output.length ? output : Arrays.copyOf(output, n);
    }

    private static boolean named(byte[] input, int p, String name) {
        return input[p] == name.charAt(0)
                && input[p + 1] == name.charAt(1)
                && input[p + 2] == name.charAt(2)
                && input[p + 3] == name.charAt(3);
    }

    private static boolean validFrameName(byte[] bytes, int p) {
        for (int i = 0; i < 4; i++) {
            byte b = bytes[p + i];
            if (!(b >= 'A' && b <= 'Z') && !(b >= '0' && b <= '9')) return false;
        }
        return true;
    }

    private static int synchsafe(byte[] bytes, int p) {
        if ((bytes[p] | bytes[p + 1] | bytes[p + 2] | bytes[p + 3]) < 0) return -1;
        return (bytes[p] << 21) | (bytes[p + 1] << 14) | (bytes[p + 2] << 7) | bytes[p + 3];
    }

    private static long uint32(byte[] bytes, int p) {
        return (bytes[p] & 255L) << 24
                | (bytes[p + 1] & 255L) << 16
                | (bytes[p + 2] & 255L) << 8
                | (bytes[p + 3] & 255L);
    }

    private static boolean readFully(InputStream input, byte[] target) throws IOException {
        int p = 0;
        while (p < target.length) {
            int n = input.read(target, p, target.length - p);
            if (n < 0) return false;
            if (n == 0) {
                int one = input.read();
                if (one < 0) return false;
                target[p++] = (byte) one;
            } else p += n;
        }
        return true;
    }
}
