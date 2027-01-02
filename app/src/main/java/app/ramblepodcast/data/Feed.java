package app.ramblepodcast.data;

import org.json.JSONArray;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;

import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Local, bounded parsing for an RSS feed with audio enclosures and optional chapter metadata. */
public final class Feed {
    private static final Pattern IMAGE_WIDTH = Pattern.compile("(\\S+?)\\s+(\\d{1,7})w\\s*(?:,|$)");
    private static final Pattern INTEGER_PART = Pattern.compile("[0-9]+");
    private static final Pattern SECOND_PART = Pattern.compile("[0-9]+(?:\\.[0-9]+)?");
    private static final long FEED_LIMIT = 24 * 1024 * 1024;
    private static final long CHAPTER_LIMIT = 4 * 1024 * 1024;
    private static final String ATOM = "http://www.w3.org/2005/Atom";
    private static final String ITUNES = "http://www.itunes.com/dtds/podcast-1.0.dtd";
    private static final String MEDIA = "http://search.yahoo.com/mrss/";
    private static final String PSC = "http://podlove.org/simple-chapters";
    private static final String CONTENT = "http://purl.org/rss/1.0/modules/content/";
    public final String title;
    public final String artwork;
    public final List<Episode> episodes;

    public Feed(String title, String artwork, List<Episode> episodes) {
        this.title = title;
        this.artwork = artwork;
        this.episodes = immutable(episodes);
    }

    public static final class Episode {
        public final String id, title, description, artwork, audio, chapters, date, author;
        public final String seriesName, seriesSequence;
        public final long durationMs, lengthBytes;
        public final List<Chapter> embeddedChapters;
        public final List<String> artworkUrls;
        final String originalId;

        public Episode(
                String id,
                String title,
                String description,
                String artwork,
                String audio,
                String chapters,
                String date,
                long durationMs,
                List<Chapter> embeddedChapters) {
            this(
                    id,
                    title,
                    description,
                    artwork,
                    audio,
                    chapters,
                    date,
                    durationMs,
                    -1,
                    embeddedChapters);
        }

        public Episode(
                String id,
                String title,
                String description,
                String artwork,
                String audio,
                String chapters,
                String date,
                long durationMs,
                long lengthBytes,
                List<Chapter> embeddedChapters) {
            this(
                    id,
                    title,
                    description,
                    artwork,
                    audio,
                    chapters,
                    date,
                    durationMs,
                    lengthBytes,
                    embeddedChapters,
                    artwork == null || artwork.isEmpty()
                            ? Collections.emptyList()
                            : Collections.singletonList(artwork));
        }

        public Episode(
                String id,
                String title,
                String description,
                String artwork,
                String audio,
                String chapters,
                String date,
                long durationMs,
                long lengthBytes,
                List<Chapter> embeddedChapters,
                List<String> artworkUrls) {
            this(
                    id,
                    title,
                    description,
                    artwork,
                    audio,
                    chapters,
                    date,
                    durationMs,
                    lengthBytes,
                    embeddedChapters,
                    artworkUrls,
                    id);
        }

        Episode(
                String id,
                String title,
                String description,
                String artwork,
                String audio,
                String chapters,
                String date,
                long durationMs,
                long lengthBytes,
                List<Chapter> embeddedChapters,
                List<String> artworkUrls,
                String originalId) {
            this(
                    id,
                    title,
                    description,
                    artwork,
                    audio,
                    chapters,
                    date,
                    durationMs,
                    lengthBytes,
                    embeddedChapters,
                    artworkUrls,
                    originalId,
                    "");
        }

        Episode(
                String id,
                String title,
                String description,
                String artwork,
                String audio,
                String chapters,
                String date,
                long durationMs,
                long lengthBytes,
                List<Chapter> embeddedChapters,
                List<String> artworkUrls,
                String originalId,
                String author) {
            this(
                    id,
                    title,
                    description,
                    artwork,
                    audio,
                    chapters,
                    date,
                    durationMs,
                    lengthBytes,
                    embeddedChapters,
                    artworkUrls,
                    originalId,
                    author,
                    "",
                    "");
        }

