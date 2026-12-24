package app.singleshow.podcast;

import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

/** A page of unplayed episodes, either across active podcasts or within one podcast. */
final class CarEpisodeRoute {
    static final String EPISODES = "browse:episodes";
    private static final String ALL_SCOPE = "unplayed-oldest";
    private static final int PAGE_SIZE = CarPodcastRoute.PAGE_SIZE;
    private static final int MAX_OFFSET = 100_000;

    final String showKey;
    final int offset;

    private CarEpisodeRoute(String showKey, int offset) {
        this.showKey = showKey;
        this.offset = offset;
    }

    static CarEpisodeRoute parse(String id) {
        if (id == null) return null;
        CarPodcastRoute show = CarPodcastRoute.parseShow(id);
        if (show != null) return new CarEpisodeRoute(show.key, show.offset);
        if (EPISODES.equals(id)) return new CarEpisodeRoute(null, 0);
        if (!id.startsWith(EPISODES + ":")) return null;
        String suffix = id.substring(EPISODES.length() + 1);
        if (!suffix.matches("[1-9][0-9]{0,5}")) return null;
        int offset = Integer.parseInt(suffix);
        return offset >= PAGE_SIZE && offset <= MAX_OFFSET && offset % PAGE_SIZE == 0
                ? new CarEpisodeRoute(null, offset)
                : null;
    }

    String scope() {
        return showKey == null ? ALL_SCOPE : "show:" + showKey;
    }

    String nextPage() {
        int next = offset + PAGE_SIZE;
        return showKey == null ? EPISODES + ":" + next : CarPodcastRoute.show(showKey, next);
    }

    List<Feed.Episode> unplayedEpisodes(
            List<Feed.Episode> candidates,
            Function<String, String> podcastOf,
            Predicate<String> listened) {
        return PlaybackOrder.visibleEpisodes(candidates, showKey, podcastOf, listened);
    }
}
