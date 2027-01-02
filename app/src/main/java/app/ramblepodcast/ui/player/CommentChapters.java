package app.ramblepodcast.ui.player;

import app.ramblepodcast.data.Feed;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Podcast Namespace conversion for timestamped comments, independent of the browser UI. */
public final class CommentChapters {
    static final int MAX_TEXT = 48_000;
    private static final Pattern VIDEO = Pattern.compile("[A-Za-z0-9_-]{11}");
    private static final Pattern HANDLE = Pattern.compile("@[A-Za-z0-9._-]{1,100}");
    private static final Pattern COMMENT = Pattern.compile("[A-Za-z0-9_.-]{1,160}");
    private static final String CLOCK = "([0-9]{1,5}(?::[0-9]{2}){1,2})";
    private static final Pattern LINE =
            Pattern.compile(
                    "^(\\h*)([>↳•*]\\h*|-\\h+)?(?:\\["
                            + CLOCK
                            + "\\]|\\("
                            + CLOCK
                            + "\\)|"
                            + CLOCK
                            + ")\\h+(.+)$");
    private static final Pattern JOINER = Pattern.compile("^(?:[-–—:|]\\h+)");
    private static final Pattern MARKDOWN =
            Pattern.compile("\\[([0-9]{1,5}(?::[0-9]{2}){1,2})\\]\\(https?://[^\\s)]+\\)");

    private CommentChapters() {}

    static final class Link {
        final String video, comment;

        Link(String video, String comment) {
            this.video = video;
            this.comment = comment;
        }

        String url() {
            return "https://www.youtube.com/watch?v="
                    + video
                    + (comment.isEmpty() ? "" : "&lc=" + comment);
        }
    }

    static Link parseLink(String input) {
        return parse(input, true);
    }

    /** Only a video selected in the in-app search may omit the comment ID. */
    static Link parseVideo(String input) {
        return parse(input, false);
    }

    private static Link parse(String input, boolean requireComment) {
        try {
            String trimmed = input.trim();
            if (trimmed.length() > 2048) return null;
            URI uri = URI.create(trimmed.contains("://") ? trimmed : "https://" + trimmed);
            if (!"https".equalsIgnoreCase(uri.getScheme())
                    || uri.getRawUserInfo() != null
                    || uri.getPort() != -1
                    || uri.getHost() == null) return null;
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            String video;
            if ("youtu.be".equals(host) || "www.youtu.be".equals(host)) {
                video = uri.getPath().substring(1);
            } else {
                if (!youtubeHost(host) || !"/watch".equals(uri.getPath())) return null;
                video = param(uri, "v");
            }
            String comment = param(uri, "lc");
            if (video == null || !VIDEO.matcher(video).matches()) return null;
            if (!requireComment) return new Link(video, "");
            return comment != null && COMMENT.matcher(comment).matches()
                    ? new Link(video, comment)
                    : null;
        } catch (IllegalArgumentException | IndexOutOfBoundsException ignored) {
            return null;
        }
    }

    /** Search is user-initiated, and sends only the editable episode title to YouTube. */
    static String searchUrl(String title) {
        String query = title.trim();
        if (query.isEmpty()) return null;
        if (query.length() > 512) query = query.substring(0, 512);
        try {
            return "https://m.youtube.com/results?search_query="
                    + URLEncoder.encode(query, "UTF-8");
        } catch (java.io.UnsupportedEncodingException impossible) {
            throw new AssertionError(impossible);
        }
    }

    static boolean maySearchNavigate(String url) {
        try {
            URI uri = URI.create(url);
            if (!"https".equalsIgnoreCase(uri.getScheme())
                    || uri.getPort() != -1
                    || uri.getRawUserInfo() != null) return false;
            if ("consent.youtube.com".equalsIgnoreCase(uri.getHost())) return true;
            return youtubeHost(uri.getHost()) && "/results".equals(uri.getPath())
                    || parseVideo(url) != null;
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    /** A local preference only; an empty value means no preferred author. */
    static String normalizeHandle(String input) {
        String handle = input.trim();
        if (handle.isEmpty()) return "";
        if (!handle.startsWith("@")) handle = "@" + handle;
        return HANDLE.matcher(handle).matches() ? handle : null;
    }

    static boolean youtubeHost(String host) {
        if (host == null) return false;
        return host.equalsIgnoreCase("youtube.com")
                || host.equalsIgnoreCase("www.youtube.com")
                || host.equalsIgnoreCase("m.youtube.com");
    }

    static boolean mayNavigate(String url) {
        try {
            URI uri = URI.create(url);
            return "https".equalsIgnoreCase(uri.getScheme())
                    && uri.getPort() == -1
                    && uri.getRawUserInfo() == null
                    && (youtubeHost(uri.getHost()) && "/watch".equals(uri.getPath())
                            || "consent.youtube.com".equalsIgnoreCase(uri.getHost()));
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    private static String param(URI uri, String name) {
        String found = null;
        if (uri.getRawQuery() == null) return null;
        for (String part : uri.getRawQuery().split("&")) {
            int split = part.indexOf('=');
            if (split < 0 || !part.substring(0, split).equals(name)) continue;
            if (found != null) return null;
            try {
                found = URLDecoder.decode(part.substring(split + 1), "UTF-8");
            } catch (java.io.UnsupportedEncodingException impossible) {
                throw new AssertionError(impossible);
            }
        }
        return found;
    }

    public static List<Feed.Chapter> parse(String text) {
        if (text.length() > MAX_TEXT)
            throw new IllegalArgumentException("The comment is too long.");
        List<Feed.Chapter> chapters = new ArrayList<>();
        for (String raw : text.split("\\r\\n|[\\n\\r\\u2028\\u2029]")) {
            String line = MARKDOWN.matcher(raw).replaceAll("[$1]");
            Matcher match = LINE.matcher(line);
            if (!match.matches()) continue;
            String stamp =
                    match.group(3) != null
                            ? match.group(3)
                            : match.group(4) != null ? match.group(4) : match.group(5);
            String[] parts = stamp.split(":");
            long seconds = 0;
            for (int i = 0; i < parts.length; i++) {
                int n = Integer.parseInt(parts[i]);
                if (i > 0 && n >= 60)
                    throw new IllegalArgumentException("Invalid timestamp: " + stamp);
                seconds = 60 * seconds + n;
            }
            String title = JOINER.matcher(match.group(6).trim()).replaceFirst("").trim();
            if (title.isEmpty()) continue;
            String marker = match.group(2);
            if ((marker != null && (marker.startsWith(">") || marker.startsWith("↳")))
                    || match.group(1).length() >= 2) title = "> " + title;
            chapters.add(new Feed.Chapter(seconds * 1000, title));
            if (chapters.size() > 1000)
                throw new IllegalArgumentException("The comment has too many chapters.");
        }
        if (chapters.isEmpty())
            throw new IllegalArgumentException("No timestamped chapters found.");
        chapters.sort(Comparator.comparingLong(chapter -> chapter.startMs));
        return chapters;
    }

    public static String json(List<Feed.Chapter> chapters, String author) {
        try {
            JSONArray rows = new JSONArray();
            for (Feed.Chapter chapter : chapters)
                rows.put(
                        new JSONObject()
                                .put("startTime", chapter.startMs / 1000)
                                .put("title", chapter.title));
            JSONObject doc = new JSONObject().put("version", "1.2.0").put("chapters", rows);
            if (author != null && !author.trim().isEmpty()) doc.put("author", author.trim());
            return doc.toString(2) + "\n";
        } catch (JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