        public Episode(
                String id,
                String title,
                String description,
                String artwork,
                String audio,
                String chapters,
                String date,
                long durationMs,
                long lengthBytes,
                List<Chapter> embeddedChapters,
                List<String> artworkUrls,
                String originalId,
                String author,
                String seriesName,
                String seriesSequence) {
            this.seriesName = seriesName == null ? "" : seriesName.trim();
            this.seriesSequence = seriesSequence == null ? "" : seriesSequence.trim();
            this.author = author;
            this.artworkUrls = immutable(artworkUrls);
            this.id = id;
            this.originalId = originalId;
            this.title = title;
            this.description = description;
            this.artwork = artwork;
            this.audio = audio;
            this.chapters = chapters;
            this.date = date;
            this.durationMs = durationMs;
            this.lengthBytes = lengthBytes;
            this.embeddedChapters = immutable(embeddedChapters);
        }
    }

    public static final class Chapter {
        public final long startMs;
        public final String title, artwork, url;

        public Chapter(long startMs, String title) {
            this(startMs, title, "", "");
        }

        public Chapter(long startMs, String title, String artwork, String url) {
            this.startMs = startMs;
            this.title = title;
            this.artwork = artwork;
            this.url = url;
        }
    }

    public static Feed parse(InputStream input, String baseUrl) throws Exception {
        XmlPullParser x = xml(input, FEED_LIMIT);
        int e;
        do {
            e = next(x);
        } while (e != XmlPullParser.START_TAG && e != XmlPullParser.END_DOCUMENT);
        if (e == XmlPullParser.END_DOCUMENT) throw new IOException("Empty podcast feed");
        String base = withBase(baseUrl, x);
        if (name(x, ATOM, "feed")) {
            Feed feed = parseShow(x, base, true);
            while (next(x) != XmlPullParser.END_DOCUMENT) {
                /* Validate the rest. */
            }
            return feed;
        }
        if (!name(x, "", "rss")) throw new IOException("Expected an RSS or Atom podcast feed");
        int rootDepth = x.getDepth();
        Feed show = null;
        while ((e = next(x)) != XmlPullParser.END_DOCUMENT) {
            if (e == XmlPullParser.START_TAG
                    && x.getDepth() == rootDepth + 1
                    && name(x, "", "channel")
                    && show == null) {
                show = parseShow(x, withBase(base, x), false);
            }
        }
        if (show == null) throw new IOException("Podcast channel is missing");
        return show;
    }

    private static Feed parseShow(XmlPullParser x, String base, boolean atom) throws Exception {
        String title = "", itunesArt = "", otherArt = "";
        List<Draft> drafts = new ArrayList<>();
        int depth = x.getDepth();
        while (next(x) != XmlPullParser.END_DOCUMENT && !end(x, depth)) {
            if (!child(x, depth)) continue;
            String b = withBase(base, x);
            String ns = atom ? ATOM : "";
            if (name(x, ns, "title")) {
                title = first(title, body(x));
            } else if (isItunes(x, "image")) {
                itunesArt = first(itunesArt, imageAttributes(x, b), resolve(b, body(x)));
            } else if (!atom && name(x, "", "image")) {
                otherArt = first(otherArt, imageAttributes(x, b), rssImage(x, b));
            } else if ("images".equals(x.getName()) && podcastNamespace(x.getNamespace())) {
                otherArt = first(otherArt, srcset(b, attr(x, "srcset")), imageAttributes(x, b));
            } else if (name(x, MEDIA, "thumbnail")) {
                otherArt = first(otherArt, imageAttributes(x, b));
            } else if (atom && (name(x, ATOM, "logo") || name(x, ATOM, "icon"))) {
                otherArt = first(otherArt, resolve(b, body(x)));
            } else if (name(x, ns, atom ? "entry" : "item")) {
                if (drafts.size() >= 15000) throw new IOException("Podcast has too many episodes");
                Draft d = parseEpisode(x, b, atom);
                if (!d.audio.isEmpty()) drafts.add(d);
            }
        }
        String art = first(itunesArt, otherArt);
        Map<String, Episode> unique = new LinkedHashMap<>();
        for (Draft d : drafts) {
            String id = stableId(d.guid, d.audio);
            if (!unique.containsKey(id)) {
                unique.put(
                        id,
                        new Episode(
                                id,
                                first(d.title, "Untitled episode"),
                                first(d.content, d.description, d.summary),
                                first(d.itunesArt, d.art, art),
                                d.audio,
                                d.chapters,
                                first(d.date, d.updated),
                                d.durationMs,
                                d.length,
                                orderedChapters(d.inline),
                                distinctArt(d.itunesArt, d.art, art)));
            }
        }
        return new Feed(first(title, "Podcast"), art, new ArrayList<>(unique.values()));
    }

