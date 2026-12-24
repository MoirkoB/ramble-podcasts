package app.ramblepodcast.data.backup;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;
import org.xmlpull.v1.XmlSerializer;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reads and writes subscription lists only; never fetches URLs in an OPML document. */
public final class OpmlCodec {
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final int MAX_FEEDS = 2000;
    private static final int MAX_DEPTH = 64;
    private static final int MAX_URL = 8192;
    private static final int MAX_TITLE = 4096;

    public static final class Entry {
        public final String url;
        public final String title;

        public Entry(String url, String title) {
            this.url = url;
            this.title = title;
        }
    }

    private OpmlCodec() {}

    public static List<Entry> read(InputStream input) throws IOException {
        byte[] source = boundedRead(input);
        Map<String, Entry> feeds = new LinkedHashMap<>();
        boolean seenRoot = false, seenBody = false, inBody = false, closedRoot = false;
        try {
            XmlPullParserFactory factory = XmlPullParserFactory.newInstance();
            factory.setNamespaceAware(true);
            XmlPullParser xml = factory.newPullParser();
            if (xml.getFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL))
                xml.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false);
            xml.setInput(new ByteArrayInputStream(source), null);
            for (int event; (event = xml.nextToken()) != XmlPullParser.END_DOCUMENT; ) {
                if (event == XmlPullParser.DOCDECL)
                    throw new IOException("Document types aren't allowed in OPML.");
                if (event == XmlPullParser.END_TAG && xml.getDepth() == 1) closedRoot = true;
                if (event == XmlPullParser.END_TAG && inBody && xml.getDepth() == 2) inBody = false;
                if (event != XmlPullParser.START_TAG) continue;
                int depth = xml.getDepth();
                if (depth > MAX_DEPTH) throw new IOException("OPML folders are nested too deeply.");
                if (depth == 1) {
                    if (seenRoot || !"opml".equals(xml.getName()))
                        throw new IOException("This file is not an OPML subscription list.");
                    seenRoot = true;
                } else if (depth == 2 && "body".equals(xml.getName())) {
                    if (seenBody) throw new IOException("The OPML file has multiple bodies.");
                    seenBody = true;
                    inBody = true;
                } else if (depth > 2 && inBody && "outline".equals(xml.getName())) {
                    String url = attr(xml, "xmlUrl").trim();
                    if (url.isEmpty() || feeds.containsKey(url)) continue;
                    if (feeds.size() == MAX_FEEDS)
                        throw new IOException("The OPML file lists too many feeds.");
                    if (url.length() > MAX_URL)
                        throw new IOException("A feed URL in this OPML is too long.");
                    String title = attr(xml, "title").trim();
                    if (title.isEmpty()) title = attr(xml, "text").trim();
                    if (title.length() > MAX_TITLE) {
                        int cut = MAX_TITLE;
                        if (Character.isHighSurrogate(title.charAt(cut - 1))) cut--;
                        title = title.substring(0, cut);
                    }
                    feeds.put(url, new Entry(url, title));
                }
            }
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("This file is not a readable OPML subscription list.");
        }
        if (!seenRoot || !closedRoot || !seenBody || inBody)
            throw new IOException("This file is not an OPML subscription list.");
        return Collections.unmodifiableList(new ArrayList<>(feeds.values()));
    }

    public static byte[] write(List<Entry> entries) throws IOException {
        if (entries.size() > MAX_FEEDS)
            throw new IOException("There are too many feeds to export.");
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try {
            XmlSerializer xml = XmlPullParserFactory.newInstance().newSerializer();
            xml.setOutput(output, StandardCharsets.UTF_8.name());
            xml.startDocument(StandardCharsets.UTF_8.name(), true);
            xml.startTag("", "opml").attribute("", "version", "2.0");
            xml.startTag("", "head")
                    .startTag("", "title")
                    .text("Ramble podcasts")
                    .endTag("", "title")
                    .endTag("", "head");
            xml.startTag("", "body");
            for (Entry entry : entries) {
                String url = entry.url == null ? "" : entry.url.trim();
                String title = entry.title == null ? "" : entry.title.trim();
                if (url.isEmpty() || url.length() > MAX_URL || !xmlSafe(url))
                    throw new IOException("A feed URL can't be exported.");
                if (title.isEmpty()) title = "Podcast";
                if (title.length() > MAX_TITLE || !xmlSafe(title))
                    throw new IOException("A podcast title can't be exported.");
                xml.startTag("", "outline")
                        .attribute("", "type", "rss")
                        .attribute("", "text", title)
                        .attribute("", "title", title)
                        .attribute("", "xmlUrl", url)
                        .endTag("", "outline");
                xml.flush();
                if (output.size() > MAX_BYTES - 64)
                    throw new IOException("The OPML export is too large.");
            }
            xml.endTag("", "body").endTag("", "opml");
            xml.endDocument();
            return output.toByteArray();
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("Couldn’t write the OPML subscriptions.");
        }
    }

    private static String attr(XmlPullParser xml, String name) {
        for (int i = 0; i < xml.getAttributeCount(); i++) {
            if (xml.getAttributeNamespace(i).isEmpty()
                    && name.equalsIgnoreCase(xml.getAttributeName(i)))
                return xml.getAttributeValue(i);
        }
        return "";
    }

    private static byte[] boundedRead(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        while (true) {
            int read = input.read(chunk, 0, Math.min(chunk.length, MAX_BYTES - output.size() + 1));
            if (read < 0) break;
            if (read == 0) {
                int one = input.read();
                if (one < 0) break;
                chunk[0] = (byte) one;
                read = 1;
            }
            if (read > MAX_BYTES - output.size())
                throw new IOException("The OPML file is too large.");
            output.write(chunk, 0, read);
        }
        return output.toByteArray();
    }

    private static boolean xmlSafe(String value) {
        for (int i = 0; i < value.length(); ) {
            int cp = value.codePointAt(i);
            if (!(cp == 9
                    || cp == 10
                    || cp == 13
                    || cp >= 0x20 && cp <= 0xd7ff
                    || cp >= 0xe000 && cp <= 0xfffd
                    || cp >= 0x10000 && cp <= 0x10ffff)) return false;
            i += Character.charCount(cp);
        }
        return true;
    }
}
