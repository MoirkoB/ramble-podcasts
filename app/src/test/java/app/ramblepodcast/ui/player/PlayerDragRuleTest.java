package app.ramblepodcast.ui.player;

import static org.junit.Assert.*;

import org.junit.Test;

public final class PlayerDragRuleTest {
    @Test
    public void tracksFingerInBothDirectionsAndStopsAtAnchors() {
        assertEquals(.25f, PlayerDragRule.advance(0f, -225f, 900f), .0001f);
        assertEquals(.15f, PlayerDragRule.advance(.25f, 90f, 900f), .0001f);
        assertEquals(1f, PlayerDragRule.advance(.25f, -3000f, 900f), 0f);
        assertEquals(0f, PlayerDragRule.advance(.25f, 1000f, 900f), 0f);
        assertEquals(.25f, PlayerDragRule.advance(.25f, 100f, 0f), 0f);
    }

    @Test
    public void settlesOpenOnlyAfterAnIntentionalPullOrFling() {
        assertFalse(PlayerDragRule.shouldOpen(.087f, 0f, 1000f, 2f));
        assertTrue(PlayerDragRule.shouldOpen(.09f, 0f, 1000f, 2f));
        assertTrue(PlayerDragRule.shouldOpen(.03f, -1500f, 1000f, 2f));
        assertFalse(PlayerDragRule.shouldOpen(.01f, -1500f, 1000f, 2f));
        assertFalse(PlayerDragRule.shouldOpen(.4f, 1500f, 1000f, 2f));
        assertFalse(PlayerDragRule.shouldOpen(.4f, 0f, 0f, 2f));
    }
}
