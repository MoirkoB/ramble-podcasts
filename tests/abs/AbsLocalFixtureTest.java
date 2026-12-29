package app.ramblepodcast.data.abs;

import static org.junit.Assert.*;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import org.json.JSONObject;
import org.junit.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Exercises real HTTP requests to a synthetic, in-process private ABS server. The Android PATCH
 * body/response contract is separately tested by AbsClientTest.
 */
public class AbsLocalFixtureTest {
    @Test
    public void actualLocalHttpLoginBrowseResumeAndCover() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicInteger authorized = new AtomicInteger();
        server.createContext(
                "/audiobookshelf",
                request -> {
                    try {
                        String path =
                                request.getRequestURI()
                                        .getPath()
                                        .substring("/audiobookshelf".length());
                        if (path.equals("/login")) {
                            JSONObject body =
                                    new JSONObject(
                                            new String(
                                                    request.getRequestBody().readAllBytes(),
                                                    StandardCharsets.UTF_8));
                            if (!"listener".equals(body.optString("username"))
                                    || !"test-pass".equals(body.optString("password"))
                                    || !"true"
                                            .equals(
                                                    request.getRequestHeaders()
                                                            .getFirst("x-return-tokens"))) {
                                send(request, 401, "{}");
                                return;
                            }
                            send(
                                    request,
                                    200,
                                    "{\"user\":{\"id\":\"listener1\",\"accessToken\":\"demo-token\",\"refreshToken\":\"demo-refresh\"}}");
                            return;
                        }
                        if (!"Bearer demo-token"
                                .equals(request.getRequestHeaders().getFirst("Authorization"))) {
                            send(request, 401, "{}");
                            return;
                        }
                        authorized.incrementAndGet();
                        switch (path) {
                            case "/api/libraries":
                                send(
                                        request,
                                        200,
                                        "{\"libraries\":[{\"id\":\"fiction\",\"mediaType\":\"book\"}]}");
                                break;
                            case "/api/libraries/fiction/items":
                                send(
                                        request,
                                        200,
                                        "{\"total\":2,\"results\":[{\"id\":\"short\",\"media\":{\"duration\":90,\"metadata\":{\"title\":\"Short"
                                            + " book\"}}},{\"id\":\"ebook\",\"media\":{\"duration\":0,\"metadata\":{\"title\":\"Ebook"
                                            + " only\"}}}]}");
                                break;
                            case "/api/me":
                                send(
                                        request,
                                        200,
                                        "{\"id\":\"listener1\",\"mediaProgress\":[{\"libraryItemId\":\"short\",\"currentTime\":12.5,\"isFinished\":false}]}");
                                break;
                            case "/api/me/progress/short":
                                send(
                                        request,
                                        200,
                                        "{\"currentTime\":12.5,\"duration\":90,\"lastUpdate\":12500,\"isFinished\":false}");
                                break;
                            case "/api/items/short":
                                send(
                                        request,
                                        200,
                                        "{\"media\":{\"tracks\":[{\"contentUrl\":\"/api/items/short/file/1\",\"startOffset\":0,\"duration\":45},{\"contentUrl\":\"/api/items/short/file/2\",\"startOffset\":45,\"duration\":45}],\"chapters\":[]}}");
                                break;
                            case "/api/items/short/cover":
                                send(request, 200, "synthetic-cover");
                                break;
                            case "/api/items/redirect/cover":
                                request.getResponseHeaders()
                                        .set("Location", "http://127.0.0.1:1/other-origin");
                                send(request, 302, "");
                                break;
                            default:
                                send(request, 404, "{}");
                        }
                    } catch (Exception exception) {
                        send(request, 500, "{}");
                    }
                });
        server.start();
        try {
            String base =
                    AbsClient.server(
                            "http://localhost:"
                                    + server.getAddress().getPort()
                                    + "/audiobookshelf");
            AbsClient.Credentials credentials = AbsClient.login(base, "listener", "test-pass", "");
            assertEquals("listener1", credentials.user);
            AbsClient client = new AbsClient(base, credentials.access, credentials.refresh, null);
            assertEquals(1, client.books().length());
            assertEquals("short", client.books().getJSONObject(0).getString("id"));
            assertEquals(
                    12500, AbsClient.millis(client.progress("short").getDouble("currentTime")));
            assertEquals(1, client.progress().length());
            assertEquals(1, AbsClient.trackAt(client.tracks(client.detail("short")), 46500));
            assertEquals(
                    "synthetic-cover", new String(client.cover("short"), StandardCharsets.UTF_8));
            try {
                client.cover("redirect");
                fail("must not follow a credentialed redirect");
            } catch (AbsClient.HttpError expected) {
                assertEquals(302, expected.status);
            }
            assertEquals(9, authorized.get());
        } finally {
            server.stop(0);
        }
    }

    private static void send(HttpExchange request, int code, String body)
            throws java.io.IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        request.sendResponseHeaders(code, bytes.length);
        try (java.io.OutputStream out = request.getResponseBody()) {
            out.write(bytes);
        }
    }
}
