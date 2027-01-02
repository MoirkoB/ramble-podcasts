package app.ramblepodcast.ui.player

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.ramblepodcast.R
import app.ramblepodcast.data.Feed
import app.ramblepodcast.data.Store
import app.ramblepodcast.playback.ListeningProgress
import app.ramblepodcast.ui.common.Art
import app.ramblepodcast.ui.common.EpisodeArtworkTheme
import app.ramblepodcast.ui.common.remainingLabel
import kotlin.math.roundToLong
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
    subtitle: String = "",
    remaining: String = "",
) {
    EpisodeArtworkTheme(store, ep) {
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer,
            modifier = modifier.fillMaxWidth(),
        ) {
            Column(
                Modifier.fillMaxWidth().navigationBarsPadding(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(
                    Modifier.padding(top = 6.dp)
                        .size(36.dp, 4.dp)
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
                    Art(store, ep.artwork, Modifier.size(46.dp).then(label), ep.artworkUrls)
                    Column(
                        Modifier.weight(1f).then(label).padding(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Text(
                            ep.title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (subtitle.isNotBlank() || remaining.isNotBlank()) {
                            BoxWithConstraints(Modifier.fillMaxWidth()) {
                                val compact =
                                    maxWidth.value /
                                        androidx.compose.ui.platform.LocalDensity.current
                                            .fontScale < 180f
                                val timeText =
                                    if (compact) remaining.removeSuffix(" in book") else remaining
                                val ink =
                                    MaterialTheme.colorScheme.onSecondaryContainer.copy(
                                        alpha = .85f
                                    )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (subtitle.isNotBlank())
                                        Text(
                                            subtitle,
                                            Modifier.weight(1f, fill = false),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = ink,
                                        )
                                    if (subtitle.isNotBlank() && timeText.isNotBlank())
                                        Text(
                                            " · ",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = ink,
                                        )
                                    if (timeText.isNotBlank())
                                        Text(
                                            timeText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = ink,
                                        )
                                }
                            }
                        }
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
}

/** Compact artwork-led player in the unfolded library's subscription pane. */
@Composable
internal fun SidebarMiniPlayer(
    store: Store,
    isPlaying: Boolean,
    ep: Feed.Episode,
    progress: Float?,
    modifier: Modifier,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
    onDismiss: (() -> Unit)?,
    subtitle: String,
    remaining: String,
) {
    EpisodeArtworkTheme(store, ep) {
        val scheme = MaterialTheme.colorScheme
        Surface(
            modifier = modifier,
            shape = RoundedCornerShape(14.dp),
            color = scheme.secondaryContainer,
            contentColor = scheme.onSecondaryContainer,
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val compact = maxWidth < 240.dp
                val width = maxWidth
                val artMax = width * if (compact) .48f else .60f
                val open = Modifier.clickable(onClickLabel = "Open player", onClick = onOpen)
                Column(
                    Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // The drag handle and dismissal are overlaid so neither takes
                    // a full row away from the artwork, but their hit targets stay usable.
                    Spacer(Modifier.height(14.dp))
                    BoxWithConstraints(
                        Modifier.weight(1f).fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        val artSize = minOf(maxHeight, maxWidth, artMax)
                        if (artSize > 0.dp)
                            Art(
                                store,
                                ep.artwork,
                                Modifier.size(artSize).then(open),
                                ep.artworkUrls,
                            )
                    }
                    Column(
                        Modifier.fillMaxWidth().then(open),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            ep.title,
                            maxLines = if (compact) 1 else 2,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                        )
                        val ink = scheme.onSecondaryContainer.copy(alpha = .85f)
                        if (subtitle.isNotBlank())
                            Text(
                                subtitle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall,
                                color = ink,
                                textAlign = TextAlign.Center,
                            )
                        if (remaining.isNotBlank())
                            Text(
                                remaining,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall,
                                color = ink,
                                textAlign = TextAlign.Center,
                            )
                    }
                    Spacer(Modifier.height(4.dp))
                    PlayerRingButton(isPlaying, progress, onToggle)
                }
                Box(
                    Modifier.align(Alignment.TopCenter)
                        .size(width = 64.dp, height = 48.dp)
                        .then(open),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Spacer(
                        Modifier.padding(top = 7.dp)
                            .size(36.dp, 4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(scheme.onSecondaryContainer.copy(alpha = .45f))
                    )
                }
                IconButton(
                    onClick = { onDismiss?.invoke() },
                    enabled = onDismiss != null,
                    modifier = Modifier.align(Alignment.TopEnd),
                ) {
                    Icon(
                        painterResource(R.drawable.ic_close_mini_player),
                        "Stop playback and close player",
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
                modifier = Modifier.size(44.dp).clearAndSetSemantics {},
                strokeWidth = 3.dp,
                trackColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .20f),
            )
        IconButton(
            onClick = onToggle,
            modifier =
                Modifier.size(48.dp).semantics {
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

@Composable
internal fun miniPlayerSubtitle(
    store: Store,
    ep: Feed.Episode?,
    progress: Float?,
    revision: Int,
    chapterRevision: Int,
): Pair<String, String> {
    if (ep == null) return "" to ""
    val duration =
        remember(ep.id, revision) { store.duration(ep.id).takeIf { it > 0 } ?: ep.durationMs }
    val position =
        if (progress != null && duration > 0) (progress.toDouble() * duration).roundToLong()
        else remember(ep.id, revision) { store.position(ep.id) }
    val book = Store.isAudiobook(ep.id)
    val subtitle =
        if (book) {
            val chapters = rememberChapters(store, ep, chapterRevision).chapters
            val index = ChapterTimeline.currentIndex(chapters, position)
            if (index >= 0) chapters[index].title.ifBlank { "Chapter ${index + 1}" } else ep.author
        } else remember(ep.id, revision) { store.episodeShowName(ep.id) }
    val remaining = remainingLabel(duration, position.coerceAtLeast(1L), book)
    return subtitle to remaining
}
