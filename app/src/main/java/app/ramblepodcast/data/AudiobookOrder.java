package app.ramblepodcast.data;

import app.ramblepodcast.data.abs.AbsClient;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Alphabetize series and standalone titles, then order each series by its numeric volume. */
public final class AudiobookOrder {
    private AudiobookOrder() {}

    private static BigDecimal sequence(String value) {
        if (value.length() > 64 || !AbsClient.numericSequence(value)) return null;
        return new BigDecimal(value);
    }

    private static final class BookKey {
        final Feed.Episode episode;
        final boolean standalone;
        final String group;
        final BigDecimal sequence;

        BookKey(Feed.Episode episode) {
            this.episode = episode;
            standalone = episode.seriesName.isEmpty();
            group = standalone ? episode.title : episode.seriesName;
            sequence = standalone ? null : sequence(episode.seriesSequence);
        }
    }

    // Precompute numeric keys once rather than parsing a sequence on every comparison.
    public static void sort(List<Feed.Episode> books) {
        List<BookKey> keys = new ArrayList<>(books.size());
        for (Feed.Episode book : books) keys.add(new BookKey(book));
        keys.sort(
                Comparator.comparing((BookKey key) -> key.group, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(key -> key.standalone)
                        .thenComparing(
                                key -> key.sequence,
                                Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(key -> key.episode.title, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(key -> key.episode.id));
        for (int i = 0; i < books.size(); i++) books.set(i, keys.get(i).episode);
    }
}
