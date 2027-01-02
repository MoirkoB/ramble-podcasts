package app.ramblepodcast.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ramblepodcast.data.Feed
import app.ramblepodcast.data.Store
import app.ramblepodcast.ui.common.Art
import kotlin.math.roundToInt

@Composable
internal fun FullEpisodePlayer(
    store: Store,
    modifier: Modifier,
    swipe: Modifier,
    scrollSwipe: Modifier,
    ep: Feed.Episode,
    warning: String,
    chapterTitle: String,
    artClick: Modifier,
    byline: String,
    showChapters: () -> Unit,
    forceStacked: Boolean = false,
    flex: PlayerFlexSplit? = null,
    wideFlex: Boolean = false,
    controls: @Composable () -> Unit,
) {
    BoxWithConstraints(modifier) {
        val sideBySide = !forceStacked && maxWidth > maxHeight && maxWidth >= 480.dp
        val compact = maxHeight < 355.dp
        val breathingRoom =
            if (sideBySide || forceStacked) 0.dp
            else ((maxHeight - 500.dp) * .14f).coerceIn(0.dp, 44.dp) * (1f - (flex?.progress ?: 0f))
        val metadata: @Composable () -> Unit = {
            PlayerHeading(ep.title, byline, chapterTitle, compact, showChapters)
        }
        val playback: @Composable () -> Unit = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                controls()
                if (warning.isNotBlank())
                    Text(
                        warning,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
            }
        }
        val details: @Composable () -> Unit = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                metadata()
                playback()
            }
        }
        if (sideBySide && flex == null) {
            Row(
                Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                PlayerCover(store, ep, Modifier.weight(1f).fillMaxHeight().then(swipe), artClick)
                Box(
                    Modifier.weight(1.12f).fillMaxHeight().verticalScroll(rememberScrollState()),
                    contentAlignment = Alignment.Center,
                ) {
                    details()
                }
            }
        } else if (compact && flex == null) {
            Column(
                Modifier.fillMaxSize()
                    .then(scrollSwipe)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                PlayerCover(store, ep, Modifier.fillMaxWidth().height(104.dp), artClick)
                Spacer(Modifier.height(6.dp))
                details()
            }
        } else {
            // The very same cover, metadata and transport nodes survive posture changes.
            // Measure and place their actual bounds on every animation frame, rather than
            // cross-fading two independent players (which also loses an active seek gesture).
            Layout(
                modifier =
                    Modifier.fillMaxSize().then(swipe).padding(horizontal = 18.dp, vertical = 8.dp),
                content = {
                    PlayerCover(store, ep, Modifier.fillMaxSize(), artClick)
                    Box(
                        Modifier.fillMaxWidth()
                            .then(scrollSwipe)
                            .verticalScroll(rememberScrollState())
                    ) {
                        metadata()
                    }
                    Box(
                        Modifier.fillMaxWidth()
                            .then(scrollSwipe)
                            .verticalScroll(rememberScrollState())
                    ) {
                        playback()
                    }
                },
            ) { measurables, constraints ->
                val w = constraints.maxWidth
                val h = constraints.maxHeight
                val t = flex?.progress?.coerceIn(0f, 1f) ?: 0f
                val gap = (14.dp + breathingRoom * .4f).roundToPx()
                // The caller's player region begins below its 48 dp header and this
                // Layout's own 8 dp inset. Keep a little breathing room near the crease.
                val upper = ((flex?.topPx ?: 0f) - 64.dp.toPx()).coerceIn(0f, h.toFloat())
                val lower = ((flex?.bottomPx ?: 0f) - 48.dp.toPx()).coerceIn(upper, h.toFloat())
                fun mix(a: Int, b: Int, amount: Float = t) = (a + (b - a) * amount).roundToInt()
                val splitWide = if (wideFlex) t else 0f
                val controlW = mix(w, minOf(w, 530.dp.roundToPx()), splitWide)
                val detailW =
                    mix(w, (w * .54f).roundToInt(), FlexPlayerLayout.wideHorizontal(splitWide))
                val lowStart = FlexPlayerLayout.animatedLowerStart(h, lower, t)
                val control =
                    measurables[2].measure(
                        Constraints(
                            minWidth = controlW,
                            maxWidth = controlW,
                            maxHeight = (h - lowStart).coerceAtLeast(0),
                        )
                    )
                val stackedRoom = (h - lowStart - control.height).coerceAtLeast(0)
                val detailRoom =
                    if (wideFlex) mix(stackedRoom, upper.roundToInt(), splitWide) else stackedRoom
                val meta =
                    measurables[1].measure(
                        Constraints(
                            minWidth = detailW,
                            maxWidth = detailW,
                            maxHeight = detailRoom.coerceAtLeast(0),
                        )
                    )
                // Reduce decorative space first when text or a download warning grows.
                val room =
                    minOf(
                        breathingRoom.roundToPx(),
                        ((h - meta.height - control.height - gap - 156.dp.roundToPx()) / 2)
                            .coerceAtLeast(0),
                    )
                val combined = meta.height + control.height + room * 2
                val plan = FlexPlayerLayout.plan(h, combined, gap, upper, lower, t)
                val wide =
                    FlexPlayerLayout.wideContent(
                        w,
                        h,
                        detailW,
                        meta.height,
                        controlW,
                        control.height,
                        gap,
                        upper,
                        lower,
                        splitWide,
                    )
                val coverW = if (wideFlex) wide.coverWidth else w
                val coverH = if (wideFlex) wide.coverHeight else plan.coverHeight
                val cover =
                    measurables[0].measure(
                        Constraints.fixed(coverW.coerceAtLeast(0), coverH.coerceIn(0, h))
                    )
                val metaX = if (wideFlex) wide.metaX else (w - detailW) / 2
                // Centre the title in the free band when there is no chapter chip.
                val artSide = minOf((coverW * .84f).roundToInt(), cover.height, 480.dp.roundToPx())
                val artBottom = (cover.height + artSide) / 2
                val centreShift =
                    ((room + 24.dp.roundToPx() - (plan.detailsY - artBottom)) / 2).coerceIn(0, room)
                val metaY =
                    when {
                        wideFlex -> wide.metaY
                        chapterTitle.isBlank() -> plan.detailsY + centreShift
                        else -> plan.detailsY
                    }
                val controlY = if (wideFlex) wide.controlY else plan.detailsY + meta.height + room
                layout(w, h) {
                    cover.placeRelative(0, 0)
                    meta.placeRelative(metaX, metaY.coerceIn(0, (h - meta.height).coerceAtLeast(0)))
                    control.placeRelative(
                        (w - controlW) / 2,
                        controlY.coerceIn(0, (h - control.height).coerceAtLeast(0)),
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayerCover(store: Store, ep: Feed.Episode, modifier: Modifier, artClick: Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    BoxWithConstraints(
        modifier.drawBehind {
            val radius = size.minDimension.coerceAtLeast(1f) * .8f
            drawCircle(
                Brush.radialGradient(
                    listOf(accent.copy(alpha = .24f), accent.copy(alpha = 0f)),
                    center = center,
                    radius = radius,
                ),
                radius,
            )
        },
        contentAlignment = Alignment.Center,
    ) {
        val width = if (maxHeight >= maxWidth * .84f) maxWidth * .84f else maxWidth
        val size = minOf(width, maxHeight, 480.dp)
        if (size > 0.dp)
            Art(store, ep.artwork, Modifier.size(size).then(artClick), ep.artworkUrls, large = true)
    }
}

@Composable
internal fun CompactEpisodeHeader(
    store: Store,
    ep: Feed.Episode,
    playingNow: Boolean,
    progress: Float?,
    onToggle: () -> Unit,
    onCollapse: () -> Unit,
    onCollapsePlayer: () -> Unit,
) {
    Surface(Modifier.fillMaxWidth().height(62.dp), color = MaterialTheme.colorScheme.background) {
        Row(
            Modifier.fillMaxSize().padding(start = 6.dp, end = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CollapsePlayerButton(onCollapsePlayer)
            Row(
                Modifier.weight(1f)
                    .clickable(onClickLabel = "Collapse details", onClick = onCollapse),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Art(store, ep.artwork, Modifier.size(42.dp), ep.artworkUrls)
                Text(
                    ep.title,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            PlayerRingButton(playingNow, progress, onToggle)
        }
    }
}

@Composable
private fun PlayerHeading(
    title: String,
    byline: String,
    chapter: String,
    compact: Boolean,
    showChapters: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val typography = MaterialTheme.typography
        val style =
            (if (compact) typography.titleMedium else typography.titleLarge).copy(
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
        val measurer = rememberTextMeasurer()
        val width = constraints.maxWidth
        val longTitle =
            remember(title, width, style, measurer) {
                measurer
                    .measure(
                        title,
                        style,
                        maxLines = 2,
                        constraints = Constraints(maxWidth = width),
                    )
                    .hasVisualOverflow
            }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                title,
                style =
                    if (longTitle && !compact) style.copy(fontSize = 19.sp, lineHeight = 24.sp)
                    else style,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            if (byline.isNotBlank()) {
                Spacer(Modifier.height(5.dp))
                Text(
                    byline,
                    style = typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = .87f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (chapter.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                // Hold space for two lines even when the chapter changes during playback.
                val line = typography.labelLarge.lineHeight
                val slot =
                    with(androidx.compose.ui.platform.LocalDensity.current) {
                        line.toDp() * 2 + 12.dp
                    }
                Box(Modifier.heightIn(min = slot), contentAlignment = Alignment.Center) {
                    Surface(
                        onClick = showChapters,
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.primary,
                    ) {
                        Row(
                            Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val ink = LocalContentColor.current
                            Canvas(Modifier.size(16.dp)) {
                                for (i in 1..3) {
                                    val y = size.height * i / 4
                                    drawCircle(ink, 1.dp.toPx(), Offset(size.width * .1f, y))
                                    drawLine(
                                        ink,
                                        Offset(size.width * .32f, y),
                                        Offset(size.width, y),
                                        1.5.dp.toPx(),
                                        StrokeCap.Round,
                                    )
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                chapter,
                                style = typography.labelLarge,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Fill the existing 48dp top bar, never consume artwork space or overlap transport actions. */
@Composable
internal fun PlayerTopHeader(
    bookPercentage: String?,
    modifier: Modifier = Modifier,
    leading: @Composable () -> Unit,
    trailing: @Composable RowScope.() -> Unit,
) {
    Layout(
        modifier = modifier.fillMaxWidth().height(48.dp),
        content = {
            Box { leading() }
            Row(verticalAlignment = Alignment.CenterVertically, content = trailing)
            if (bookPercentage != null) {
                Text(
                    bookPercentage,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier =
                        Modifier.clearAndSetSemantics {
                            contentDescription = "Whole book progress: $bookPercentage"
                        },
                )
            }
        },
    ) { children, constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val pad = 6.dp.roundToPx().coerceAtMost(w / 2)
        val a =
            children[0].measure(
                Constraints(maxWidth = (w - pad * 2).coerceAtLeast(0), maxHeight = h)
            )
        val b =
            children[1].measure(
                Constraints(maxWidth = (w - pad * 2 - a.width).coerceAtLeast(0), maxHeight = h)
            )
        val left = pad + a.width
        val right = w - pad - b.width
        val gap = minOf(4.dp.roundToPx(), (right - left).coerceAtLeast(0) / 2)
        val c =
            children
                .getOrNull(2)
                ?.measure(
                    Constraints(maxWidth = (right - left - 2 * gap).coerceAtLeast(0), maxHeight = h)
                )
        layout(w, h) {
            a.placeRelative(pad, (h - a.height) / 2)
            b.placeRelative(w - pad - b.width, (h - b.height) / 2)
            if (c != null && c.width > 0) {
                val x =
                    ((w - c.width) / 2).coerceIn(
                        left + gap,
                        (right - gap - c.width).coerceAtLeast(left + gap),
                    )
                c.placeRelative(x, (h - c.height) / 2)
            }
        }
    }
}
