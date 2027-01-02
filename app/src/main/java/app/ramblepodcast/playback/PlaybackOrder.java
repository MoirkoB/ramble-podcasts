package app.ramblepodcast.playback;

import app.ramblepodcast.data.AudiobookOrder;
import app.ramblepodcast.data.EpisodeDates;
import app.ramblepodcast.data.Feed;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/** Ordered, already-filtered episode IDs from the list that started playback. */
public final class PlaybackOrder {
    static final String PHONE = "phone";
    private static final String PREFIX = "queue|";
    // Recognize older scoped item IDs in case the car resumes a cached media item.
    private static final Pattern CAR_SCOPE =
            Pattern.compile(
                    "all|downloads|unplayed(?:-oldest|-newest)?|played|progress|show:[0-9a-f]{64}");
    private static final Pattern EPISODE_ID = Pattern.compile("((rss|abs):)?[0-9a-f]{64}");

    private PlaybackOrder() {}

    static String carMediaId(String scope, String id) {
        return PREFIX + scope + "|" + id;
    }

    static String scopeOf(String mediaId) {
        if (mediaId == null || !mediaId.startsWith(PREFIX) || mediaId.length() > 160) return null;
        int split = mediaId.indexOf('|', PREFIX.length());
        if (split < 0) return null;
        String scope = mediaId.substring(PREFIX.length(), split);
        return CAR_SCOPE.matcher(scope).matches()
                        && EPISODE_ID.matcher(mediaId.substring(split + 1)).matches()
                ? scope
                : null;
    }

    public static String episodeId(String mediaId) {
        return scopeOf(mediaId) == null ? mediaId : mediaId.substring(mediaId.lastIndexOf('|') + 1);
    }

    public static List<Feed.Episode> visibleEpisodes(
            List<Feed.Episode> episodes,
            String showKey,
            Function<String, String> podcastOf,
            Predicate<String> listened) {
        return oldestFirst(filterEpisodes(episodes, showKey, podcastOf, listened));
    }

    /** Retains the caller's order, allowing the phone to sort once per feed snapshot. */
    public static List<Feed.Episode> filterEpisodes(
            List<Feed.Episode> episodes,
            String showKey,
            Function<String, String> podcastOf,
            Predicate<String> listened) {
        List<Feed.Episode> visible = new ArrayList<>();
        for (Feed.Episode episode : episodes) {
            if (showKey != null && !showKey.equals(podcastOf.apply(episode.id))) continue;
            if (!listened.test(episode.id)) visible.add(episode);
        }
        return visible;
    }

    public static List<Feed.Episode> oldestFirst(List<Feed.Episode> episodes) {
        List<Feed.Episode> ordered = new ArrayList<>(), books = new ArrayList<>();
        for (Feed.Episode episode : episodes) {
            if (episode.id.startsWith("abs:")) books.add(episode);
            else ordered.add(episode);
        }
        EpisodeDates.sort(ordered, true);
        AudiobookOrder.sort(books);
        // Keep the existing podcast-before-audiobook grouping in the combined library.
        ordered.addAll(books);
        return ordered;
    }

    /** A feed object is an immutable catalog snapshot. Reuse its chronological IDs. */
    static final class OldestIds {
        private Feed snapshot;
        private List<String> ids = Collections.emptyList();

        List<String> forFeed(Feed feed) {
            if (snapshot != feed) {
                List<String> sorted = new ArrayList<>();
                if (feed != null)
                    for (Feed.Episode episode : oldestFirst(feed.episodes)) sorted.add(episode.id);
                ids = Collections.unmodifiableList(sorted);
                snapshot = feed;
            }
            return ids;
        }
    }

    static String adjacent(
            List<String> ordered, String current, boolean next, Predicate<String> available) {
        int position = ordered.indexOf(current);
        if (position < 0) return null;
        int direction = next ? 1 : -1;
        for (int i = position + direction; i >= 0 && i < ordered.size(); i += direction) {
            String id = ordered.get(i);
            if (!id.equals(current) && available.test(id)) return id;
        }
        return null;
    }

    static String immediateNext(
            List<String> ordered,
            String current,
            Function<String, String> podcastOf,
            Predicate<String> available) {
        int position = ordered.indexOf(current);
        if (position < 0 || position + 1 >= ordered.size()) return null;
        String next = ordered.get(position + 1);
        String podcast = podcastOf.apply(current);
        return podcast != null
                        && !podcast.isEmpty()
                        && podcast.equals(podcastOf.apply(next))
                        && available.test(next)
                ? next
                : null;
    }

    static String nextInPodcast(
            List<String> ordered,
            String current,
            Function<String, String> podcastOf,
            Predicate<String> available) {
        int position = ordered.indexOf(current);
        if (position < 0) return null;
        String podcast = podcastOf.apply(current);
        if (podcast == null || podcast.isEmpty()) return null;
        for (int i = position + 1; i < ordered.size(); i++) {
            String id = ordered.get(i);
            if (id.equals(current)) continue;
            // Another podcast is a boundary, not something to skip in a mixed list.
            if (!podcast.equals(podcastOf.apply(id))) return null;
            if (available.test(id)) return id;
        }
        return null;
    }
}
