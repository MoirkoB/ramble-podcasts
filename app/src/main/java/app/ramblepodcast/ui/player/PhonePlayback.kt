package app.ramblepodcast.ui.player

import app.ramblepodcast.data.Feed
import app.ramblepodcast.data.Store
import app.ramblepodcast.playback.Playback

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.Bundle
import androidx.compose.runtime.*

/** Activity-scoped connection to the service. Only the service owns the audio player. */
internal class PhonePlayback(context: Context, private val store: Store, restored: Boolean) {
    var controller by mutableStateOf<MediaController?>(null)
        private set

    var metadata by mutableStateOf<MediaMetadata?>(null)
        private set

    var playback by mutableStateOf<PlaybackState?>(null)
        private set

    var startupPlayerId by mutableStateOf<String?>(null)
        private set

    private val playerLaunchEntry = PlayerLaunchRule.Entry(restored)

    private val controls =
        object : MediaController.Callback() {
            override fun onMetadataChanged(value: MediaMetadata?) {
                metadata = value
            }

            override fun onPlaybackStateChanged(value: PlaybackState?) {
                playback = value
            }
        }

    private val browser =
        MediaBrowser(
            context,
            ComponentName(context, Playback::class.java),
            object : MediaBrowser.ConnectionCallback() {
                override fun onConnected() = attachController(context)

                override fun onConnectionSuspended() = releaseController()

                override fun onConnectionFailed() = releaseController()
            },
            null,
        )

    private fun attachController(context: Context) {
        controller?.unregisterCallback(controls)
        controller =
            MediaController(context, browser.sessionToken).also {
                metadata = it.metadata
                playback = it.playbackState
                it.registerCallback(controls)
            }
        if (playerLaunchEntry.consume()) {
            startupPlayerId =
                metadata
                    ?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)
                    ?.takeIf(::shouldOpenPlayerOnEntry)
        }
    }

    private fun releaseController() {
        controller?.unregisterCallback(controls)
        controller = null
    }

    fun connect() {
        if (!browser.isConnected) browser.connect()
    }

    fun disconnect() {
        playerLaunchEntry.cancel()
        startupPlayerId = null
        releaseController()
        browser.disconnect()
    }

    fun consumeStartupPlayerId(): String? = startupPlayerId.also { startupPlayerId = null }

    fun shouldOpenPlayerOnEntry(id: String): Boolean {
        if (
            !store.openPlayerOnLaunch() ||
                metadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID) != id ||
                store.find(id) == null
        )
            return false
        val state = playback ?: return false
        val position = state.position.takeIf { it >= 0 } ?: store.position(id)
        return PlayerLaunchRule.shouldOpen(
            state.state,
            position,
            store.listened(id),
            store.miniPlayerDismissed(id),
        )
    }

    fun play(ep: Feed.Episode) {
        controller?.transportControls?.playFromMediaId(ep.id, null)
    }

    fun toggle() {
        val controls = controller?.transportControls ?: return
        if (playing()) controls.pause() else controls.play()
    }

    fun playing(): Boolean =
        when (playback?.state) {
            PlaybackState.STATE_PLAYING,
            PlaybackState.STATE_BUFFERING -> true
            else -> false
        }

    fun jump(ep: Feed.Episode, position: Long, isCurrent: Boolean) {
        val controls = controller?.transportControls ?: return
        if (isCurrent) controls.seekTo(position)
        else controls.playFromMediaId(ep.id, Bundle().apply { putLong("startMs", position) })
    }

    /** Bind dismissal to the displayed episode so an old tap cannot stop the next one. */
    fun dismissAction(episodeId: String): (() -> Unit)? {
        val active = controller ?: return null
        return {
            val extras =
                Bundle().apply { putString(MediaMetadata.METADATA_KEY_MEDIA_ID, episodeId) }
            active.transportControls.sendCustomAction(Playback.DISMISS_MINI_ACTION, extras)
        }
    }
}