    private static String rssImage(XmlPullParser x, String base) throws Exception {
        int depth = x.getDepth();
        String result = "";
        StringBuilder text = new StringBuilder();
        int e;
        while ((e = next(x)) != XmlPullParser.END_DOCUMENT && !end(x, depth)) {
            if (child(x, depth) && name(x, "", "url")) {
                String b = withBase(base, x);
                result = first(result, resolve(b, body(x)));
            } else if ((e == XmlPullParser.TEXT || e == XmlPullParser.CDSECT)
                    && x.getDepth() == depth
                    && x.getText() != null
                    && text.length() < 16000) text.append(x.getText());
        }
        return first(result, resolve(base, text.toString()));
    }

    private static final class Draft {
        String guid = "", title = "", description = "", summary = "", content = "";
        String itunesArt = "", art = "", audio = "", chapters = "", date = "", updated = "";
        long durationMs = -1, length = -1;
        int audioRank;
        final List<Chapter> inline = new ArrayList<>();

        void enclosure(String url, String type, String medium, String byteLength, int priority) {
            if (url.isEmpty()) return;
            String mime = type.toLowerCase(Locale.ROOT);
            if ((!medium.isEmpty() && !"audio".equalsIgnoreCase(medium))
                    || (mime.startsWith("image/") || mime.startsWith("video/"))) return;
            boolean typedAudio =
                    mime.startsWith("audio/")
                            || mime.startsWith("application/ogg")
                            || "audio".equalsIgnoreCase(medium);
            final int rank = priority + (typedAudio ? 10 : 0);
            if (rank > audioRank) {
                audioRank = rank;
                audio = url;
                length = positiveLong(byteLength);
            }
        }
    }

