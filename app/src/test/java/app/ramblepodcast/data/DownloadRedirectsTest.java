package app.ramblepodcast.data;

import static org.junit.Assert.*;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

public final class DownloadRedirectsTest {
    private ServerSocket server;
    private String base;
    private final List<String> requests = new ArrayList<>();
    private Predicate<String> allowed;

    @Before
    public void start() throws Exception {
        server = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"));
        base = "http://127.0.0.1:" + server.getLocalPort();
        allowed = url -> url.startsWith(base + "/");
        Thread fixture =
                new Thread(
                        () -> {
                            while (!server.isClosed()) {
                                try (Socket client = server.accept()) {
                                    client.setSoTimeout(2000);
                                    BufferedReader in =
                                            new BufferedReader(
                                                    new InputStreamReader(
                                                            client.getInputStream(),
                                                            java.nio.charset.StandardCharsets
                                                                    .US_ASCII));
                                    String request = in.readLine();
                                    if (request == null) continue;
                                    String path = request.split(" ")[1];
                                    String range = null;
                                    for (String line;
                                            (line = in.readLine()) != null && !line.isEmpty(); ) {
                                        if (line.regionMatches(true, 0, "Range: ", 0, 7))
                                            range = line.substring(7);
                                    }
                                    synchronized (requests) {
                                        requests.add(path + " " + range);
                                    }
                                    String status;
                                    String location = "";
                                    switch (path) {
                                        case "/loop":
                                            status = "302 Found";
                                            location = "/loop";
                                            break;
                                        case "/unsafe":
                                            status = "302 Found";
                                            location = "http://outside.invalid/audio";
                                            break;
                                        case "/unavailable":
                                            status = "403 Forbidden";
                                            break;
                                        default:
                                            int hop = Integer.parseInt(path.substring(1));
                                            status =
                                                    hop >= 7
                                                            ? "206 Partial Content"
                                                            : hop == 1
                                                                    ? "308 Permanent Redirect"
                                                                    : "302 Found";
                                            if (hop < 7) location = "/" + (hop + 1);
                                    }
                                    String response =
                                            "HTTP/1.1 "
                                                    + status
                                                    + "\r\n"
                                                    + (location.isEmpty()
                                                            ? ""
                                                            : "Location: " + location + "\r\n")
                                                    + "Content-Length: 0\r\n"
                                                    + "Connection: close\r\n\r\n";
                                    client.getOutputStream()
                                            .write(
                                                    response.getBytes(
                                                            java.nio.charset.StandardCharsets
                                                                    .US_ASCII));
                                } catch (IOException ignored) {
                                    /* Closed by tear-down or by a disconnected test client. */
                                }
                            }
                        },
                        "redirect-test-fixture");
        fixture.setDaemon(true);
        fixture.start();
    }

    @After
    public void stop() throws IOException {
        if (server != null) server.close();
    }

    @Test
    public void advancesFiveHopsAndLetsAndroidFinishWithoutProbingTheAudio() throws Exception {
        String checkpoint =
                DownloadRedirects.advance(base + "/0", "Ramble test", allowed, () -> true);
        assertEquals(base + "/5", checkpoint);
        synchronized (requests) {
            assertEquals(
                    List.of(
                            "/0 bytes=0-0",
                            "/1 bytes=0-0",
                            "/2 bytes=0-0",
                            "/3 bytes=0-0",
                            "/4 bytes=0-0"),
                    requests);
        }
        HttpURLConnectionFixture fixture = HttpURLConnectionFixture.follow(checkpoint);
        assertEquals(206, fixture.code);
        assertEquals(base + "/7", fixture.lastUrl);
    }

    @Test
    public void treatsEarlyAudioResponseAsTerminal() throws Exception {
        assertEquals(
                base + "/7", DownloadRedirects.advance(base + "/6", "Test", allowed, () -> true));
    }

    @Test
    public void rejectsLoopsAndForbiddenDestinations() {
        assertThrows(
                IOException.class,
                () -> DownloadRedirects.advance(base + "/loop", "Test", allowed, () -> true));
        assertThrows(
                IOException.class,
                () -> DownloadRedirects.advance(base + "/unsafe", "Test", allowed, () -> true));
    }

    @Test
    public void honorsCancellationAndHttpErrors() {
        assertThrows(
                IOException.class,
                () -> DownloadRedirects.advance(base + "/0", "Test", allowed, () -> false));
        synchronized (requests) {
            assertTrue(requests.isEmpty());
        }
        assertThrows(
                IOException.class,
                () ->
                        DownloadRedirects.advance(
                                base + "/unavailable", "Test", allowed, () -> true));
    }

    private static final class HttpURLConnectionFixture {
        final int code;
        final String lastUrl;

        private HttpURLConnectionFixture(int code, String lastUrl) {
            this.code = code;
            this.lastUrl = lastUrl;
        }

        static HttpURLConnectionFixture follow(String url) throws IOException {
            java.net.HttpURLConnection c =
                    (java.net.HttpURLConnection) new URL(url).openConnection();
            c.setInstanceFollowRedirects(true);
            try {
                return new HttpURLConnectionFixture(
                        c.getResponseCode(), c.getURL().toExternalForm());
            } finally {
                c.disconnect();
            }
        }
    }
}
