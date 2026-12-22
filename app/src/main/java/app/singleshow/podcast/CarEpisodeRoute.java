package app.singleshow.podcast;

/** Android Auto episode page IDs also identify the order to use when playback starts. */
final class CarEpisodeRoute {
    static final String EPISODES = "browse:episodes";
    static final String DOWNLOADS = "browse:downloads";
    static final String UNPLAYED = "browse:unplayed";
    static final String PLAYED = "browse:played";
    static final String UNPLAYED_NEWEST = UNPLAYED + ":newest";

    private static final int PAGE_SIZE = CarPodcastRoute.PAGE_SIZE;
    private static final int MAX_OFFSET = 100_000;

    final String section;
    final String showKey;
    final int offset;
    final boolean newestFirst;

    private CarEpisodeRoute(String section, String showKey, int offset, boolean newestFirst) {
        this.section = section;
        this.showKey = showKey;
        this.offset = offset;
        this.newestFirst = newestFirst;
    }

    static CarEpisodeRoute parse(String id) {
        if (id == null) return null;
        CarPodcastRoute show = CarPodcastRoute.parseShow(id);
        if (show != null) return new CarEpisodeRoute(EPISODES, show.key, show.offset, false);
        if (UNPLAYED_NEWEST.equals(id)) return new CarEpisodeRoute(UNPLAYED, null, 0, true);

        for (String section : new String[] {EPISODES, DOWNLOADS, UNPLAYED, PLAYED}) {
            if (section.equals(id)) return new CarEpisodeRoute(section, null, 0, false);
            if (!id.startsWith(section + ":")) continue;
            String suffix = id.substring(section.length() + 1);
            // Older hosts can still request unplayed pages with just a numeric offset.
            boolean newest = UNPLAYED.equals(section) && suffix.startsWith("newest:");
            if (newest || (UNPLAYED.equals(section) && suffix.startsWith("oldest:"))) {
                suffix = suffix.substring(suffix.indexOf(':') + 1);
            }
            try {
                int offset = Integer.parseInt(suffix);
                if (offset < PAGE_SIZE || offset % PAGE_SIZE != 0 || offset > MAX_OFFSET)
                    return null;
                return new CarEpisodeRoute(section, null, offset, newest);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    boolean unplayed() {
        return UNPLAYED.equals(section);
    }

    private String sortName() {
        return newestFirst ? "newest" : "oldest";
    }

    String scope() {
        if (showKey != null) return "show:" + showKey;
        if (DOWNLOADS.equals(section)) return "downloads";
        if (unplayed()) return "unplayed-" + sortName();
        if (PLAYED.equals(section)) return "played";
        return "all";
    }

    static int statusFilter(String scope) {
        if (scope.startsWith("unplayed")) return EpisodeFilter.UNPLAYED;
        if ("played".equals(scope)) return EpisodeFilter.PLAYED;
        return EpisodeFilter.ALL;
    }

    String nextPage() {
        int next = offset + PAGE_SIZE;
        if (showKey != null) return CarPodcastRoute.show(showKey, next);
        return section + ":" + (unplayed() ? sortName() + ":" : "") + next;
    }
}