    private static Draft parseEpisode(XmlPullParser x, String base, boolean atom) throws Exception {
        Draft d = new Draft();
        String ns = atom ? ATOM : "";
        int depth = x.getDepth();
        while (next(x) != XmlPullParser.END_DOCUMENT && !end(x, depth)) {
            if (!child(x, depth)) continue;
            String b = withBase(base, x);
            if (name(x, ns, "title")) {
                d.title = first(d.title, body(x));
            } else if (name(x, ns, atom ? "id" : "guid")) {
                d.guid = first(d.guid, body(x));
            } else if (name(x, ns, "description")) {
                d.description = first(d.description, notesBody(x, b));
            } else if (name(x, CONTENT, "encoded") || (atom && name(x, ATOM, "content"))) {
                d.content = first(d.content, notesBody(x, b));
            } else if (isItunes(x, "summary") || (atom && name(x, ATOM, "summary"))) {
                d.summary = first(d.summary, notesBody(x, b));
            } else if (name(x, ns, atom ? "published" : "pubDate")) {
                d.date = first(d.date, body(x));
            } else if (atom && name(x, ATOM, "updated")) {
                d.updated = first(d.updated, body(x));
            } else if (isItunes(x, "duration")) {
                d.durationMs = timestamp(body(x));
            } else if (isItunes(x, "image")) {
                d.itunesArt = first(d.itunesArt, imageAttributes(x, b), resolve(b, body(x)));
            } else if ("images".equals(x.getName()) && podcastNamespace(x.getNamespace())) {
                d.art = first(d.art, srcset(b, attr(x, "srcset")), imageAttributes(x, b));
            } else if (name(x, MEDIA, "thumbnail")) {
                d.art = first(d.art, imageAttributes(x, b));
            } else if (name(x, "", "image")) {
                d.art = first(d.art, imageAttributes(x, b), rssImage(x, b));
            } else if (name(x, "", "enclosure")) {
                d.enclosure(resolve(b, attr(x, "url")), attr(x, "type"), "", attr(x, "length"), 4);
            } else if (atom && name(x, ATOM, "link") && "enclosure".equals(attr(x, "rel"))) {
                d.enclosure(resolve(b, attr(x, "href")), attr(x, "type"), "", attr(x, "length"), 4);
            } else if (name(x, MEDIA, "content")) {
                mediaContent(x, b, d);
            } else if (name(x, MEDIA, "group")) {
                mediaGroup(x, b, d, 0);
            } else if ("chapters".equals(x.getName()) && podcastNamespace(x.getNamespace())) {
                d.chapters = first(d.chapters, resolve(b, attr(x, "url")));
            } else if (name(x, PSC, "chapters")) {
                readChapterXml(x, b, d.inline);
            }
        }
        return d;
    }

    private static void mediaContent(XmlPullParser x, String base, Draft d) {
        String type = attr(x, "type"), medium = attr(x, "medium");
        if (type.toLowerCase(Locale.ROOT).startsWith("image/")
                || "image".equalsIgnoreCase(medium)) {
            d.art = first(d.art, imageAttributes(x, base));
        } else {
            d.enclosure(resolve(base, attr(x, "url")), type, medium, attr(x, "fileSize"), 1);
        }
    }

    private static void mediaGroup(XmlPullParser x, String base, Draft d, int nesting)
            throws Exception {
        int depth = x.getDepth();
        while (next(x) != XmlPullParser.END_DOCUMENT && !end(x, depth)) {
            if (!child(x, depth)) continue;
            String b = withBase(base, x);
            if (name(x, MEDIA, "thumbnail")) d.art = first(d.art, imageAttributes(x, b));
            else if (name(x, MEDIA, "content")) mediaContent(x, b, d);
            else if (nesting < 6 && name(x, MEDIA, "group")) mediaGroup(x, b, d, nesting + 1);
        }
    }

    private static String imageAttributes(XmlPullParser x, String base) {
        return resolve(base, first(attr(x, "href"), attr(x, "url"), attr(x, "src")));
    }

    private static List<String> distinctArt(String... urls) {
        java.util.LinkedHashSet<String> result = new java.util.LinkedHashSet<>();
        for (String url : urls) if (url != null && !url.isEmpty()) result.add(url);
        return new ArrayList<>(result);
    }

    private static String srcset(String base, String srcset) {
        String best = "", fallback = "";
        long distance = Long.MAX_VALUE;
        // The Podcast Namespace format uses an image URL followed by a width descriptor.
        java.util.regex.Matcher m = IMAGE_WIDTH.matcher(srcset);
        while (m.find()) {
            String url = resolve(base, m.group(1).replaceFirst("^,", ""));
            if (url.isEmpty()) continue;
            int width = Integer.parseInt(m.group(2));
            if (width <= 0) continue;
            long score = Math.abs(width - 720L);
            if (score < distance) {
                best = url;
                distance = score;
            }
        }
        if (best.isEmpty() && !srcset.isEmpty() && !srcset.contains(" "))
            fallback = resolve(base, srcset);
        return first(best, fallback);
    }

