package app.ramblepodcast.ui.player;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.media.session.PlaybackState;

import org.junit.Test;

public final class PlayerLaunchRuleTest {
    @Test
    public void allowsOnlyTheFirstConnectionOnAFreshLaunch() {
        PlayerLaunchRule.Entry entry = new PlayerLaunchRule.Entry(false);
        assertTrue(entry.consume());
        assertFalse(entry.consume()); // A later connection after switching back.
    }

    @Test
    public void neverAutoOpensOnActivityRestoration() {
        assertFalse(new PlayerLaunchRule.Entry(true).consume());
    }

    @Test
    public void leavingBeforeConnectionAlsoPreventsAutoOpenOnReturn() {
        PlayerLaunchRule.Entry entry = new PlayerLaunchRule.Entry(false);
        entry.cancel();
        assertFalse(entry.consume());
    }

    @Test
    public void opensPlayingAndPausedInProgressEpisodes() {
        assertTrue(PlayerLaunchRule.shouldOpen(PlaybackState.STATE_PLAYING, 0, false, false));
        assertTrue(PlayerLaunchRule.shouldOpen(PlaybackState.STATE_PAUSED, 15_000, false, false));
    }

    @Test
    public void doesNotOpenPausedEpisodesThatHaventStartedOrAreFinished() {
        assertFalse(PlayerLaunchRule.shouldOpen(PlaybackState.STATE_PAUSED, 0, false, false));
        assertFalse(PlayerLaunchRule.shouldOpen(PlaybackState.STATE_PAUSED, -1, false, false));
        assertFalse(PlayerLaunchRule.shouldOpen(PlaybackState.STATE_PAUSED, 180_000, true, false));
    }

    @Test
    public void respectsStopAndDismissal() {
        assertFalse(PlayerLaunchRule.shouldOpen(PlaybackState.STATE_STOPPED, 15_000, false, false));
        assertFalse(PlayerLaunchRule.shouldOpen(PlaybackState.STATE_PAUSED, 15_000, false, true));
    }
}
