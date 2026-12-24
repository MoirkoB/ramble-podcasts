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
}
