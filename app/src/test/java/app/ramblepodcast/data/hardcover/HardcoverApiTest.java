package app.ramblepodcast.data.hardcover;

import static org.junit.Assert.*;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;

public class HardcoverApiTest {
    private JSONObject edition(int format, int total) throws Exception {
        return new JSONObject()
                .put("id", 72)
                .put("title", "Edition")
                .put("reading_format_id", format)
                .put("pages", format == 2 ? JSONObject.NULL : total)
                .put("audio_seconds", format == 2 ? total : JSONObject.NULL);
    }

    private JSONObject read(int id, int format, int total, int percent, boolean finished)
            throws Exception {
        boolean audio = format == 2;
        return new JSONObject()
                .put("id", id)
                .put("user_book_id", 9)
                .put("started_at", "2026-12-01")
                .put("finished_at", finished ? "2026-12-20" : JSONObject.NULL)
                .put("paused_at", JSONObject.NULL)
                .put("edition", edition(format, total))
                .put("progress", percent)
                .put(
                        audio ? "progress_seconds" : "progress_pages",
                        HardcoverApi.progressFields(percent, Math.max(1, total), audio)
                                .getLong(audio ? "progress_seconds" : "progress_pages"));
    }

    private JSONObject entry(String title, String author, int format, int total, boolean finished)
            throws Exception {
        JSONObject attribution =
                new JSONObject()
                        .put("author", new JSONObject().put("name", author))
                        .put("contributor_role", new JSONObject().put("name", "Author"));
        JSONObject narrator =
                new JSONObject()
                        .put("author", new JSONObject().put("name", "Narrator Name"))
                        .put("contributor_role", new JSONObject().put("name", "Narrator"));
        JSONObject read = read(15, format, total, finished ? 100 : 40, finished);
        return new JSONObject()
                .put("id", 9)
                .put("user_id", 5)
                .put("status_id", finished ? 3 : 2)
                .put(
                        "book",
                        new JSONObject()
                                .put("id", 44)
                                .put("title", title)
                                .put(
                                        "contributions",
                                        new JSONArray().put(attribution).put(narrator)))
                .put("active_reads", finished ? new JSONArray() : new JSONArray().put(read))
                .put("latest_read", new JSONArray().put(read));
    }

    private JSONObject result(String key, Object content) throws Exception {
        return new JSONObject().put("data", new JSONObject().put(key, content));
    }

    @Test
    public void actualWholeBookProgressFloored() {
        assertEquals(40, HardcoverApi.wholePercent(403, 1000, false));
        assertEquals(99, HardcoverApi.wholePercent(999, 1000, false));
        assertEquals(99, HardcoverApi.wholePercent(1000, 1000, false));
        assertEquals(100, HardcoverApi.wholePercent(990, 1000, true));
        assertEquals(-1, HardcoverApi.wholePercent(500, 0, false));
    }

    @Test
    public void progressConversionMatchesOfficialSdk() throws Exception {
        assertEquals(
                18000, HardcoverApi.progressFields(50, 36000, true).getInt("progress_seconds"));
        JSONObject pages = HardcoverApi.progressFields(15, 476, false);
        assertEquals(72, pages.getInt("progress_pages"));
        assertEquals(15, pages.getInt("progress"));
        assertFalse(pages.has("progress_seconds"));
        assertEquals(49, HardcoverApi.progressFields(99, 50, false).getInt("progress_pages"));
        assertEquals(50, HardcoverApi.progressFields(100, 50, false).getInt("progress_pages"));
        assertEquals(7, HardcoverApi.progressFields(7, 100, false).getInt("progress_pages"));
        assertEquals(0, HardcoverApi.progressFields(0, 100, false).getInt("progress_pages"));
    }

    @Test
    public void refusesInvalidPercentageOrUnknownLength() throws Exception {
        for (int[] pair : new int[][] {{-1, 100}, {101, 100}, {50, 0}}) {
            try {
                HardcoverApi.progressFields(pair[0], pair[1], true);
                fail();
            } catch (IllegalArgumentException expected) {
            }
        }
    }

