package app.ramblepodcast.ui.player;

import static org.junit.Assert.*;

import app.ramblepodcast.data.Feed;

import org.junit.Test;

import java.util.List;

public final class CommentChaptersTest {
    private static final String VIDEO = "TESTVIDEO_A";
    private static final String COMMENT = "fixture-comment-01";
    private static final String URL = "https://www.youtube.com/watch?v=" + VIDEO + "&lc=" + COMMENT;

    @Test
    public void acceptsOnlyAnOptionalHandleForAuthorMatching() {
        assertEquals("", CommentChapters.normalizeHandle(" "));
        assertEquals("@fixture", CommentChapters.normalizeHandle("fixture"));
        assertEquals("@fixture_name", CommentChapters.normalizeHandle(" @fixture_name "));
        assertNull(CommentChapters.normalizeHandle("https://example.test/fixture"));
        assertNull(CommentChapters.normalizeHandle("display name"));
    }

    @Test
    public void acceptsCommonShareLinkVariants() {
        for (String url :
                new String[] {
                    URL,
                    "youtube.com/watch?lc=" + COMMENT + "&v=" + VIDEO,
                    "https://m.youtube.com/watch?v=" + VIDEO + "&lc=" + COMMENT + "&si=example",
                    "https://youtu.be/" + VIDEO + "?si=example&lc=" + COMMENT
                }) {
            CommentChapters.Link parsed = CommentChapters.parseLink(url);
            assertNotNull(url, parsed);
            assertEquals(URL, parsed.url());
        }
    }

    @Test
    public void doesNotReadVideoOnlyOrThirdPartyLinks() {
        for (String invalid :
                new String[] {
                    "https://youtube.com/watch?v=" + VIDEO,
                    "https://youtube.com/shorts/" + VIDEO,
                    "https://youtube.com.evil.test/watch?v=" + VIDEO + "&lc=" + COMMENT,
                    "https://someone@youtube.com/watch?v=" + VIDEO + "&lc=" + COMMENT,
                    "https://youtube.com/watch?v=" + VIDEO + "&lc=" + COMMENT + "&lc=extra",
                    "http://www.youtube.com/watch?v=" + VIDEO + "&lc=" + COMMENT,
                    "https://youtube.com/watch?v=" + VIDEO + "&lc=some%3Fthing",
                    "https://youtu.be"
                }) assertNull(invalid, CommentChapters.parseLink(invalid));
    }

    @Test
    public void browserNavigationRestrictedToYouTubeAndConsent() {
        assertTrue(CommentChapters.mayNavigate(URL));
        assertTrue(CommentChapters.mayNavigate("https://m.youtube.com/watch?v=" + VIDEO));
        assertTrue(CommentChapters.mayNavigate("https://consent.youtube.com/d"));
        assertFalse(CommentChapters.mayNavigate("https://accounts.google.com/ServiceLogin"));
        assertFalse(
                CommentChapters.mayNavigate(
                        "https://www.youtube.com/redirect?q=https://other.test"));
        assertFalse(CommentChapters.mayNavigate("file:///data/example"));
    }

    @Test
    public void decodesChapterAndSubtopicFormatsWithoutLosingTitles() {
        String comment =
                "Header\n[0:00] Chapters.\r\n"
                        + "   > 1:18 A \"quoted\" title & ετικέτα.\n"
                        + "   > 6:36 Nested detail.\n"
                        + "(1:03:46) - An hour in.\n"
                        + "2:14:06 Outro.\n"
                        + "[15:20](https://youtu.be/"
                        + VIDEO
                        + "?t=920) Markdown title\n"
                        + "A reply without a timestamp.";
        List<Feed.Chapter> chapters = CommentChapters.parse(comment);
        assertEquals(6, chapters.size());
        assertEquals(0, chapters.get(0).startMs);
        assertEquals(78000, chapters.get(1).startMs);
        assertEquals("> A \"quoted\" title & ετικέτα.", chapters.get(1).title);
        assertEquals("> Nested detail.", chapters.get(2).title);
        assertEquals("Markdown title", chapters.get(3).title);
        assertEquals(3826000, chapters.get(4).startMs);
        assertEquals(8046000, chapters.get(5).startMs);
    }

    @Test
    public void rejectsEmptyInvalidAndOversizedInputs() {
        assertThrows(IllegalArgumentException.class, () -> CommentChapters.parse("No timestamps"));
        assertThrows(IllegalArgumentException.class, () -> CommentChapters.parse("1:85 Invalid"));
        assertThrows(
                IllegalArgumentException.class, () -> CommentChapters.parse("x".repeat(48_001)));
    }
}
