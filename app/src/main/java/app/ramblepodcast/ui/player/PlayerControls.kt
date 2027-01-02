@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
)

package app.ramblepodcast.ui.player

import android.media.session.PlaybackState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import app.ramblepodcast.R
import app.ramblepodcast.data.Feed
import app.ramblepodcast.data.Store
import app.ramblepodcast.playback.ListeningProgress
import app.ramblepodcast.playback.PodcastSpeed
import kotlin.math.roundToInt

@Composable
internal fun SpeedControl(current: Float, onDismiss: () -> Unit, save: (Float) -> Unit) {
    var value by remember { mutableFloatStateOf(current.coerceIn(.75f, 2.5f)) }
    val presets = remember { PodcastSpeed.presets().toList() }
    AlertDialog(
        onDismissRequest = onDismiss,
        // Five genuine touch targets fit in one row on ordinary phone and cover
        // windows. Very narrow windows/large fonts can scroll the same row.
        modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth(.94f),
        properties = DialogProperties(usePlatformDefaultWidth = false),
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
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val gap = 3.dp
                    val minimumCell = maxOf(48.dp, (38f * LocalDensity.current.fontScale + 10f).dp)
                    val rowWidth =
                        maxOf(maxWidth, minimumCell * presets.size + gap * (presets.size - 1))
                    val cellWidth = (rowWidth - gap * (presets.size - 1)) / presets.size
                    Row(
                        Modifier.fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .width(rowWidth)
                            .selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(gap),
                    ) {
                        presets.forEach { step ->
                            val selected = kotlin.math.abs(value - step) < .02f
                            val colors = MaterialTheme.colorScheme
                            Surface(
                                modifier =
                                    Modifier.width(cellWidth)
                                        .heightIn(min = 48.dp)
                                        .selectable(
                                            selected,
                                            role = Role.RadioButton,
                                            onClick = { value = step },
                                        ),
                                shape = RoundedCornerShape(12.dp),
                                color =
                                    if (selected) colors.secondaryContainer else Color.Transparent,
                                contentColor =
                                    if (selected) colors.onSecondaryContainer else colors.onSurface,
                                border =
                                    if (selected) null
                                    else BorderStroke(1.dp, colors.outlineVariant),
                            ) {
                                Box(
                                    Modifier.padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        speedLabel(step) + "×",
                                        maxLines = 1,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight =
                                            if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    )
                                }
                            }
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
internal fun CollapsePlayerButton(
    onCollapse: () -> Unit,
    modifier: Modifier = Modifier,
    coverStyle: Boolean = false,
) {
    if (coverStyle) {
        FilledTonalIconButton(onClick = onCollapse, modifier = modifier.size(48.dp)) {
            Icon(
                painterResource(R.drawable.ic_player_collapse),
                contentDescription = "Collapse player",
            )
        }
    } else
        IconButton(onClick = onCollapse, modifier = modifier.size(48.dp)) {
            Icon(
                painterResource(R.drawable.ic_player_collapse),
                contentDescription = "Collapse player",
            )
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
    previewChapter: String,
    onDrag: (Float) -> Unit,
    onSeek: () -> Unit,
    compact: Boolean,
    denseTransport: Boolean = false,
    coverThumb: Boolean = false,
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
            Box(Modifier.fillMaxWidth()) {
                Slider(
                    value = if (dragging) drag else seekRange.fraction(position),
                    onValueChange = onDrag,
                    onValueChangeFinished = onSeek,
                    enabled = enabled,
                    modifier =
                        Modifier.fillMaxWidth().semantics {
                            contentDescription =
                                if (seekRange.chapterIndex >= 0) "Chapter progress"
                                else "Playback progress"
                        },
                    thumb = {
                        Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
                            val ink = MaterialTheme.colorScheme.primary
                            Box(
                                Modifier.size(if (dragging) 18.dp else 14.dp)
                                    .background(
                                        ink.copy(alpha = if (enabled) 1f else .38f),
                                        CircleShape,
                                    )
                            )
                        }
                    },
                    track = { sliderState ->
                        ChapterSeekTrack(sliderState, chapterMarkers, enabled)
                    },
                )
                if (dragging) {
                    val time = clock(seekRange.elapsedMs(seekRange.absolutePosition(drag)))
                    SeekBubble(
                        drag,
                        if (previewChapter.isBlank()) time else "$time · $previewChapter",
                    )
                }
            }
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
            SkipControl(false, isCurrent, denseTransport, coverThumb) {
                player.controller?.transportControls?.rewind()
            }
            FilledIconButton(
                shape = RoundedCornerShape(24),
                onClick = { if (isCurrent) player.toggle() else player.play(ep) },
                enabled = player.controller != null,
                modifier =
                    Modifier.size(
                        if (coverThumb) 58.dp
                        else if (denseTransport) 48.dp else if (compact) 54.dp else 68.dp
                    ),
            ) {
                Icon(
                    painterResource(
                        if (playingNow) R.drawable.ic_episode_pause else R.drawable.ic_episode_play
                    ),
                    contentDescription = if (playingNow) "Pause" else "Play",
                    modifier = Modifier.size(30.dp),
                )
            }
            SkipControl(true, isCurrent, denseTransport, coverThumb) {
                player.controller?.transportControls?.fastForward()
            }
        }
    }
}

@Composable
private fun SkipControl(
    forward: Boolean,
    enabled: Boolean,
    dense: Boolean,
    coverThumb: Boolean,
    action: () -> Unit,
) {
    val seconds = if (forward) 30 else 15
    val label = if (forward) "Forward 30 seconds" else "Back 15 seconds"
    val ink = MaterialTheme.colorScheme.primary.copy(alpha = if (enabled) 1f else .38f)
    IconButton(
        onClick = action,
        enabled = enabled,
        modifier =
            Modifier.size(if (dense) 48.dp else 56.dp)
                .then(
                    if (coverThumb)
                        Modifier.background(
                            MaterialTheme.colorScheme.secondaryContainer,
                            CircleShape,
                        )
                    else Modifier
                )
                .semantics { contentDescription = label },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(if (dense) 32.dp else 38.dp)) {
                val sign = if (forward) 1f else -1f
                val weight = 2.dp.toPx()
                val radius = size.width * .42f
                val tip = Offset(center.x, center.y - radius)
                drawArc(
                    ink,
                    -90f,
                    -sign * 260f,
                    false,
                    topLeft = Offset(center.x - radius, tip.y),
                    size = androidx.compose.ui.geometry.Size(radius * 2, radius * 2),
                    style = Stroke(weight, cap = StrokeCap.Round),
                )
                for (dy in listOf(-1f, 1f)) {
                    drawLine(
                        ink,
                        tip,
                        tip + Offset(-sign * 4.dp.toPx(), dy * 2.5.dp.toPx()),
                        weight,
                        StrokeCap.Round,
                    )
                }
            }
            Text(
                seconds.toString(),
                Modifier.clearAndSetSemantics {},
                color = ink,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun SeekBubble(fraction: Float, label: String) {
    val provider =
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val f = if (layoutDirection == LayoutDirection.Rtl) 1f - fraction else fraction
                val x =
                    anchorBounds.left + (anchorBounds.width * f).roundToInt() -
                        popupContentSize.width / 2
                val y = anchorBounds.top - popupContentSize.height
                return IntOffset(
                    x.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
                    y.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0)),
                )
            }
        }
    Popup(popupPositionProvider = provider) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ) {
            Text(
                label,
                Modifier.widthIn(max = 300.dp).padding(horizontal = 12.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ChapterSeekTrack(state: SliderState, chapters: List<Float>, enabled: Boolean) {
    val colors = MaterialTheme.colorScheme
    val active = if (enabled) colors.primary else colors.onSurface.copy(alpha = .38f)
    val inactive = colors.primary.copy(alpha = if (enabled) .30f else .12f)
    Canvas(Modifier.fillMaxWidth().height(6.dp)) {
        val width = size.width
        val played = state.value.coerceIn(0f, 1f) * width
        val rtl = layoutDirection == LayoutDirection.Rtl
        val margins = TimelineSpacing.gap(width, density, chapters.size)
        val marginsForCorners = margins * .65f
        fun part(start: Float, end: Float, filled: Boolean) {
            if (end <= start) return
            val rounding =
                minOf(
                    size.height / 2,
                    (end - start) / 2,
                    if (chapters.isEmpty()) size.height / 2 else marginsForCorners,
                )
            drawRoundRect(
                if (filled) active else inactive,
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(rounding, rounding),
                topLeft = Offset(if (rtl) width - end else start, 0f),
                size = androidx.compose.ui.geometry.Size(end - start, size.height),
            )
        }
        var start = 0f
        // Suppress subpixel divisions without changing chapter navigation or seek times.
        for (marker in chapters) {
            val x = marker * width
            if (x - start < margins + 1f || width - x < margins + 1f) continue
            val end = x - margins / 2
            part(start, minOf(end, played), true)
            part(maxOf(start, played), end, false)
            start = x + margins / 2
        }
        part(start, played, true)
        part(maxOf(start, played), width, false)
    }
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
    coverStyle: Boolean = false,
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
        val speedModifier =
            Modifier.heightIn(min = 48.dp).semantics {
                contentDescription = "Playback speed: $rate"
            }
        val speedContent: @Composable RowScope.() -> Unit = {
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
        if (coverStyle)
            FilledTonalButton(
                onClick = onSpeed,
                modifier = speedModifier,
                colors =
                    ButtonDefaults.filledTonalButtonColors(
                        contentColor = MaterialTheme.colorScheme.primary
                    ),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                content = speedContent,
            )
        else
            TextButton(
                onClick = onSpeed,
                modifier = speedModifier,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                content = speedContent,
            )
        if (downloadable) {
            if (status == Store.PENDING) {
                DownloadProgressAction(downloadProgress, onRemove, coverStyle)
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
                    coverStyle = coverStyle,
                )
            }
        }
    }
}

@Composable
private fun DownloadProgressAction(progress: Float?, onCancel: () -> Unit, coverStyle: Boolean) {
    val colors = MaterialTheme.colorScheme
    val ring = Modifier.size(32.dp).clearAndSetSemantics {}
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text("Cancel download") } },
        state = rememberTooltipState(),
    ) {
        IconButton(
            onClick = onCancel,
            modifier =
                Modifier.size(48.dp)
                    .then(
                        if (coverStyle) Modifier.background(colors.secondaryContainer, CircleShape)
                        else Modifier
                    )
                    .semantics {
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
    coverStyle: Boolean = false,
) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState(),
    ) {
        if (coverStyle)
            FilledTonalIconButton(
                onClick = action,
                enabled = enabled,
                colors =
                    IconButtonDefaults.filledTonalIconButtonColors(
                        contentColor = MaterialTheme.colorScheme.primary
                    ),
            ) {
                Icon(painterResource(icon), contentDescription = label)
            }
        else if (active)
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
