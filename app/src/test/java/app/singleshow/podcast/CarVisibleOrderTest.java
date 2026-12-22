package app.singleshow.podcast;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;

public final class CarVisibleOrderTest {
    private static final Function<String, String> SHOW = id -> id.startsWith("a") ? "one" : "two";

    @Test
    public void followsVisibleOrderForBothSortDirections() {
        assertEquals(
                "a2",
                PlaybackOrder.immediateNext(Arrays.asList("a1", "a2"), "a1", SHOW, id -> true));
        assertEquals(
                "a1",
                PlaybackOrder.immediateNext(Arrays.asList("a2", "a1"), "a2", SHOW, id -> true));
        assertNull(PlaybackOrder.immediateNext(Arrays.asList("a2", "a1"), "a1", SHOW, id -> true));
    }

    @Test
    public void neverSkipsTheImmediateRow() {
        assertNull(
                PlaybackOrder.immediateNext(
                        Arrays.asList("a1", "b1", "a2"), "a1", SHOW, id -> true));
        assertNull(
                PlaybackOrder.immediateNext(
                        Arrays.asList("a1", "a2", "a3"), "a1", SHOW, id -> !"a2".equals(id)));
        assertNull(
                PlaybackOrder.immediateNext(
                        Arrays.asList("a1", "a2"), "missing", SHOW, id -> true));
    }

    @Test
    public void sortsDatesAndKeepsUndatedAtEnd() {
        Feed.Episode old = episode("old", "2025-01-01T00:00:00Z");
        Feed.Episode recent = episode("recent", "2026-01-01T00:00:00Z");
        Feed.Episode unknown = episode("unknown", "");
        List<Feed.Episode> input = Arrays.asList(unknown, recent, old);
        assertEquals(Arrays.asList(old, recent, unknown), PlaybackOrder.dateOrder(input, false));
        assertEquals(Arrays.asList(recent, old, unknown), PlaybackOrder.dateOrder(input, true));
        assertEquals(Arrays.asList(unknown, recent, old), input);
    }

    private static Feed.Episode episode(String id, String date) {
        return new Feed.Episode(
                id,
                id,
                "",
                "",
                "https://example.test/episode.mp3",
                "",
                date,
                -1,
                Collections.emptyList());
    }
}
