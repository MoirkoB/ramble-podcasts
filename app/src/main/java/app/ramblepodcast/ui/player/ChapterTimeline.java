package app.ramblepodcast.ui.player;

import app.ramblepodcast.data.Feed;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Both chapter selection and seek markers use the original audio timeline. */
public final class ChapterTimeline {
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

    /** Lazy list index includes a possible loading/error row, not just chapter indices. */
    static int openingListIndex(List<Feed.Chapter> chapters, long positionMs, boolean hasHeader) {
        if (chapters.isEmpty()) return -1;
        return Math.max(0, currentIndex(chapters, positionMs)) + (hasHeader ? 1 : 0);
    }

    /** Drop the list-only subtopic marker when using a chapter title on the player. */
    static String playerTitle(List<Feed.Chapter> chapters, int index) {
        if (index < 0 || index >= chapters.size()) return "";
        String title = chapters.get(index).title.trim();
        return title.startsWith("> ") ? title.substring(2).trim() : title;
    }

    /** A display window on the unchanged absolute audio timeline. */
    public static final class SeekRange {
        final long startMs, endMs;
        final int chapterIndex;

        SeekRange(long startMs, long endMs, int chapterIndex) {
            this.startMs = startMs;
            this.endMs = endMs;
            this.chapterIndex = chapterIndex;
        }

        long durationMs() {
            return endMs - startMs;
        }

        long elapsedMs(long positionMs) {
            return Math.max(startMs, Math.min(endMs, positionMs)) - startMs;
        }

        float fraction(long positionMs) {
            return durationMs() > 0 ? (float) ((double) elapsedMs(positionMs) / durationMs()) : 0f;
        }

        long absolutePosition(float fraction) {
            double clamped = Float.isFinite(fraction) ? Math.max(0, Math.min(1, fraction)) : 0;
            return startMs + Math.round(clamped * durationMs());
        }
    }

    /** Audiobooks use the current chapter when known; podcasts use the full episode. */
    static SeekRange seekRange(List<Feed.Chapter> chapters, long positionMs, long durationMs,
            boolean audiobook) {
        long end = Math.max(0, durationMs);
        if (!audiobook || end == 0 || positionMs < 0)
            return new SeekRange(0, end, -1);
        // At the end of playback retain the last real chapter, not an end sentinel.
        int index = currentIndex(chapters, Math.min(positionMs, end - 1));
        if (index < 0) return new SeekRange(0, end, -1);
        long start = chapters.get(index).startMs;
        if (start < 0 || start >= end) return new SeekRange(0, end, -1);
        long chapterEnd = index + 1 < chapters.size()
                ? Math.min(end, chapters.get(index + 1).startMs)
                : end;
        return chapterEnd > start
                ? new SeekRange(start, chapterEnd, index)
                : new SeekRange(0, end, -1);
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
