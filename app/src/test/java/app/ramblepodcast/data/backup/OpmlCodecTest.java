package app.ramblepodcast.data.backup;

import static org.junit.Assert.*;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

public final class OpmlCodecTest {
    @Test
    public void nestedFeedsDeduplicateAndSkipFolders() throws Exception {
        List<OpmlCodec.Entry> feeds =
                read(
                        "<opml version='2.0'><head/><body><outline text='Folder'><outline"
                                + " text='First &amp; second'"
                                + " xmlUrl='https://x.test/rss?a=1&amp;b=2'/><outline"
                                + " xmlUrl='https://x.test/rss?a=1&amp;b=2' title='Duplicate'/><outline"
                                + " xmlurl='https://y.test/feed' title='Title'"
                                + " text='Other'/></outline><outline text='No feed here'"
                                + " htmlUrl='https://z.test'/></body></opml>");
        assertEquals(2, feeds.size());
        assertEquals("https://x.test/rss?a=1&b=2", feeds.get(0).url);
        assertEquals("First & second", feeds.get(0).title);
        assertEquals("Title", feeds.get(1).title);
    }

    @Test
    public void exportRoundTripsUnicodeAndPrivateUrlEscaping() throws Exception {
        OpmlCodec.Entry entry =
                new OpmlCodec.Entry(
                        "https://x.test/rss?token=a%2Bb&n=5", "Επεισόδια \"&\" <news> 📻");
        byte[] export = OpmlCodec.write(Arrays.asList(entry));
        String text = new String(export, StandardCharsets.UTF_8);
        assertTrue(text.contains("xmlUrl="));
        assertTrue(text.contains("&amp;"));
        List<OpmlCodec.Entry> imported = OpmlCodec.read(new ByteArrayInputStream(export));
        assertEquals(entry.url, imported.get(0).url);
        assertEquals(entry.title, imported.get(0).title);
    }

    @Test
    public void nonOpmlMalformedAndDtdRejected() {
        assertThrows(IOException.class, () -> read("<html/>"));
        assertThrows(IOException.class, () -> read("<opml><body>"));
        assertThrows(
                IOException.class,
                () ->
                        read(
                                "<!DOCTYPE opml [<!ENTITY file SYSTEM 'file:///denied'>]>"
                                        + "<opml><body><outline xmlUrl='&file;'/></body></opml>"));
    }

    @Test
    public void limitsInputCountAndNesting() {
        assertThrows(
                IOException.class,
                () -> OpmlCodec.read(new ByteArrayInputStream(new byte[2 * 1024 * 1024 + 1])));
        StringBuilder many = new StringBuilder("<opml><body>");
        for (int i = 0; i < 2001; i++)
            many.append("<outline xmlUrl='https://x.test/").append(i).append("'/>");
        assertThrows(IOException.class, () -> read(many.append("</body></opml>").toString()));
        assertThrows(
                IOException.class,
                () ->
                        read(
                                "<opml><body>"
                                        + "<outline>".repeat(70)
                                        + "</outline>".repeat(70)
                                        + "</body></opml>"));
    }

    private static List<OpmlCodec.Entry> read(String xml) throws IOException {
        return OpmlCodec.read(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }
}
