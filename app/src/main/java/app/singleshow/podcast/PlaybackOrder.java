package app.singleshow.podcast;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToLongFunction;
import java.util.regex.Pattern;

/** Ordered, already-filtered episode IDs from the list that started playback. */
final class PlaybackOrder {
    static final String PHONE = "phone";
    private static final String PREFIX = "queue|";
    private static final Pattern CAR_SCOPE =
            Pattern.compile(
                    "all|downloads|unplayed(?:-oldest|-newest)?|played|progress|show:[0-9a-f]{64}");
    private static final Pattern EPISODE_ID = Pattern.compile("(rss:)?[0-9a-f]{64}");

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

    static String episodeId(String mediaId) {
        return scopeOf(mediaId) == null ? mediaId : mediaId.substring(mediaId.lastIndexOf('|') + 1);
    }

    static int chronologicalDirection(List<String> ordered, ToLongFunction<String> dateOf) {
        long first = Long.MIN_VALUE;
        long last = Long.MIN_VALUE;
        for (String id : ordered) {
            first = dateOf.applyAsLong(id);
            if (first != Long.MIN_VALUE) break;
        }
        for (int i = ordered.size() - 1; i >= 0; i--) {
            last = dateOf.applyAsLong(ordered.get(i));
            if (last != Long.MIN_VALUE) break;
        }
        return last < first ? -1 : 1;
    }

    static List<Feed.Episode> dateOrder(List<Feed.Episode> episodes, boolean newestFirst) {
        List<Feed.Episode> ordered = new ArrayList<>(episodes);
        java.util.Map<String, Long> dates = new java.util.HashMap<>();
        for (Feed.Episode episode : episodes) dates.put(episode.id, Store.timestamp(episode.date));
        ordered.sort(
                (left, right) -> {
                    long l = dates.get(left.id), r = dates.get(right.id);
                    if (l == Long.MIN_VALUE) return r == Long.MIN_VALUE ? 0 : 1;
                    if (r == Long.MIN_VALUE) return -1;
                    return newestFirst ? Long.compare(r, l) : Long.compare(l, r);
                });
        return ordered;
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
            int direction,
            Function<String, String> podcastOf,
            Predicate<String> available) {
        int position = ordered.indexOf(current);
        if (position < 0 || (direction != 1 && direction != -1)) return null;
        String podcast = podcastOf.apply(current);
        if (podcast == null || podcast.isEmpty()) return null;
        for (int i = position + direction; i >= 0 && i < ordered.size(); i += direction) {
            String id = ordered.get(i);
            if (id.equals(current)) continue;
            // Another podcast is a boundary, not something to skip in a mixed list.
            if (!podcast.equals(podcastOf.apply(id))) return null;
            if (available.test(id)) return id;
        }
        return null;
    }
}
