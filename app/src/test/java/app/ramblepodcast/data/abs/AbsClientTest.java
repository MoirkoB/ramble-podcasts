package app.ramblepodcast.data.abs;

import static org.junit.Assert.*;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class AbsClientTest {
    private static byte[] bytes(JSONObject obj) {
        return obj.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static JSONObject book(String id, double duration) throws Exception {
        return new JSONObject()
                .put("id", id)
                .put(
                        "media",
                        new JSONObject()
                                .put("duration", duration)
                                .put("metadata", new JSONObject().put("title", id)));
    }

    private static JSONObject libraries() throws Exception {
        return new JSONObject()
                .put(
                        "libraries",
                        new JSONArray()
                                .put(
                                        new JSONObject()
                                                .put("mediaType", "podcast")
                                                .put("id", "podcasts"))
                                .put(new JSONObject().put("mediaType", "book").put("id", "books")));
    }

    @Test
    public void setupSupportsHttpAndHttpsButRejectsCredentialsInUrl() throws Exception {
        assertEquals(
                "https://abs.example.test/audiobookshelf",
                AbsClient.server(" https://abs.example.test/audiobookshelf/ "));
        assertEquals("http://server:13378", AbsClient.server("http://server:13378"));
        assertEquals(
                "http://nas.tailnet.ts.net:13378",
                AbsClient.server("http://nas.tailnet.ts.net:13378/"));
        for (String invalid :
                List.of(
                        "https://u:p@abs.example.test",
                        "https://abs.example.test?token=x",
                        "https://abs.example.test/#x",
                        "file:///tmp/x")) {
            try {
                AbsClient.server(invalid);
                fail(invalid);
            } catch (java.io.IOException expected) {
            }
        }
    }

    @Test
    public void privateHttpAllowsLanAndTailscaleButNotPublicInternet() throws Exception {
        for (String ip :
                List.of(
                        "10.2.3.4",
                        "172.20.1.1",
                        "192.168.1.2",
                        "100.64.0.1",
                        "100.127.255.254",
                        "fd7a:115c:a1e0::1",
                        "127.0.0.1",
                        "::1"))
            assertTrue(ip, AbsClient.privateAddress(java.net.InetAddress.getByName(ip)));
        for (String ip : List.of("8.8.8.8", "100.128.0.1", "172.32.0.1", "2001:4860:4860::8888"))
            assertFalse(ip, AbsClient.privateAddress(java.net.InetAddress.getByName(ip)));
        AbsClient client = new AbsClient("http://8.8.8.8", "fake", "", null);
        try {
            client.progress();
            fail("public cleartext must not connect");
        } catch (java.io.IOException expected) {
            assertTrue(expected.getMessage().contains("private LAN"));
        }
    }

    @Test
    public void enumeratesOnlyAudiobookLibrariesAndPages() throws Exception {
        List<String> requests = new ArrayList<>();
        AbsClient client =
                new AbsClient(
                        "https://abs.example.test",
                        "fake",
                        "",
                        null,
                        (base, method, path, body, bearer, refresh, login, limit) -> {
                            assertEquals("fake", bearer);
                            assertEquals("GET", method);
                            requests.add(path);
                            if (path.equals("/api/libraries")) return bytes(libraries());
                            assertTrue(path.startsWith("/api/libraries/books/items?"));
                            JSONArray items = new JSONArray();
                            if (path.contains("page=0")) {
                                for (int i = 0; i < 99; i++) items.put(book("book-" + i, 42 + i));
                                items.put(book("ebook", 0));
                            } else items.put(book("second-page", 9));
                            return bytes(new JSONObject().put("results", items).put("total", 101));
                        });
        JSONArray books = client.books();
        assertEquals(100, books.length());
        assertEquals("second-page", books.getJSONObject(99).getString("id"));
        assertEquals(9000, books.getJSONObject(99).getLong("duration"));
        assertEquals(3, requests.size());
        assertFalse(requests.toString().contains("podcasts/items"));
    }

    @Test
    public void supportsModernPasswordLegacyTokenAndApiKey() throws Exception {
        String base = "https://abs.example.test";
        AbsClient.Credentials modern =
                AbsClient.login(
                        base,
                        "listener",
                        "synthetic-password",
                        "",
                        (host, method, path, body, bearer, refresh, login, limit) -> {
                            assertEquals(base, host);
                            assertEquals("POST", method);
                            assertEquals("/login", path);
                            assertTrue(login);
                            assertEquals("", bearer);
                            assertEquals("listener", body.getString("username"));
                            assertEquals("synthetic-password", body.getString("password"));
                            return bytes(
                                    new JSONObject()
                                            .put(
                                                    "user",
                                                    new JSONObject()
                                                            .put("id", "user1")
                                                            .put("accessToken", "access")
                                                            .put("refreshToken", "refresh")));
                        });
        assertEquals("user1", modern.user);
        assertEquals("access", modern.access);
        assertEquals("refresh", modern.refresh);
        AbsClient.Credentials legacy =
                AbsClient.login(
                        base,
                        "listener",
                        "synthetic-password",
                        "",
                        (host, method, path, body, bearer, refresh, login, limit) ->
                                bytes(
                                        new JSONObject()
                                                .put(
                                                        "user",
                                                        new JSONObject()
                                                                .put("id", "user1")
                                                                .put("token", "legacy")
                                                                .put(
                                                                        "refreshToken",
                                                                        JSONObject.NULL))));
        assertEquals("legacy", legacy.access);
        assertEquals("", legacy.refresh);
        AbsClient.Credentials api =
                AbsClient.login(
                        base,
                        "",
                        "",
                        "api-key",
                        (host, method, path, body, bearer, refresh, login, limit) -> {
                            assertEquals("GET", method);
                            assertEquals("/api/me", path);
                            assertEquals("api-key", bearer);
                            assertNull(body);
                            assertFalse(login);
                            return bytes(new JSONObject().put("id", "user2"));
                        });
        assertEquals("user2", api.user);
        assertEquals("api-key", api.access);
    }

    @Test
    public void completionResetAndMissingProgressHaveExplicitSemantics() throws Exception {
        List<JSONObject> payloads = new ArrayList<>();
        AbsClient client =
                new AbsClient(
                        "https://abs.example.test",
                        "fake",
                        "",
                        null,
                        (host, method, path, body, bearer, refresh, login, limit) -> {
                            if (method.equals("GET")) throw new AbsClient.HttpError(404);
                            payloads.add(body);
                            return new byte[0];
                        });
        assertEquals(0, client.progress("bookA").length());
        client.update("bookA", 120000, 120000, true);
        client.update("bookA", 0, 120000, false);
        assertTrue(payloads.get(0).getBoolean("isFinished"));
        assertEquals(1, payloads.get(0).getDouble("progress"), .001);
        assertFalse(payloads.get(1).getBoolean("isFinished"));
        assertEquals(0, payloads.get(1).getDouble("progress"), .001);
    }

    @Test
    public void tokenRotationAndProgressUpdatesAreAccountScoped() throws Exception {
        List<String> requests = new ArrayList<>();
        List<String> saved = new ArrayList<>();
        AbsClient client =
                new AbsClient(
                        "https://abs.example.test",
                        "old",
                        "refresh",
                        (access, refresh) -> {
                            saved.add(access);
                            saved.add(refresh);
                        },
                        (base, method, path, body, bearer, refresh, login, limit) -> {
                            requests.add(method + " " + path);
                            assertFalse(path.contains("token"));
                            if (path.equals("/auth/refresh")) {
                                assertEquals("refresh", refresh);
                                return bytes(
                                        new JSONObject()
                                                .put(
                                                        "user",
                                                        new JSONObject()
                                                                .put("accessToken", "new")
                                                                .put("refreshToken", "rotated")));
                            }
                            if (bearer.equals("old")) throw new AbsClient.HttpError(401);
                            assertEquals("new", bearer);
                            if (method.equals("PATCH")) {
                                assertEquals(21.5, body.getDouble("currentTime"), .001);
                                assertEquals(120, body.getDouble("duration"), .001);
                                assertFalse(body.getBoolean("isFinished"));
                                assertEquals(21.5 / 120, body.getDouble("progress"), .00001);
                                return new byte[0];
                            }
                            return bytes(
                                    new JSONObject()
                                            .put("currentTime", 18.5)
                                            .put("lastUpdate", 123));
                        });
        assertEquals(18.5, client.progress("bookA").getDouble("currentTime"), .001);
        assertEquals(List.of("new", "rotated"), saved);
        client.update("bookA", 21500, 120000, false);
        assertEquals(
                List.of(
                        "GET /api/me/progress/bookA",
                        "POST /auth/refresh",
                        "GET /api/me/progress/bookA",
                        "PATCH /api/me/progress/bookA"),
                requests);
    }

    @Test
    public void multiFileBookSeekUsesAbsolutePosition() throws Exception {
        AbsClient client =
                new AbsClient("https://abs.example.test/audiobookshelf", "fake", "", null);
        JSONObject media =
                new JSONObject()
                        .put(
                                "tracks",
                                new JSONArray()
                                        .put(
                                                new JSONObject()
                                                        .put("duration", 30.25)
                                                        .put("contentUrl", "/api/items/book/file/2")
                                                        .put("startOffset", 45.5))
                                        .put(
                                                new JSONObject()
                                                        .put("duration", 45.5)
                                                        .put(
                                                                "contentUrl",
                                                                "/s/item/book/Part One.mp3")
                                                        .put("startOffset", 0)));
        List<AbsClient.Track> tracks = client.tracks(media);
        assertEquals(0, AbsClient.trackAt(tracks, 45499));
        assertEquals(1, AbsClient.trackAt(tracks, 45500));
        assertEquals(1000, 46500 - tracks.get(1).offset);
        assertEquals(
                "https://abs.example.test/audiobookshelf/s/item/book/Part%20One.mp3",
                tracks.get(0).url);
        media.getJSONArray("tracks")
                .getJSONObject(1)
                .put("contentUrl", "/s/item/book/Part... #1.mp3");
        assertTrue(client.tracks(media).get(0).url.endsWith("Part...%20%231.mp3"));
        for (String bad :
                List.of(
                        "https://evil.example/track",
                        "//evil.example/track",
                        "/../track",
                        "/%2e%2e/track")) {
            media.getJSONArray("tracks").getJSONObject(1).put("contentUrl", bad);
            try {
                client.tracks(media);
                fail(bad);
            } catch (java.io.IOException expected) {
            }
        }
    }

    @Test
    public void conflictResolutionDoesNotAssumeProgressOnlyMovesForward() {
        assertFalse(AbsProgress.localWins(0, 100, 200));
        assertTrue(AbsProgress.localWins(101, 100, 100)); // unchanged server
        assertTrue(AbsProgress.localWins(300, 100, 200)); // later user seek (including backwards)
        assertFalse(AbsProgress.localWins(200, 100, 300)); // newer server completion or seek
        assertTrue(AbsProgress.localWins(110, 500, 500)); // unchanged server, clock skew
    }
}
