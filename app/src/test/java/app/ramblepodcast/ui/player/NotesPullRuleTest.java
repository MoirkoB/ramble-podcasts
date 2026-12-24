package app.ramblepodcast.ui.player;

import static org.junit.Assert.*;

import org.junit.Test;

public final class NotesPullRuleTest {
    @Test
    public void onlyAnOpenPanelAtTheTopCanStartTheGesture() {
        assertTrue(NotesPullRule.canStart(0, 0, true));
        assertFalse(NotesPullRule.canStart(0, 1, true));
        assertFalse(NotesPullRule.canStart(1, 0, true));
        assertFalse(NotesPullRule.canStart(0, 0, false));
    }

    @Test
    public void capturesOnlyDownwardMotionAtDirectionLock() {
        assertEquals(NotesPullRule.WAIT, NotesPullRule.classify(3, 5, 8));
        assertEquals(NotesPullRule.PULL, NotesPullRule.classify(3, 15, 8));
        assertEquals(NotesPullRule.SCROLL, NotesPullRule.classify(2, -15, 8));
        assertEquals(NotesPullRule.SCROLL, NotesPullRule.classify(20, 10, 8));
        assertEquals(NotesPullRule.SCROLL, NotesPullRule.classify(12, 12, 8));
    }

    @Test
    public void aSmallOrReversedPullDoesNotDismiss() {
        assertFalse(NotesPullRule.shouldClose(28, 1));
        assertFalse(NotesPullRule.shouldClose(-10, 1));
        assertFalse(NotesPullRule.shouldClose(50, 2));
        assertTrue(NotesPullRule.shouldClose(68, 2));
    }
}
