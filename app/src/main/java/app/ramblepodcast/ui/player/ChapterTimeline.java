package app.ramblepodcast.ui.player;

import app.ramblepodcast.data.Feed;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Both chapter selection and seek markers use the original audio timeline. */
final class ChapterTimeline {
    private ChapterTimeline() {}

    /** Sorted chapters start inclusively. For duplicate times, only the last row is current. */
    static int currentIndex(List<Feed.Chapter> chapters, long positionMs) {
        if (positionMs < 0) return -1;
        int low = 0, high = chapters.size();
        while (low < high) {
            int middle = low + (high - low) / 2;
            if (chapters.get(middle).startMs <= positionMs) low = middle + 1;
            else high = middle;
        }
        return low - 1;
    }

    /** Drop the list-only subtopic marker when using a chapter title on the player. */
    static String playerTitle(List<Feed.Chapter> chapters, int index) {
        if (index < 0 || index >= chapters.size()) return "";
        String title = chapters.get(index).title.trim();
        return title.startsWith("> ") ? title.substring(2).trim() : title;
    }

    /** The slider ends already mark zero and duration; only distinct interior starts get ticks. */
    static List<Float> markerFractions(List<Feed.Chapter> chapters, long durationMs) {
        if (durationMs <= 0 || chapters.isEmpty()) return Collections.emptyList();
        List<Float> result = new ArrayList<>();
        long last = -1;
        for (Feed.Chapter chapter : chapters) {
            long start = chapter.startMs;
            if (start <= 0 || start >= durationMs || start == last) continue;
            last = start;
            float fraction = (float) ((double) start / durationMs);
            if (fraction < 1f) result.add(fraction);
        }
        return Collections.unmodifiableList(result);
    }
}
