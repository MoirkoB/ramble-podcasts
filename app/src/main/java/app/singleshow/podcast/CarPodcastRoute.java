package app.singleshow.podcast;

/** Opaque car browse nodes. A show key is never a feed URL. */
final class CarPodcastRoute {
    static final String PODCASTS = "browse:podcasts";
    private static final String SHOW = "browse:show:";
    static final int PAGE_SIZE = 45;
    static final int SHOWS_PER_PAGE = 42;

    final String key;
    final int offset;

    private CarPodcastRoute(String key, int offset) {
        this.key = key;
        this.offset = offset;
    }

    static boolean validKey(String key) {
        return key != null && key.matches("[0-9a-f]{64}");
    }

    static String show(String key, int offset) {
        return SHOW + key + (offset == 0 ? "" : ":" + offset);
    }

    static String podcasts(int offset) {
        return offset == 0 ? PODCASTS : PODCASTS + ":" + offset;
    }

    static CarPodcastRoute parseShow(String id) {
        if (id == null || !id.startsWith(SHOW)) return null;
        String suffix = id.substring(SHOW.length());
        int separator = suffix.indexOf(':');
        String key = separator < 0 ? suffix : suffix.substring(0, separator);
        if (!validKey(key)) return null;
        int offset = separator < 0 ? 0 : pageOffset(suffix.substring(separator + 1), PAGE_SIZE);
        return offset < 0 ? null : new CarPodcastRoute(key, offset);
    }

    static int podcastsOffset(String id) {
        if (PODCASTS.equals(id)) return 0;
        String prefix = PODCASTS + ":";
        return id != null && id.startsWith(prefix)
                ? pageOffset(id.substring(prefix.length()), SHOWS_PER_PAGE)
                : -1;
    }

    private static int pageOffset(String encoded, int step) {
        if (!encoded.matches("[1-9][0-9]{0,5}")) return -1;
        int offset = Integer.parseInt(encoded);
        return offset >= step && offset <= 100_000 && offset % step == 0 ? offset : -1;
    }
}