    public static List<Chapter> parseChapters(InputStream input, String contentType, String baseUrl)
            throws Exception {
        byte[] bytes = readBytes(new BoundedInput(input, CHAPTER_LIMIT));
        // Content type is advisory; some valid endpoints serve chapters as plain text.
        String raw = new String(bytes, StandardCharsets.UTF_8);
        if (raw.startsWith("\uFEFF")) raw = raw.substring(1);
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) throw new IOException("Empty chapter list");
        if (trimmed.charAt(0) == '{') {
            JSONArray entries = new JSONObject(trimmed).getJSONArray("chapters");
            if (entries.length() > 10000) throw new IOException("Too many chapters");
            List<Chapter> chapters = new ArrayList<>();
            for (int i = 0; i < entries.length(); ++i) {
                JSONObject o = entries.optJSONObject(i);
                if (o == null || o.optBoolean("hidden", false)) continue;
                long ms = secondsMs(o.optDouble("startTime", -1));
                if (ms < 0) continue;
                chapters.add(
                        new Chapter(
                                ms,
                                first(jsonString(o, "title"), "Chapter " + (i + 1)),
                                resolve(baseUrl, jsonString(o, "img")),
                                resolve(baseUrl, jsonString(o, "url"))));
            }
            return orderedChapters(chapters);
        }
        if (trimmed.charAt(0) != '<') throw new IOException("Unsupported chapter format");
        XmlPullParser x = xml(new java.io.ByteArrayInputStream(bytes), CHAPTER_LIMIT);
        while (next(x) != XmlPullParser.END_DOCUMENT) {
            if (x.getEventType() == XmlPullParser.START_TAG) {
                if (!"chapters".equals(x.getName())
                        || !(PSC.equals(x.getNamespace()) || x.getNamespace().isEmpty())) {
                    throw new IOException("Expected a Podlove chapter list");
                }
                List<Chapter> chapters = new ArrayList<>();
                readChapterXml(x, withBase(baseUrl, x), chapters);
                while (next(x) != XmlPullParser.END_DOCUMENT) {
                    /* Validate the rest. */
                }
                return orderedChapters(chapters);
            }
        }
        throw new IOException("Missing chapter list");
    }

    static final class ImportedChapters {
        final byte[] bytes;
        final List<Chapter> chapters;

        ImportedChapters(byte[] bytes, List<Chapter> chapters) {
            this.bytes = bytes;
            this.chapters = chapters;
        }
    }

    /** Local Podcast Namespace JSON; validates the whole document before replacing an import. */
    static ImportedChapters parseChapterImport(InputStream input) throws IOException {
        byte[] bytes;
        try {
            bytes = readBytes(new BoundedInput(input, CHAPTER_LIMIT));
        } catch (IOException e) {
            throw new IOException("Couldn’t read the file. The limit is 4 MB.", e);
        }
        try {
            String json =
                    StandardCharsets.UTF_8
                            .newDecoder()
                            .decode(java.nio.ByteBuffer.wrap(bytes))
                            .toString();
            if (json.startsWith("\uFEFF")) json = json.substring(1);
            checkImportDepth(json);
            org.json.JSONTokener tokener = new org.json.JSONTokener(json);
            Object root = tokener.nextValue();
            if (!(root instanceof JSONObject) || tokener.nextClean() != 0)
                throw new IOException("Choose a Podcast Namespace chapters JSON file.");
            JSONObject doc = (JSONObject) root;
            if (jsonString(doc, "version").isEmpty())
                throw new IOException("The chapter file is missing its version.");
            JSONArray entries = doc.getJSONArray("chapters");
            if (entries.length() > 10000) throw new IOException("The file has too many chapters.");
            List<Chapter> chapters = new ArrayList<>();
            for (int i = 0; i < entries.length(); ++i) {
                JSONObject entry = entries.getJSONObject(i);
                Object start = entry.opt("startTime");
                long ms = start instanceof Number ? secondsMs(((Number) start).doubleValue()) : -1;
                if (ms < 0)
                    throw new IOException("Chapter " + (i + 1) + " has an invalid start time.");
                if (Boolean.FALSE.equals(entry.opt("toc"))) continue;
                chapters.add(
                        new Chapter(
                                ms,
                                first(jsonString(entry, "title"), "Chapter " + (i + 1)),
                                resolve("", jsonString(entry, "img")),
                                resolve("", jsonString(entry, "url"))));
            }
            if (chapters.isEmpty()) throw new IOException("The file has no visible chapters.");
            return new ImportedChapters(bytes, orderedChapters(chapters));
        } catch (org.json.JSONException | java.nio.charset.CharacterCodingException e) {
            throw new IOException("Choose a valid Podcast Namespace chapters JSON file.", e);
        }
    }

    // Bound nesting before passing local files to Android's recursive JSON parser.
    private static void checkImportDepth(String json) throws IOException {
        int depth = 0;
        boolean quoted = false, escaped = false;
        for (int i = 0; i < json.length(); i++) {
            char c = json.charAt(i);
            if (quoted) {
                if (escaped) escaped = false;
                else if (c == '\\') escaped = true;
                else if (c == '"') quoted = false;
                else if (c < 0x20) throw new IOException("The chapter file contains invalid JSON.");
            } else if (c == '"') quoted = true;
            else if (c == '[' || c == '{') {
                if (++depth > 48) throw new IOException("The chapter file is nested too deeply.");
            } else if (c == ']' || c == '}') {
                if (--depth < 0) throw new IOException("The chapter file contains invalid JSON.");
            } else if (c == '\'' || c == '/' || c == '#' || c == 0) {
                // Android's org.json accepts comments and single quotes, unlike JSON.
                throw new IOException("The chapter file contains invalid JSON.");
            }
        }
        if (depth != 0 || quoted) throw new IOException("The chapter file contains invalid JSON.");
    }

    private static String jsonString(JSONObject object, String key) {
        Object value = object.opt(key);
        return value instanceof String ? ((String) value).trim() : "";
    }

    private static void readChapterXml(XmlPullParser x, String base, List<Chapter> out)
            throws Exception {
        int depth = x.getDepth();
        String ns = x.getNamespace();
        while (next(x) != XmlPullParser.END_DOCUMENT && !end(x, depth)) {
            if (!child(x, depth) || !name(x, ns, "chapter")) continue;
            long ms = timestamp(attr(x, "start"));
            if (ms < 0) continue;
            if (out.size() >= 10000) throw new IOException("Too many chapters");
            String b = withBase(base, x);
            out.add(
                    new Chapter(
                            ms,
                            first(attr(x, "title"), "Chapter " + (out.size() + 1)),
                            resolve(b, attr(x, "image")),
                            resolve(b, attr(x, "href"))));
        }
    }

    private static List<Chapter> orderedChapters(List<Chapter> src) {
        List<Chapter> result = new ArrayList<>(src);
        result.sort(Comparator.comparingLong(c -> c.startMs));
        return Collections.unmodifiableList(result);
    }

    private static XmlPullParser xml(InputStream input, long limit) throws Exception {
        XmlPullParserFactory f = XmlPullParserFactory.newInstance();
        f.setNamespaceAware(true);
        XmlPullParser x = f.newPullParser();
        // kXML reports the unsupported feature as false and rejects setting it even to false.
        if (x.getFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL)) {
            x.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false);
        }
        x.setInput(new BoundedInput(input, limit), null);
        return x;
    }

    private static int next(XmlPullParser x) throws Exception {
        int type = x.nextToken();
        if (type == XmlPullParser.DOCDECL)
            throw new IOException("XML document types are not supported");
        if (type == XmlPullParser.START_TAG && x.getDepth() > 100)
            throw new IOException("Podcast XML is too deeply nested");
        return type;
    }

    private static boolean name(XmlPullParser x, String ns, String local) {
        return local.equals(x.getName()) && ns.equals(x.getNamespace());
    }

    private static boolean isItunes(XmlPullParser x, String local) {
        return local.equals(x.getName())
                && (ITUNES.equals(x.getNamespace())
                        || ITUNES.replace("http:", "https:").equals(x.getNamespace()));
    }

    private static boolean podcastNamespace(String ns) {
        return "https://podcastindex.org/namespace/1.0".equals(ns)
                || "https://podcastindex.org/namespace/1.0/".equals(ns)
                || "http://podcastindex.org/namespace/1.0".equals(ns)
                || "https://github.com/Podcastindex-org/podcast-namespace/blob/main/docs/1.0.md"
                        .equals(ns);
    }

    private static boolean child(XmlPullParser x, int depth) throws Exception {
        return x.getEventType() == XmlPullParser.START_TAG && x.getDepth() == depth + 1;
    }

    private static boolean end(XmlPullParser x, int depth) throws Exception {
        return x.getEventType() == XmlPullParser.END_TAG && x.getDepth() == depth;
    }

    private static String body(XmlPullParser x) throws Exception {
        int depth = x.getDepth();
        StringBuilder text = new StringBuilder();
        int e;
        while ((e = next(x)) != XmlPullParser.END_DOCUMENT && !end(x, depth)) {
            if (e == XmlPullParser.TEXT
                    || e == XmlPullParser.CDSECT
                    || e == XmlPullParser.ENTITY_REF
                    || e == XmlPullParser.IGNORABLE_WHITESPACE) {
                String value = x.getText();
                if (value != null) text.append(value);
                if (text.length() > 2 * 1024 * 1024)
                    throw new IOException("Podcast field is too long");
            } else if (e == XmlPullParser.END_TAG && "p".equalsIgnoreCase(x.getName())) {
                text.append('\n');
            } else if (e == XmlPullParser.START_TAG && "br".equalsIgnoreCase(x.getName())) {
                text.append('\n');
            }
        }
        return text.toString().trim();
    }

    private static String notesBody(XmlPullParser x, String base) throws Exception {
        int depth = x.getDepth();
        StringBuilder plain = new StringBuilder(), rich = new StringBuilder();
        boolean nested = false;
        int e;
        while ((e = next(x)) != XmlPullParser.END_DOCUMENT && !end(x, depth)) {
            if (e == XmlPullParser.TEXT
                    || e == XmlPullParser.CDSECT
                    || e == XmlPullParser.ENTITY_REF
                    || e == XmlPullParser.IGNORABLE_WHITESPACE) {
                String text = x.getText();
                if (text != null) {
                    plain.append(text);
                    rich.append(htmlEscape(text));
                }
            } else if (e == XmlPullParser.START_TAG) {
                nested = true;
                String name = x.getName().toLowerCase(Locale.ROOT);
                if ("a".equals(name)) {
                    String url = resolve(withBase(base, x), attr(x, "href"));
                    if (!url.isEmpty())
                        rich.append("<a href=")
                                .append((char) 34)
                                .append(htmlEscape(url))
                                .append((char) 34)
                                .append('>');
                } else if ("br".equals(name)) rich.append("<br>");
                else if (simpleNoteTag(name)) rich.append('<').append(name).append('>');
            } else if (e == XmlPullParser.END_TAG) {
                String name = x.getName().toLowerCase(Locale.ROOT);
                if ("a".equals(name) || simpleNoteTag(name))
                    rich.append("</").append(name).append('>');
            }
            if (plain.length() > 2 * 1024 * 1024 || rich.length() > 6 * 1024 * 1024)
                throw new IOException("Podcast field is too long");
        }
        // RSS descriptions are usually CDATA or escaped HTML; Atom can contain actual XHTML.
        return (nested ? rich : plain).toString().trim();
    }

    private static boolean simpleNoteTag(String name) {
        return "p".equals(name)
                || "b".equals(name)
                || "strong".equals(name)
                || "i".equals(name)
                || "em".equals(name)
                || "li".equals(name)
                || "ul".equals(name)
                || "ol".equals(name)
                || "blockquote".equals(name);
    }

    private static String htmlEscape(String value) {
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace(String.valueOf((char) 34), "&quot;");
    }

    private static String attr(XmlPullParser x, String name) {
        String value = x.getAttributeValue("", name);
        return value == null ? "" : value.trim();
    }

    private static String withBase(String base, XmlPullParser x) {
        return first(
                resolve(base, x.getAttributeValue("http://www.w3.org/XML/1998/namespace", "base")),
                base);
    }

    private static String resolve(String base, String s) {
        if (s == null || s.trim().isEmpty()) return "";
        try {
            URI uri = URI.create(s.trim().replace(" ", "%20"));
            if (!uri.isAbsolute()) uri = URI.create(base).resolve(uri);
            if (uri.getHost() != null
                    && uri.getRawUserInfo() == null
                    && ("https".equalsIgnoreCase(uri.getScheme())
                            || "http".equalsIgnoreCase(uri.getScheme()))) {
                return uri.toASCIIString();
            }
        } catch (IllegalArgumentException | NullPointerException ignored) {
            // Fields with invalid or non-web URLs are not usable by the player.
        }
        return "";
    }

    private static long timestamp(String value) {
        try {
            String[] parts = value.trim().split(":", -1);
            if (parts.length > 3) return -1;
            double seconds = 0;
            for (int i = 0; i < parts.length; ++i) {
                String part = parts[i];
                Pattern format = i == parts.length - 1 ? SECOND_PART : INTEGER_PART;
                if (!format.matcher(part).matches()) return -1;
                double n = Double.parseDouble(part);
                if (i > 0 && n >= 60) return -1;
                seconds = seconds * 60 + n;
            }
            return secondsMs(seconds);
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private static long secondsMs(double seconds) {
        if (!(seconds >= 0) || seconds >= Long.MAX_VALUE / 1000.0) return -1;
        return Math.round(seconds * 1000.0);
    }

    private static long positiveLong(String value) {
        try {
            long length = Long.parseLong(value);
            return length > 0 ? length : -1;
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private static String stableId(String guid, String audio) {
        return StableIds.hash(guid.isEmpty() ? "audio:" + audio : "guid:" + guid);
    }

    private static String first(String... values) {
        for (String value : values) {
            if (value != null && !value.isEmpty()) return value;
        }
        return "";
    }

    private static <T> List<T> immutable(List<T> src) {
        return Collections.unmodifiableList(new ArrayList<>(src));
    }

    private static byte[] readBytes(InputStream in) throws IOException {
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        byte[] block = new byte[8192];
        for (int n; (n = in.read(block)) != -1; ) result.write(block, 0, n);
        return result.toByteArray();
    }

    private static final class BoundedInput extends FilterInputStream {
        long left;

        BoundedInput(InputStream src, long limit) {
            super(src);
            left = limit;
        }

        @Override
        public int read() throws IOException {
            int value = in.read();
            if (value != -1 && left-- <= 0) throw new IOException("Podcast response is too large");
            return value;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int result = in.read(b, off, (int) Math.min(len, left + 1));
            if (result > left) throw new IOException("Podcast response is too large");
            if (result > 0) left -= result;
            return result;
        }

        @Override
        public long skip(long n) throws IOException {
            if (n <= 0) return 0;
            long skipped = in.skip(Math.min(n, left + 1));
            if (skipped > left) throw new IOException("Podcast response is too large");
            left -= skipped;
            return skipped;
        }

        @Override
        public boolean markSupported() {
            return false;
        }
    }
}
