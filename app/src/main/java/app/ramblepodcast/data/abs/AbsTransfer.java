package app.ramblepodcast.data.abs;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Authenticated streaming to a staging file. Only a verified, complete file is published. */
public final class AbsTransfer {
    private static final Pattern RANGE = Pattern.compile("bytes (\\d+)-(\\d+)/(\\d+)");

    private AbsTransfer() {}

    private static final class InvalidResume extends IOException {
        InvalidResume(String message) {
            super(message);
        }
    }

    private static long rangeNumber(Matcher range, int group) throws IOException {
        try {
            return Long.parseLong(range.group(group));
        } catch (NumberFormatException overflow) {
            throw new InvalidResume("Invalid audiobook resume range.");
        }
    }

    public static long fetch(
            URL url, String bearer, File part, File complete, long expected, BooleanSupplier active)
            throws IOException {
        if (complete.isFile()
                && complete.length() > 0
                && (expected <= 0 || complete.length() == expected)) return complete.length();
        if (complete.exists() && !complete.delete())
            throw new IOException("Cannot replace incomplete file.");
        File validatorFile = new File(part.getPath() + ".validator");
        String validator = "";
        if (part.isFile()
                && part.length() > 0
                && validatorFile.isFile()
                && validatorFile.length() <= 1024) {
            validator =
                    new String(Files.readAllBytes(validatorFile.toPath()), StandardCharsets.UTF_8);
            if (validator.contains("\r") || validator.contains("\n")) validator = "";
        }
        long start = validator.isEmpty() ? 0 : part.length();
        if (expected > 0 && start >= expected) start = 0;
        if (!active.getAsBoolean()) throw new InterruptedIOException("Download paused.");
        HttpURLConnection conn =
                (HttpURLConnection)
                        ("http".equalsIgnoreCase(url.getProtocol())
                                ? url.openConnection(Proxy.NO_PROXY)
                                : url.openConnection());
        conn.setInstanceFollowRedirects(false);
        conn.setConnectTimeout(12000);
        conn.setReadTimeout(15000);
        conn.setUseCaches(false);
        conn.setRequestProperty("Authorization", "Bearer " + bearer);
        conn.setRequestProperty("Accept-Encoding", "identity");
        if (start > 0) {
            conn.setRequestProperty("Range", "bytes=" + start + "-");
            conn.setRequestProperty("If-Range", validator);
        }
        try {
            int code = conn.getResponseCode();
            if (code == 416 && start > 0) {
                Files.deleteIfExists(validatorFile.toPath());
                Files.deleteIfExists(part.toPath());
            }
            if (code != 200 && code != 206) throw new AbsClient.HttpError(code);
            String type = conn.getContentType();
            if (type != null) type = type.toLowerCase(java.util.Locale.ROOT);
            if (type != null
                    && (type.startsWith("text/") || type.contains("json") || type.contains("zip")))
                throw new IOException("Server did not return audiobook audio.");
            long reported = conn.getContentLengthLong(), total;
            if (code == 206) {
                String range = conn.getHeaderField("Content-Range");
                Matcher m = RANGE.matcher(range == null ? "" : range);
                if (start == 0 || !m.matches() || rangeNumber(m, 1) != start)
                    throw new InvalidResume("Invalid audiobook resume range.");
                total = rangeNumber(m, 3);
                long end = rangeNumber(m, 2);
                if (end != total - 1
                        || total <= start
                        || (reported >= 0 && reported != total - start))
                    throw new InvalidResume("Incomplete audiobook range.");
                String returned = selectedValidator(conn);
                if (!returned.isEmpty() && !returned.equals(validator))
                    throw new InvalidResume("Audiobook file changed during resume.");
            } else {
                start = 0;
                total = reported >= 0 ? reported : expected;
            }
            if (total <= 0 || (expected > 0 && total != expected))
                throw new InvalidResume("Audiobook length differs from server metadata.");
            // If the server chose a full response, discard the previous bytes before
            // persisting the new validator. A process death cannot pair stale bytes with it.
            if (start == 0) Files.deleteIfExists(part.toPath());
            String nextValidator = selectedValidator(conn);
            if (!nextValidator.isEmpty()) {
                Files.write(validatorFile.toPath(), nextValidator.getBytes(StandardCharsets.UTF_8));
            } else if (start == 0) {
                Files.deleteIfExists(validatorFile.toPath());
            }
            long count = start;
            try (InputStream in = conn.getInputStream();
                    FileOutputStream file = new FileOutputStream(part, start > 0);
                    BufferedOutputStream out = new BufferedOutputStream(file, 256 * 1024)) {
                byte[] buffer = new byte[256 * 1024];
                for (int n; (n = in.read(buffer)) != -1; ) {
                    if (!active.getAsBoolean())
                        throw new InterruptedIOException("Download paused.");
                    if (n > total - count)
                        throw new InvalidResume("Audiobook response exceeded expected length.");
                    out.write(buffer, 0, n);
                    count += n;
                }
                out.flush();
                file.getFD().sync();
            }
            // EOF and byte count are definitive; a job stopping just now must not force a
            // complete multi-gigabyte file to be downloaded again. The owner guards commit.
            if (count != total || part.length() != total)
                throw new IOException("Audiobook transfer was incomplete.");
            OfflineBook.atomicMove(part, complete);
            Files.deleteIfExists(validatorFile.toPath());
            return total;
        } catch (InvalidResume failure) {
            // Keep the staging bytes until a valid full response arrives, but never
            // retry the rejected range. Transient network errors keep their validator.
            Files.deleteIfExists(validatorFile.toPath());
            throw failure;
        } finally {
            conn.disconnect();
        }
    }

    private static String selectedValidator(HttpURLConnection conn) {
        String tag = conn.getHeaderField("ETag");
        if (tag != null && !tag.startsWith("W/") && tag.length() <= 512) return tag;
        String modified = conn.getHeaderField("Last-Modified");
        return modified != null && modified.length() <= 512 ? modified : "";
    }
}
