package app.ramblepodcast.ui.player;

import android.media.session.PlaybackState;

import app.ramblepodcast.playback.ListeningProgress;

/** Decide whether to show the player, without changing the transport state. */
final class PlayerLaunchRule {
    private PlayerLaunchRule() {}

    /** One chance to open the player per fresh screen, independent of service reconnects. */
    static final class Entry {
        private boolean pending;

        Entry(boolean restored) {
            pending = !restored;
        }

        boolean consume() {
            boolean allowed = pending;
            pending = false;
            return allowed;
        }

        void cancel() {
            pending = false;
        }
    }

    static boolean shouldOpen(int state, long position, boolean finished, boolean dismissed) {
        if (dismissed) return false;
        return state == PlaybackState.STATE_PLAYING
                || (state == PlaybackState.STATE_PAUSED
                        && ListeningProgress.inProgress(position, finished));
    }
}
