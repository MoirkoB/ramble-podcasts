package app.ramblepodcast.ui.player;

import static org.junit.Assert.*;

import app.ramblepodcast.data.Feed;

import org.junit.Test;

import java.util.List;

public final class ChapterTimelineTest {
    private static Feed.Chapter at(long millis) {
        return new Feed.Chapter(millis, "Chapter starting at " + millis);
    }

    @Test
    public void openingScrollTargetsTheCurrentChapterNotTheFirstOrAStaleIndex() {
        List<Feed.Chapter> chapters = List.of(at(0), at(3125), at(9000));
        assertEquals(1, ChapterTimeline.openingListIndex(chapters, 4000, false));
        assertEquals(2, ChapterTimeline.openingListIndex(chapters, 4000, true));
        assertEquals(2, ChapterTimeline.openingListIndex(chapters, 100000, false));
        assertEquals(0, ChapterTimeline.openingListIndex(chapters, 0, false));
        assertEquals(-1, ChapterTimeline.openingListIndex(List.of(), 0, false));
    }

    @Test
    public void highlightChangesAtExactBoundariesAndAfterSeekingBack() {
        List<Feed.Chapter> chapters = List.of(at(0), at(3125), at(9000));
        assertEquals(0, ChapterTimeline.currentIndex(chapters, 0));
        assertEquals(0, ChapterTimeline.currentIndex(chapters, 3124));
        assertEquals(1, ChapterTimeline.currentIndex(chapters, 3125));
        assertEquals(2, ChapterTimeline.currentIndex(chapters, 9000));
        assertEquals(2, ChapterTimeline.currentIndex(chapters, 100000));
        assertEquals(0, ChapterTimeline.currentIndex(chapters, 800));
    }

    @Test
    public void noHighlightBeforeTheFirstChapterOrWithUnknownPosition() {
        assertEquals(-1, ChapterTimeline.currentIndex(List.of(at(0)), -1));
        assertEquals(-1, ChapterTimeline.currentIndex(List.of(at(1000)), 999));
        assertEquals(-1, ChapterTimeline.currentIndex(List.of(), 9000));
    }

    @Test
    public void sameTimeStartsHighlightOnlyOneRow() {
        assertEquals(2, ChapterTimeline.currentIndex(List.of(at(0), at(5000), at(5000)), 5000));
    }

    @Test
    public void playerUsesOnlyTheActiveTitleAndHidesTheListPrefix() {
        List<Feed.Chapter> chapters =
                List.of(
                        new Feed.Chapter(3000, "Intro"),
                        new Feed.Chapter(5300, ">  A closer look"));
        assertEquals(
                "",
                ChapterTimeline.playerTitle(
                        chapters, ChapterTimeline.currentIndex(chapters, 2999)));
        assertEquals(
                "Intro",
                ChapterTimeline.playerTitle(
                        chapters, ChapterTimeline.currentIndex(chapters, 3000)));
        assertEquals(
                "A closer look",
                ChapterTimeline.playerTitle(
                        chapters, ChapterTimeline.currentIndex(chapters, 5300)));
        assertEquals("", ChapterTimeline.playerTitle(chapters, 4));
    }

    @Test
    public void markersMatchContentTimeAndLeaveTheEndsAlone() {
        assertEquals(
                List.of(.125f, .5f, .75f),
                ChapterTimeline.markerFractions(
                        List.of(
                                at(0), at(2500), at(10000), at(10000), at(15000), at(20000),
                                at(20400)),
                        20000));
        assertTrue(ChapterTimeline.markerFractions(List.of(at(0), at(3000)), -1).isEmpty());
        assertTrue(ChapterTimeline.markerFractions(List.of(at(0)), 3000).isEmpty());
    }

    @Test
    public void chapterProgressIsAlwaysEnabledForAudiobooksOnly() {
        List<Feed.Chapter> chapters = List.of(at(0), at(30000), at(60000));
        ChapterTimeline.SeekRange book =
                ChapterTimeline.seekRange(chapters, 45000, 120000, true);
        assertEquals(1, book.chapterIndex);
        assertEquals(30000, book.startMs);
        assertEquals(60000, book.endMs);
        assertEquals(.5f, book.fraction(45000), 0f);
        assertEquals(15000, book.elapsedMs(45000));
        assertEquals(37500, book.absolutePosition(.25f));

        ChapterTimeline.SeekRange podcast =
                ChapterTimeline.seekRange(chapters, 45000, 120000, false);
        assertEquals(-1, podcast.chapterIndex);
        assertEquals(0, podcast.startMs);
        assertEquals(120000, podcast.endMs);
        assertEquals(.375f, podcast.fraction(45000), 0f);
    }

    @Test
    public void chapterProgressRollsOverAndUsesOriginalBookPositions() {
        List<Feed.Chapter> chapters = List.of(at(0), at(30000), at(60000), at(120000));
        ChapterTimeline.SeekRange previous =
                ChapterTimeline.seekRange(chapters, 59999, 120000, true);
        ChapterTimeline.SeekRange current =
                ChapterTimeline.seekRange(chapters, 60000, 120000, true);
        assertEquals(60000, previous.absolutePosition(1f));
        assertEquals(45000, previous.absolutePosition(.5f));
        assertEquals(2, current.chapterIndex);
        assertEquals(0f, current.fraction(60000), 0f);
        assertEquals(90000, current.absolutePosition(.5f));
        ChapterTimeline.SeekRange completed =
                ChapterTimeline.seekRange(chapters, 120000, 120000, true);
        assertEquals(2, completed.chapterIndex);
        assertEquals(1f, completed.fraction(120000), 0f);
        assertEquals(60000, completed.durationMs());
    }

    @Test
    public void missingChapterBoundsAndDuplicateStartsAreSafe() {
        List<Feed.Chapter> chapters = List.of(at(1000), at(30000), at(30000), at(70000));
        assertEquals(-1, ChapterTimeline.seekRange(chapters, 0, 60000, true).chapterIndex);
        assertEquals(-1, ChapterTimeline.seekRange(chapters, -1, 60000, true).chapterIndex);
        assertEquals(-1, ChapterTimeline.seekRange(chapters, 30000, 0, true).chapterIndex);
        assertEquals(-1, ChapterTimeline.seekRange(List.of(), 30000, 60000, true).chapterIndex);
        ChapterTimeline.SeekRange range =
                ChapterTimeline.seekRange(chapters, 35000, 60000, true);
        assertEquals(2, range.chapterIndex);
        assertEquals(30000, range.startMs);
        assertEquals(60000, range.endMs);
        assertEquals(30000, range.absolutePosition(-1f));
        assertEquals(60000, range.absolutePosition(2f));
        assertEquals(30000, range.absolutePosition(Float.NaN));
        assertEquals(0, range.elapsedMs(1000));
        assertEquals(30000, range.elapsedMs(90000));
    }
}
