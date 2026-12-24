package app.ramblepodcast.playback;

import app.ramblepodcast.data.Feed;

import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

/** Opaque car browse nodes. A show key is never a feed URL. */
public final class CarBrowseRoute {
    static final String EPISODES = "browse:episodes";
    private static final String ALL_SCOPE = "unplayed-oldest";
    static final String PODCASTS = "browse:podcasts";
    private static final String SHOW = "browse:show:";
    static final int PAGE_SIZE = 45;
    static final int SHOWS_PER_PAGE = 42;

    final String showKey;
    final int offset;

    private CarBrowseRoute(String key, int offset) {
        this.showKey = key;
        this.offset = offset;
    }

    public static boolean validKey(String key) {
        return key != null && key.matches("[0-9a-f]{64}");
    }

    static String show(String key, int offset) {
        return SHOW + key + (offset == 0 ? "" : ":" + offset);
    }

    static String podcasts(int offset) {
        return offset == 0 ? PODCASTS : PODCASTS + ":" + offset;
    }

    static CarBrowseRoute parseShow(String id) {
        if (id == null || !id.startsWith(SHOW)) return null;
        String suffix = id.substring(SHOW.length());
        int separator = suffix.indexOf(':');
        String key = separator < 0 ? suffix : suffix.substring(0, separator);
        if (!validKey(key)) return null;
        int offset = separator < 0 ? 0 : pageOffset(suffix.substring(separator + 1), PAGE_SIZE);
        return offset < 0 ? null : new CarBrowseRoute(key, offset);
    }

    static int podcastsOffset(String id) {
        if (PODCASTS.equals(id)) return 0;
        String prefix = PODCASTS + ":";
        return id != null && id.startsWith(prefix)
                ? pageOffset(id.substring(prefix.length()), SHOWS_PER_PAGE)
                : -1;
    }

    static CarBrowseRoute parseEpisodes(String id) {
        if (id == null) return null;
        CarBrowseRoute show = parseShow(id);
        if (show != null) return show;
        if (EPISODES.equals(id)) return new CarBrowseRoute(null, 0);
        String prefix = EPISODES + ":";
        if (!id.startsWith(prefix)) return null;
        int offset = pageOffset(id.substring(prefix.length()), PAGE_SIZE);
        return offset < 0 ? null : new CarBrowseRoute(null, offset);
    }

    String scope() {
        return showKey == null ? ALL_SCOPE : "show:" + showKey;
    }

    String nextPage() {
        int next = offset + PAGE_SIZE;
        return showKey == null ? EPISODES + ":" + next : show(showKey, next);
    }

    List<Feed.Episode> unplayedEpisodes(
            List<Feed.Episode> candidates,
            Function<String, String> podcastOf,
            Predicate<String> listened) {
        return PlaybackOrder.visibleEpisodes(candidates, showKey, podcastOf, listened);
    }

    private static int pageOffset(String encoded, int step) {
        if (!encoded.matches("[1-9][0-9]{0,5}")) return -1;
        int offset = Integer.parseInt(encoded);
        return offset >= step && offset <= 100_000 && offset % step == 0 ? offset : -1;
    }
}
