package app.ramblepodcast.data;

import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Publication-date parsing and stable ordering, with unknown dates always last. */
public final class EpisodeDates {
    private EpisodeDates() {}

    public static void sort(List<Feed.Episode> episodes, boolean oldestFirst) {
        if (episodes.size() < 2) return;
        Map<String, Long> dates = new HashMap<>();
        for (Feed.Episode episode : episodes)
            dates.computeIfAbsent(episode.date, EpisodeDates::timestamp);
        // Keep feed order for equal timestamps, including missing dates.
        episodes.sort(
                (left, right) -> {
                    long l = dates.get(left.date), r = dates.get(right.date);
                    if (l == Long.MIN_VALUE) return r == Long.MIN_VALUE ? 0 : 1;
                    if (r == Long.MIN_VALUE) return -1;
                    return oldestFirst ? Long.compare(l, r) : Long.compare(r, l);
                });
    }

    public static long timestamp(String value) {
        try {
            return java.time.Instant.parse(value).toEpochMilli();
        } catch (Exception ignored) {
        }
        try {
            return java.time.OffsetDateTime.parse(value).toInstant().toEpochMilli();
        } catch (Exception ignored) {
        }
        try {
            return java.time.ZonedDateTime.parse(
                            value, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
                    .toInstant()
                    .toEpochMilli();
        } catch (Exception ignored) {
        }
        for (String fmt : new String[] {"EEE, dd MMM yyyy HH:mm:ss Z", "dd MMM yyyy HH:mm:ss Z"}) {
            try {
                java.text.SimpleDateFormat f = new java.text.SimpleDateFormat(fmt, Locale.US);
                f.setLenient(false);
                Date d = f.parse(value);
                if (d != null) return d.getTime();
            } catch (Exception ignored) {
            }
        }
        return Long.MIN_VALUE;
    }
}
