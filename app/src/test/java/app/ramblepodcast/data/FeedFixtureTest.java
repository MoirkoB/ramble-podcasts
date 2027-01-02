package app.ramblepodcast.data;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

public final class FeedFixtureTest {
    private static final String BASE = "https://example.test/paid/series.xml?access=private";
    private static final String HEADER =
            "<rss version='2.0' xmlns:i='http://www.itunes.com/dtds/podcast-1.0.dtd'"
                    + " xmlns:p='https://podcastindex.org/namespace/1.0'"
                    + " xmlns:psc='http://podlove.org/simple-chapters'"
                    + " xmlns:content='http://purl.org/rss/1.0/modules/content/'><channel>";
    private static final String FIRST =
            "<item><guid isPermaLink='false'>private-id</guid><title>First &amp;"
                    + " foremost</title><description>short</description><content:encoded><![CDATA[<p>Full"
                    + " notes</p>]]></content:encoded><i:duration>1:09.250</i:duration><i:image"
                    + " href='art/first.jpg'/><enclosure url='audio/first.mp3?access=private&amp;n=4'"
                    + " length='5440000000' type='audio/mpeg'/><p:chapters url='../chapters/first.json'"
                    + " type='application/json+chapters'/><psc:chapters><psc:chapter start='00:15.5'"
                    + " title='First point'/><psc:chapter start='00:00' title='Opening'"
                    + " /></psc:chapters><pubDate>Sat, 19 Dec 2026 15:00:00 GMT</pubDate></item>";
    private static final String SECOND =
            "<item><title>Second</title><enclosure"
                    + " url='https://cdn.example.test/second.mp3'/></item>";
    private static final String FOOTER =
            "<title>Paid show</title><image><url>art/default.png</url></image></channel></rss>";

    @Test
    public void parsesRssAndKeepsSignedLinksAndStableIds() throws Exception {
        Feed f = parse(HEADER + FIRST + FIRST + SECOND + FOOTER);
        check(f.episodes.size() == 2, "duplicates collapsed");
        check(f.title.equals("Paid show"), "show title");
        check(f.artwork.equals("https://example.test/paid/art/default.png"), "show artwork");
        Feed.Episode first = f.episodes.get(0);
        Feed.Episode second = f.episodes.get(1);
        org.junit.Assert.assertEquals(
                "6719257876d75c3f91e3490ee7e702c78facfd7b68401b4974820641961b3ff9", first.id);
        check(
                first.id.equals(
                        parse(HEADER + FIRST.replace("access=private", "access=changed") + FOOTER)
                                .episodes
                                .get(0)
                                .id),
                "GUID identity survives signed URL change");
        check(first.title.equals("First & foremost"), "escaped title");
        check(first.description.equals("<p>Full notes</p>"), "rich description");
        check(
                first.audio.equals("https://example.test/paid/audio/first.mp3?access=private&n=4"),
                "signed link preserved with relative path");
        check(
                first.artwork.equals("https://example.test/paid/art/first.jpg"),
                "episode-specific artwork");
        check(second.artwork.equals(f.artwork), "show fallback artwork");
        check(first.durationMs == 69250, "duration");
        check(
                first.lengthBytes == 5440000000L && second.lengthBytes == -1,
                "length/unknown sentinel");
        check(
                first.chapters.equals("https://example.test/chapters/first.json"),
                "remote chapters path");
        check(
                first.embeddedChapters.get(0).title.equals("Opening")
                        && first.embeddedChapters.get(1).startMs == 15500,
                "inline chapters parsed and sorted");
        check(first.date.startsWith("Sat, 19 Dec"), "date retained");
    }

    @Test
    public void rejectsNonWebMediaAndExternalDtds() throws Exception {
        Feed unsafe =
                parse(HEADER + FIRST.replace("audio/first.mp3", "file:///private.mp3") + FOOTER);
        check(unsafe.episodes.isEmpty(), "non-web media URI refused");
        boolean rejectedDocType = false;
        try {
            parse(
                    "<!DOCTYPE rss SYSTEM 'https://example.test/external'>"
                            + HEADER
                            + FIRST
                            + FOOTER);
        } catch (Exception expected) {
            rejectedDocType = true;
        }
        check(rejectedDocType, "external DTD rejected");
    }

    @Test
    public void parsesExternalJsonAndXmlChapters() throws Exception {
        List<Feed.Chapter> json =
                Feed.parseChapters(
                        bytes(
                                "\uFEFF"
                                        + "{\"version\":\"1.2.0\",\"chapters\":[{\"startTime\":16.125,\"title\":\"Middle\"},"
                                        + "{\"startTime\":0,\"title\":\"Start\",\"img\":\"art/chapter.png\"},"
                                        + "{\"startTime\":3,\"title\":\"Hidden\",\"hidden\":true},"
                                        + "{\"startTime\":-2,\"title\":\"Invalid\"}]}"),
                        "text/plain",
                        BASE);
        check(
                json.size() == 2
                        && json.get(0).title.equals("Start")
                        && json.get(1).startMs == 16125,
                "remote chapter JSON sorts and excludes hidden/invalid entries");
        check(
                json.get(0).artwork.equals("https://example.test/paid/art/chapter.png"),
                "chapter artwork");
        List<Feed.Chapter> xml =
                Feed.parseChapters(
                        bytes(
                                "<chapters xmlns='http://podlove.org/simple-chapters'>"
                                        + "<chapter start='00:03:09.240' title='XML'/></chapters>"),
                        "application/xml",
                        BASE);
        check(xml.size() == 1 && xml.get(0).startMs == 189240, "external Podlove XML");
    }

    @Test
    public void resolvesAtomEnclosuresAgainstXmlBase() throws Exception {
        Feed atom =
                parse(
                        "<feed xmlns='http://www.w3.org/2005/Atom'"
                                + " xml:base='https://example.test/atom/'>"
                                + "<title>Atom</title><entry><id>one</id><title>Entry</title><link"
                                + " rel='enclosure' href='a.mp3' length='1043'"
                                + " type='audio/mpeg'/></entry></feed>");
        check(
                atom.episodes.get(0).audio.equals("https://example.test/atom/a.mp3")
                        && atom.episodes.get(0).lengthBytes == 1043L,
                "Atom and xml:base");
    }

    private static Feed parse(String xml) throws Exception {
        return Feed.parse(bytes(xml), BASE);
    }

    private static ByteArrayInputStream bytes(String s) {
        return new ByteArrayInputStream(s.getBytes(StandardCharsets.UTF_8));
    }

    private static void check(boolean test, String label) {
        if (!test) throw new AssertionError(label);
    }
}