    @Test
    public void readingFormatIsOnlyRecognizedForPrintAudioAndEbook() throws Exception {
        assertTrue(HardcoverApi.parse(entry("Book", "Author", 1, 300, false)).eligible());
        assertTrue(HardcoverApi.parse(entry("Book", "Author", 2, 36000, false)).audio);
        assertTrue(HardcoverApi.parse(entry("Book", "Author", 4, 300, false)).eligible());
        assertFalse(HardcoverApi.parse(entry("Book", "Author", 3, 300, false)).eligible());
        assertFalse(HardcoverApi.parse(entry("Book", "Author", 2, 0, false)).eligible());
    }

    @Test
    public void exactUniqueTitleAndAuthorOnly() throws Exception {
        HardcoverApi.Read exact =
                HardcoverApi.parse(entry("The Commander", "Author Name", 2, 36000, false));
        assertSame(
                exact,
                HardcoverApi.uniqueMatch(
                        "  the commander ", "AUTHOR NAME", Collections.singletonList(exact)));
        assertNull(
                HardcoverApi.uniqueMatch(
                        "The Commander", "Narrator Name", Collections.singletonList(exact)));
        assertNull(HardcoverApi.uniqueMatch("The Commander", "", Collections.singletonList(exact)));
        assertNull(
                HardcoverApi.uniqueMatch(
                        "The Commander 2", "Author Name", Collections.singletonList(exact)));
        assertNull(
                HardcoverApi.uniqueMatch(
                        "The Commander", "Author Name", Arrays.asList(exact, exact)));
    }

    @Test
    public void finishedOrAmbiguousReadingSessionsNeverEligible() throws Exception {
        HardcoverApi.Read finished = HardcoverApi.parse(entry("Book", "Author", 2, 36000, true));
        assertFalse(finished.eligible());
        assertTrue(finished.finished);
        assertEquals(100, finished.percent);
        JSONObject uncertain = entry("Book", "Author", 2, 36000, false);
        uncertain.getJSONArray("active_reads").put(read(14, 2, 36000, 25, false));
        assertFalse(HardcoverApi.parse(uncertain).eligible());
        assertNull(HardcoverApi.uniqueMatch("Book", "Author", Collections.singletonList(finished)));
    }

    @Test
    public void matchPolicyDoesNotSilentlyMoveAnExistingReadBackward() throws Exception {
        HardcoverApi.Read r = HardcoverApi.parse(entry("Book", "Author", 2, 36000, false));
        assertTrue(HardcoverPolicy.mayAutoLink(r, 40, false));
        assertFalse(HardcoverPolicy.mayAutoLink(r, 39, false));
        assertFalse(HardcoverPolicy.mayAutoLink(r, 41, true));
        assertEquals(
                HardcoverPolicy.Action.ACKNOWLEDGE, HardcoverPolicy.action(r, 9, 15, 40, false));
        assertEquals(HardcoverPolicy.Action.UPDATE, HardcoverPolicy.action(r, 9, 15, 39, false));
        assertEquals(HardcoverPolicy.Action.REMATCH, HardcoverPolicy.action(r, 9, 14, 40, false));
        assertEquals(HardcoverPolicy.Action.REMATCH, HardcoverPolicy.action(r, 8, 15, 40, false));
    }

    @Test
    public void finishedReadIsNeverReopenedByOneWaySync() throws Exception {
        HardcoverApi.Read r = HardcoverApi.parse(entry("Book", "Author", 2, 36000, true));
        assertEquals(
                HardcoverPolicy.Action.ACKNOWLEDGE, HardcoverPolicy.action(r, 9, 15, 100, false));
        assertEquals(HardcoverPolicy.Action.REMATCH, HardcoverPolicy.action(r, 9, 15, 10, false));
        assertEquals(HardcoverPolicy.Action.REMATCH, HardcoverPolicy.action(r, 9, 16, 100, false));
    }

