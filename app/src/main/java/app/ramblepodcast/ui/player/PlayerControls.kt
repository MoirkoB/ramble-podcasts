@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
)

package app.ramblepodcast.ui.player

import app.ramblepodcast.R
import app.ramblepodcast.data.Feed
import app.ramblepodcast.data.Store
import app.ramblepodcast.playback.ListeningProgress

import android.media.session.PlaybackState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

@Composable
internal fun SpeedControl(current: Float, onDismiss: () -> Unit, save: (Float) -> Unit) {
    var value by remember { mutableFloatStateOf(current.coerceIn(.75f, 2.5f)) }
    val presets = listOf(.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Playback speed") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(speedLabel(value) + "×", style = MaterialTheme.typography.headlineSmall)
                Slider(
                    value = value,
                    onValueChange = { value = it },
                    valueRange = .75f..2.5f,
                    steps = 34,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("0.75×", style = MaterialTheme.typography.labelSmall)
                    Text("2.50×", style = MaterialTheme.typography.labelSmall)
                }
                presets.chunked(3).forEach { group ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        group.forEach { step ->
                            FilterChip(
                                selected = kotlin.math.abs(value - step) < .02f,
                                onClick = { value = step },
                                label = { Text(speedLabel(step) + "×") },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { save(value) }) { Text("Apply") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun CollapsePlayerButton(onCollapse: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(onClick = onCollapse, modifier = modifier.size(48.dp)) {
        Icon(painterResource(R.drawable.ic_player_collapse), contentDescription = "Collapse player")
    }
}

@Composable
internal fun PlayerPanel(
    player: PhonePlayback,
    modifier: Modifier,
    ep: Feed.Episode,
    isCurrent: Boolean,
    position: Long,
    seekRange: ChapterTimeline.SeekRange,
    dragging: Boolean,
    drag: Float,
    playingNow: Boolean,
    selectedSpeed: Float,
    chapterMarkers: List<Float>,
    onDrag: (Float) -> Unit,
    onSeek: () -> Unit,
    compact: Boolean,
) {
    val duration = seekRange.durationMs()
    val actualSpeed =
        player.playback
            ?.takeIf { isCurrent && it.state == PlaybackState.STATE_PLAYING }
            ?.playbackSpeed
            ?.takeIf { it.isFinite() && it > 0f } ?: selectedSpeed
    Column(
        modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (compact) 0.dp else 4.dp),
    ) {
        if (duration > 0) {
            val enabled = player.controller != null
            Slider(
                value = if (dragging) drag else seekRange.fraction(position),
                onValueChange = onDrag,
                onValueChangeFinished = onSeek,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth().semantics {
                    contentDescription =
                        if (seekRange.chapterIndex >= 0) "Chapter progress" else "Playback progress"
                },
                track = { sliderState -> ChapterSeekTrack(sliderState, chapterMarkers, enabled) },
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 5.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val here =
                    if (dragging) seekRange.elapsedMs(seekRange.absolutePosition(drag))
                    else seekRange.elapsedMs(position)
                Text(clock(here), style = MaterialTheme.typography.labelMedium)
                Text(
                    "−" + clock(ListeningProgress.remainingAtSpeed(duration, here, actualSpeed)),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = if (compact) 2.dp else 5.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                onClick = { player.controller?.transportControls?.rewind() },
                enabled = isCurrent,
            ) {
                Icon(painterResource(android.R.drawable.ic_media_rew), null, Modifier.size(20.dp))
                Spacer(Modifier.width(5.dp))
                Text("−15s")
            }
            FilledIconButton(
                onClick = { if (isCurrent) player.toggle() else player.play(ep) },
                enabled = player.controller != null,
                modifier = Modifier.size(if (compact) 54.dp else 68.dp),
            ) {
                Icon(
                    painterResource(
                        if (playingNow) R.drawable.ic_episode_pause else R.drawable.ic_episode_play
                    ),
                    contentDescription = if (playingNow) "Pause" else "Play",
                    modifier = Modifier.size(30.dp),
                )
            }
            TextButton(
                onClick = { player.controller?.transportControls?.fastForward() },
                enabled = isCurrent,
            ) {
                Text("+30s")
                Spacer(Modifier.width(5.dp))
                Icon(painterResource(android.R.drawable.ic_media_ff), null, Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun ChapterSeekTrack(state: SliderState, chapters: List<Float>, enabled: Boolean) {
    val colors = MaterialTheme.colorScheme
    val pastMark =
        if (enabled) colors.onPrimary.copy(alpha = .78f) else colors.onSurface.copy(alpha = .34f)
    val upcomingMark = if (enabled) colors.onSurfaceVariant.copy(alpha = .82f) else pastMark
    val markerLayer =
        if (chapters.isEmpty()) Modifier
        else
            Modifier.drawWithCache {
                val stroke = 1.4.dp.toPx()
                val spacing = 4.dp.toPx()
                val endpointMargin = 2.dp.toPx()
                val y = size.height / 2
                val halfTick = size.height * .25f
                val rtl = layoutDirection == LayoutDirection.Rtl
                var previous = -spacing
                val marks =
                    chapters.mapNotNull { fraction ->
                        val offset = fraction * size.width
                        if (
                            offset < endpointMargin ||
                                offset > size.width - endpointMargin ||
                                offset - previous < spacing
                        )
                            null
                        else {
                            previous = offset
                            fraction to if (rtl) size.width - offset else offset
                        }
                    }
                onDrawWithContent {
                    drawContent()
                    val position = state.value
                    for ((fraction, x) in marks) {
                        drawLine(
                            if (fraction <= position) pastMark else upcomingMark,
                            Offset(x, y - halfTick),
                            Offset(x, y + halfTick),
                            stroke,
                            StrokeCap.Round,
                        )
                    }
                }
            }
    SliderDefaults.Track(sliderState = state, modifier = markerLayer, enabled = enabled)
}

@Composable
internal fun PlayerTopActions(
    onDownload: () -> Unit,
    status: Int,
    selectedSpeed: Float,
    onSpeed: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    onSwap: (() -> Unit)? = null,
    downloadable: Boolean = true,
    downloadProgress: Float? = null,
) {
    Row(
        modifier = modifier.height(48.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onSwap != null) {
            IconButton(onClick = onSwap, modifier = Modifier.size(48.dp)) {
                Icon(painterResource(R.drawable.ic_player_swap), "Swap player and episode details")
            }
        }
        val rate = speedLabel(selectedSpeed) + "×"
        TextButton(
            onClick = onSpeed,
            modifier =
                Modifier.heightIn(min = 48.dp).semantics {
                    contentDescription = "Playback speed: $rate"
                },
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Icon(
                painterResource(R.drawable.ic_player_speed),
                contentDescription = null,
                modifier = Modifier.size(21.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                rate,
                Modifier.clearAndSetSemantics {},
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (downloadable) {
            if (status == Store.PENDING) {
                DownloadProgressAction(downloadProgress, onRemove)
            } else {
                PlayerAction(
                    when (status) {
                        Store.DOWNLOADED -> R.drawable.ic_player_downloaded
                        Store.FAILED -> R.drawable.ic_player_retry
                        else -> R.drawable.ic_player_download
                    },
                    when (status) {
                        Store.DOWNLOADED -> "Remove download"
                        Store.FAILED -> "Retry download"
                        else -> "Download episode"
                    },
                    status == Store.DOWNLOADED,
                    if (status == Store.DOWNLOADED) onRemove else onDownload,
                )
            }
        }
    }
}

@Composable
private fun DownloadProgressAction(progress: Float?, onCancel: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val ring = Modifier.size(32.dp).clearAndSetSemantics {}
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text("Cancel download") } },
        state = rememberTooltipState(),
    ) {
        IconButton(
            onClick = onCancel,
            modifier = Modifier.size(48.dp).semantics {
                stateDescription =
                    if (progress == null) "Download in progress"
                    else "${(progress * 100).toInt()}% downloaded"
            },
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (progress == null) {
                    CircularProgressIndicator(
                        modifier = ring,
                        color = colors.primary,
                        strokeWidth = 2.5.dp,
                        trackColor = colors.onSurfaceVariant.copy(alpha = .2f),
                    )
                } else {
                    CircularProgressIndicator(
                        progress = { progress },
                        modifier = ring,
                        color = colors.primary,
                        strokeWidth = 2.5.dp,
                        trackColor = colors.onSurfaceVariant.copy(alpha = .2f),
                    )
                }
                Icon(
                    painterResource(R.drawable.ic_player_download_stop),
                    contentDescription = "Cancel download",
                    modifier = Modifier.size(14.dp),
                    tint = colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun PlayerAction(
    icon: Int,
    label: String,
    active: Boolean,
    action: () -> Unit,
    enabled: Boolean = true,
) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState(),
    ) {
        if (active)
            FilledTonalIconButton(onClick = action, enabled = enabled) {
                Icon(painterResource(icon), contentDescription = label)
            }
        else
            IconButton(onClick = action, enabled = enabled) {
                Icon(
                    painterResource(icon),
                    contentDescription = label,
                    tint =
                        if (enabled) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.onSurface.copy(alpha = .38f),
                )
            }
    }
}

private fun speedLabel(speed: Float): String =
    String.format(java.util.Locale.ROOT, "%.2f", speed).trimEnd('0').trimEnd('.')

internal fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600)
        String.format(java.util.Locale.ROOT, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
    else String.format(java.util.Locale.ROOT, "%d:%02d", s / 60, s % 60)
}
