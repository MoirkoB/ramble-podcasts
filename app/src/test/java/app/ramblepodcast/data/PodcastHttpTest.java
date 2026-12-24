package app.ramblepodcast.data;

import static org.junit.Assert.*;

import app.ramblepodcast.BuildConfig;

import org.junit.Test;

public final class PodcastHttpTest {
    @Test
    public void onlyUpgradesTheSchemeOfAnImportedLink() {
        String signed = "https://example.test/Podcast%20A?token=a%2Bb&track=1";
        assertEquals(signed, PodcastHttp.preferHttps(signed));
        assertEquals(signed, PodcastHttp.preferHttps("HTTP" + signed.substring(5)));
        assertFalse(PodcastHttp.isSafe("http://example.test/feed"));
        assertTrue(PodcastHttp.isSafe(signed));
    }

    @Test
    public void keepsCleartextExceptionLimitedToDebugFixtures() {
        for (String host : new String[] {"127.0.0.1", "10.0.2.2"}) {
            String address = "http://" + host + ":19879/feed.xml";
            assertEquals(BuildConfig.DEBUG, PodcastHttp.isSafe(address));
            assertEquals(
                    BuildConfig.DEBUG ? address : "https" + address.substring(4),
                    PodcastHttp.preferHttps(address));
        }
        assertFalse(PodcastHttp.isSafe("http://localhost:19879/feed.xml"));
    }

    @Test
    public void rejectsUserInfoAndNonWebSchemes() {
        for (String url :
                new String[] {
                    "",
                    "relative/path",
                    "file:///audio.mp3",
                    "https://user@example.test/rss",
                    "content://test/episode",
                    "https:invalid"
                }) assertFalse(url, PodcastHttp.isSafe(url));
    }

    @Test
    public void preservesRedirectStatusAllowlist() {
        for (int code = 300; code < 400; code++) {
            boolean follows =
                    code == 301 || code == 302 || code == 303 || code == 307 || code == 308;
            assertEquals("HTTP " + code, follows, PodcastHttp.isRedirect(code));
        }
    }
}
