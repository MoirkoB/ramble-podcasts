package app.ramblepodcast.ui.player;

import static org.junit.Assert.*;

import org.junit.Test;

public class TimelineSpacingTest {
    @Test
    public void gapShrinksForDenseChapters() {
        assertEquals(0f, TimelineSpacing.gap(600, 2, 0), 0f);
        assertEquals(6f, TimelineSpacing.gap(600, 2, 6), .001f);
        assertEquals(2.4f, TimelineSpacing.gap(600, 2, 29), .001f);
        assertEquals(1f, TimelineSpacing.gap(600, 2, 500), 0f);
    }

    @Test
    public void gapUsesAvailableWidth() {
        assertTrue(TimelineSpacing.gap(320, 3, 12) < TimelineSpacing.gap(900, 3, 12));
        assertEquals(0f, TimelineSpacing.gap(0, 3, 12), 0f);
    }
}
