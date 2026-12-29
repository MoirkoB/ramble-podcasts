package app.ramblepodcast.data.abs;

import static org.junit.Assert.*;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.*;
import java.net.*;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.*;

/** Real private HTTP, authenticated per-file transfer with interruption and range continuation. */
public class AbsTransferFixtureTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void interruptedFileResumesAndUsesPermissionCheckedRoute() throws Exception {
        byte[] source = new byte[2 * 1024 * 1024];
        new Random(42).nextBytes(source);
        AtomicInteger downloads = new AtomicInteger();
        AtomicLong resumedAt = new AtomicLong(-1);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/api/me",
                exchange ->
                        send(exchange, 200, "{\"permissions\":{\"download\":true}}".getBytes()));
        server.createContext(
                "/api/items/book/file/1/download",
                exchange -> {
                    downloads.incrementAndGet();
                    if (!"Bearer token"
                            .equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                        send(exchange, 401, new byte[0]);
                        return;
                    }
                    exchange.getResponseHeaders().set("ETag", "\"test-audio-v1\"");
                    exchange.getResponseHeaders().set("Content-Type", "audio/mpeg");
                    String range = exchange.getRequestHeaders().getFirst("Range");
                    if (range == null) {
                        send(exchange, 200, source);
                    } else {
                        long start =
                                Long.parseLong(
                                        range.substring("bytes=".length(), range.length() - 1));
                        resumedAt.set(start);
                        if (!"\"test-audio-v1\""
                                .equals(exchange.getRequestHeaders().getFirst("If-Range"))) {
                            send(exchange, 400, new byte[0]);
                            return;
                        }
                        exchange.getResponseHeaders()
                                .set(
                                        "Content-Range",
                                        "bytes "
                                                + start
                                                + "-"
                                                + (source.length - 1)
                                                + "/"
                                                + source.length);
                        send(exchange, 206, Arrays.copyOfRange(source, (int) start, source.length));
                    }
                });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            AbsClient client = new AbsClient(base, "token", "", null);
            assertTrue(client.canDownload());
            AbsClient.Track track =
                    new AbsClient.Track(0, 1000, base + "/api/items/book/file/1", source.length, 1);
            File dir = temporary.newFolder(),
                    partial = new File(dir, "track.part"),
                    complete = new File(dir, "track.audio");
            AtomicInteger checks = new AtomicInteger();
            try {
                client.downloadTrack(track, partial, complete, () -> checks.incrementAndGet() <= 3);
                fail("download should be interrupted");
            } catch (InterruptedIOException expected) {
            }
            assertFalse(complete.exists());
            assertTrue(partial.length() > 0);
            assertTrue(partial.length() < source.length);
            long prior = partial.length();
            assertEquals(source.length, client.downloadTrack(track, partial, complete, () -> true));
            assertEquals(prior, resumedAt.get());
            assertEquals(2, downloads.get());
            assertArrayEquals(source, Files.readAllBytes(complete.toPath()));
            assertFalse(partial.exists());
        } finally {
            server.stop(0);
        }
    }

    @Test
    public void wrongLengthAndRedirectNeverBecomeOfflineFiles() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/short", ex -> send(ex, 200, new byte[] {1, 2}));
        server.createContext(
                "/redirect",
                ex -> {
                    ex.getResponseHeaders().set("Location", "http://127.0.0.1:1/leak");
                    send(ex, 302, new byte[0]);
                });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            File dir = temporary.newFolder(),
                    partial = new File(dir, "part"),
                    complete = new File(dir, "complete");
            try {
                AbsTransfer.fetch(
                        new URL(base + "/short"), "token", partial, complete, 10, () -> true);
                fail();
            } catch (IOException expected) {
                assertFalse(complete.exists());
            }
            try {
                AbsTransfer.fetch(
                        new URL(base + "/redirect"), "token", partial, complete, 10, () -> true);
                fail();
            } catch (AbsClient.HttpError expected) {
                assertEquals(302, expected.status);
                assertFalse(complete.exists());
            }
        } finally {
            server.stop(0);
        }
    }

    @Test
    public void overflowingRangeDropsValidatorAndRetriesFromZero() throws Exception {
        byte[] audio = {1, 2, 3, 4};
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/track", ex -> {
            ex.getResponseHeaders().set("Content-Type", "audio/mpeg");
            if (ex.getRequestHeaders().getFirst("Range") != null) {
                ex.getResponseHeaders().set("Content-Range", "bytes 2-3/9999999999999999999999");
                send(ex, 206, new byte[] {3, 4});
            } else {
                send(ex, 200, audio);
            }
        });
        server.start();
        try {
            URL url = new URL("http://127.0.0.1:" + server.getAddress().getPort() + "/track");
            File dir = temporary.newFolder();
            File part = new File(dir, "track.part");
            File validator = new File(dir, "track.part.validator");
            File complete = new File(dir, "track.audio");
            Files.write(part.toPath(), new byte[] {8, 9});
            Files.writeString(validator.toPath(), "\"v1\"");
            assertThrows(IOException.class,
                    () -> AbsTransfer.fetch(url, "token", part, complete, 4, () -> true));
            assertFalse(validator.exists());
            assertFalse(complete.exists());
            assertEquals(2, part.length());
            assertEquals(4, AbsTransfer.fetch(url, "token", part, complete, 4, () -> true));
            assertArrayEquals(audio, Files.readAllBytes(complete.toPath()));
        } finally {
            server.stop(0);
        }
    }

    @Test
    public void mixedCaseErrorPageIsNotPublishedAsAudio() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/error", ex -> {
            ex.getResponseHeaders().set("Content-Type", "Text/HTML; charset=UTF-8");
            send(ex, 200, new byte[] {1, 2, 3});
        });
        server.start();
        try {
            URL url = new URL("http://127.0.0.1:" + server.getAddress().getPort() + "/error");
            File dir = temporary.newFolder();
            File complete = new File(dir, "track.audio");
            assertThrows(IOException.class, () -> AbsTransfer.fetch(
                    url, "token", new File(dir, "track.part"), complete, 3, () -> true));
            assertFalse(complete.exists());
        } finally {
            server.stop(0);
        }
    }

    private static void send(HttpExchange ex, int status, byte[] body) throws IOException {
        ex.sendResponseHeaders(status, body.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(body);
        } catch (IOException cancelled) {
            /* deliberately interrupted HTTP transfer */
        }
    }
}
