package app.ramblepodcast.ui.player

import app.ramblepodcast.R
import app.ramblepodcast.data.Feed
import app.ramblepodcast.data.Store
import app.ramblepodcast.playback.ListeningProgress
import app.ramblepodcast.ui.common.Art

import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@Composable
internal fun MiniPlayerBar(
    store: Store,
    isPlaying: Boolean,
    ep: Feed.Episode,
    progress: Float?,
    modifier: Modifier,
    onOpen: (() -> Unit)?,
    onToggle: (() -> Unit)?,
    onDismiss: (() -> Unit)? = null,
) {
    Surface(tonalElevation = 4.dp, modifier = modifier) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(
                Modifier.padding(top = 6.dp)
                    .size(28.dp, 3.dp)
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .45f))
            )
            Row(
                Modifier.fillMaxWidth()
                    .padding(start = 10.dp, end = 10.dp, top = 3.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val label =
                    if (onOpen != null)
                        Modifier.clickable(onClickLabel = "Open player", onClick = onOpen)
                    else Modifier
                Art(store, ep.artwork, Modifier.size(42.dp).then(label), ep.artworkUrls)
                Column(
                    Modifier.weight(1f).then(label).padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text(
                        ep.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                PlayerRingButton(isPlaying, progress, { onToggle?.invoke() })
                IconButton(
                    onClick = { onDismiss?.invoke() },
                    enabled = onDismiss != null || onOpen == null,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_close_mini_player),
                        contentDescription = "Stop playback and close player",
                    )
                }
            }
        }
    }
}

@Composable
internal fun PlayerRingButton(isPlaying: Boolean, progress: Float?, onToggle: () -> Unit) {
    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
        if (progress != null)
            CircularProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxSize().clearAndSetSemantics {},
                strokeWidth = 3.dp,
                trackColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .20f),
            )
        FilledTonalIconButton(
            onClick = onToggle,
            modifier =
                Modifier.size(40.dp).semantics {
                    if (progress != null) stateDescription = "${(progress*100).toInt()}% listened"
                },
        ) {
            Icon(
                painterResource(
                    if (isPlaying) R.drawable.ic_episode_pause else R.drawable.ic_episode_play
                ),
                contentDescription = if (isPlaying) "Pause" else "Play",
            )
        }
    }
}

@Composable
internal fun miniPlayerProgress(
    store: Store,
    player: PhonePlayback,
    ep: Feed.Episode?,
    revision: Int,
): Float? {
    if (ep == null) return null
    val playbackNow = player.playback
    val duration =
        player.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.takeIf { it > 0 }
            ?: remember(ep.id, revision) { store.duration(ep.id) }.takeIf { it > 0 }
            ?: ep.durationMs
    if (duration <= 0) return null
    val stored = remember(ep.id, revision) { store.position(ep.id) }
    fun calculate(): Float {
        val tracked = playbackNow?.takeIf { it.position >= 0 }
        return ListeningProgress.fraction(
            tracked?.position ?: stored,
            duration,
            if (tracked?.state == PlaybackState.STATE_PLAYING)
                SystemClock.elapsedRealtime() - tracked.lastPositionUpdateTime
            else 0,
            tracked?.playbackSpeed ?: 0f,
        )
    }
    val moving = playbackNow?.state == PlaybackState.STATE_PLAYING
    var live by remember(ep.id, playbackNow, duration, stored) { mutableFloatStateOf(calculate()) }
    LaunchedEffect(ep.id, playbackNow, duration, moving, stored) {
        while (moving) {
            delay(750)
            live = calculate()
        }
    }
    return if (moving) live else calculate()
}