    @Test
    public void lookupVerifiesOwner() throws Exception {
        HardcoverApi api =
                new HardcoverApi(
                        (url, type, token, body) ->
                                result(
                                        "user_books_by_pk",
                                        entry("Book", "Author", 2, 36000, false)));
        assertEquals(15, api.lookup("synthetic-token", 9, 5).readId);
        try {
            api.lookup("synthetic-token", 9, 6);
            fail();
        } catch (HardcoverApi.Failure expected) {
            assertEquals(401, expected.status);
        }
    }

    @Test
    public void mutationWritesOnlyProgressToTheSelectedRead() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        HardcoverApi api =
                new HardcoverApi(
                        (url, type, token, body) -> {
                            calls.incrementAndGet();
                            assertEquals(HardcoverApi.GRAPHQL, url);
                            assertEquals("synthetic-token", token);
                            JSONObject request = new JSONObject(body);
                            assertEquals(HardcoverApi.UPDATE, request.getString("query"));
                            JSONObject variables = request.getJSONObject("variables");
                            assertEquals(15, variables.getInt("id"));
                            JSONObject fields = variables.getJSONObject("read");
                            assertEquals(2, fields.length());
                            assertEquals(40, fields.getInt("progress"));
                            assertEquals(14400, fields.getInt("progress_seconds"));
                            return result(
                                    "update_user_book_read",
                                    new JSONObject()
                                            .put("id", 15)
                                            .put("error", JSONObject.NULL)
                                            .put("user_book_read", read(15, 2, 36000, 40, false)));
                        });
        api.update(
                "synthetic-token",
                HardcoverApi.parse(entry("Book", "Author", 2, 36000, false)),
                40);
        assertEquals(1, calls.get());
    }

    @Test
    public void confirmsReturnedProgressNotJustHttpSuccess() throws Exception {
        HardcoverApi api =
                new HardcoverApi(
                        (url, type, token, body) ->
                                result(
                                        "update_user_book_read",
                                        new JSONObject()
                                                .put("id", 15)
                                                .put("error", JSONObject.NULL)
                                                .put(
                                                        "user_book_read",
                                                        read(15, 2, 36000, 39, false))));
        try {
            api.update(
                    "synthetic-token",
                    HardcoverApi.parse(entry("Book", "Author", 2, 36000, false)),
                    40);
            fail();
        } catch (HardcoverApi.Failure expected) {
            assertEquals(409, expected.status);
        }
    }

    @Test
    public void refusedGraphqlErrorsEvenWithPartialData() throws Exception {
        HardcoverApi api =
                new HardcoverApi(
                        (url, type, token, body) ->
                                result("user_books_by_pk", entry("Book", "Author", 2, 36000, false))
                                        .put(
                                                "errors",
                                                new JSONArray()
                                                        .put(
                                                                new JSONObject()
                                                                        .put(
                                                                                "message",
                                                                                "denied"))));
        try {
            api.lookup("synthetic-token", 9, 5);
            fail();
        } catch (HardcoverApi.Failure expected) {
            assertEquals(400, expected.status);
        }
    }

    @Test
    public void oauthUsesRfc7636ChallengeAndExplicitScopes() throws Exception {
        assertEquals(
                "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
                HardcoverApi.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"));
        String url =
                HardcoverApi.authorizationUrl("public-client", "random-state", "test-verifier");
        assertTrue(url.startsWith(HardcoverApi.AUTHORIZE + "?"));
        assertTrue(url.contains("code_challenge_method=S256"));
        assertTrue(url.contains("redirect_uri=app.ramblepodcast%3A%2Fhardcover%2Foauth"));
        assertTrue(
                url.contains(
                        "scope=read%3Ame%3Acontent+read%3Alibrary+read%3Acatalog%3Adata+write%3Alibrary"));
        assertFalse(url.contains("test-verifier"));
        assertNotEquals(HardcoverApi.randomValue(), HardcoverApi.randomValue());
    }

    @Test
    public void callbackRejectsWrongIssuerStateAndDuplicateParameters() throws Exception {
        String good =
                HardcoverApi.REDIRECT + "?state=valid&iss=https%3A%2F%2Fapi.hardcover.app&code=abc";
        assertEquals("abc", HardcoverApi.callbackCode(good, "valid"));
        for (String invalid :
                Arrays.asList(
                        good + "&state=valid",
                        good.replace("state=valid", "state=invalid"),
                        good.replace("api.hardcover.app", "example.com"),
                        good + "#fragment",
                        good.replace("/hardcover/oauth", "/other"))) {
            try {
                HardcoverApi.callbackCode(invalid, "valid");
                fail(invalid);
            } catch (Exception expected) {
            }
        }
        assertNull(
                HardcoverApi.callbackCode(
                        good.replace("code=abc", "error=access_denied"), "valid"));
    }

    @Test
    public void oldProgressFractionAndShortEditionAreHandled() throws Exception {
        JSONObject old = read(15, 2, 36000, 40, false).put("progress", 0.4);
        assertEquals(40, HardcoverApi.readPercent(old, 36000, true));
        JSONObject shortEdition = read(15, 1, 50, 99, false);
        assertEquals(99, HardcoverApi.readPercent(shortEdition, 50, false));
    }

    @Test
    public void oauthCodeAndRefreshUseOfficialEndpointsNoSecret() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        HardcoverApi api =
                new HardcoverApi(
                        (url, type, token, body) -> {
                            assertEquals(HardcoverApi.TOKEN, url);
                            assertEquals("application/x-www-form-urlencoded", type);
                            assertNull(token);
                            assertFalse(body.contains("client_secret"));
                            assertTrue(body.contains("client_id=public-client"));
                            if (calls.getAndIncrement() == 0) {
                                assertTrue(body.contains("grant_type=authorization_code"));
                                assertTrue(body.contains("code_verifier=verifier"));
                                assertTrue(body.contains("code=code"));
                            } else {
                                assertTrue(body.contains("grant_type=refresh_token"));
                                assertTrue(body.contains("refresh_token=hc_rt_first"));
                            }
                            return new JSONObject()
                                    .put("access_token", "hc_at_second")
                                    .put("refresh_token", "hc_rt_second")
                                    .put("expires_in", 3600);
                        });
        assertEquals(
                "hc_at_second",
                api.exchange("public-client", "code", "verifier").getString("access_token"));
        assertEquals(
                "hc_rt_second",
                api.refresh("public-client", "hc_rt_first").getString("refresh_token"));
        assertEquals(2, calls.get());
    }

    @Test
    public void invalidLocalPercentageCannotStartAnAutomaticMatch() throws Exception {
        HardcoverApi.Read r = HardcoverApi.parse(entry("Book", "Author", 2, 36000, false));
        assertFalse(HardcoverPolicy.mayAutoLink(r, 101, false));
    }

    @Test
    public void aReadFromAnotherLibraryEntryCannotBeMatched() throws Exception {
        JSONObject row = entry("Book", "Author", 2, 36000, false);
        row.getJSONArray("active_reads").getJSONObject(0).put("user_book_id", 99);
        assertFalse(HardcoverApi.parse(row).eligible());
    }

    @Test
    public void initialAutomaticWriteRechecksRemoteProgressButAnEstablishedLinkAllowsSeeks()
            throws Exception {
        HardcoverApi.Read live = HardcoverApi.parse(entry("Book", "Author", 2, 36000, false));
        assertEquals(HardcoverPolicy.Action.REMATCH, HardcoverPolicy.action(live, 9, 15, 39, true));
        assertEquals(
                HardcoverPolicy.Action.ACKNOWLEDGE, HardcoverPolicy.action(live, 9, 15, 40, true));
        assertEquals(HardcoverPolicy.Action.UPDATE, HardcoverPolicy.action(live, 9, 15, 41, true));
        assertEquals(HardcoverPolicy.Action.UPDATE, HardcoverPolicy.action(live, 9, 15, 39, false));
    }
}
