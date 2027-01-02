@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
)

package app.ramblepodcast.ui.player

import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.anchoredDraggable
import androidx.compose.foundation.gestures.animateTo
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.ramblepodcast.data.EpisodeDates
import app.ramblepodcast.data.Feed
import app.ramblepodcast.data.Store
import app.ramblepodcast.playback.ListeningProgress
import app.ramblepodcast.ui.common.ArtworkViewer
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun EpisodeScreen(
    store: Store,
    player: PhonePlayback,
    chapterPicker: ChapterPicker,
    chapterImportRevision: Int,
    onDownload: (Feed.Episode) -> Unit,
    modifier: Modifier,
    ep: Feed.Episode,
    status: Int,
    isCurrent: Boolean,
    onRemove: () -> Unit,
    onSpeed: () -> Unit,
    revision: Int,
    playerSwipe: Modifier,
    scrollSwipe: Modifier,
    miniProgress: Float?,
    swapUnfoldedPlayer: Boolean,
    onCollapsePlayer: () -> Unit,
    commentConverterOpen: Boolean,
    onCommentConverter: (Boolean) -> Unit,
) {
    val playingNow = isCurrent && player.playing()
    val selectedSpeed = remember(revision, ep.id) { store.episodeSpeed(ep.id) }
    val knownProgress = remember(revision, ep.id) { store.position(ep.id) }
    val duration =
        (if (isCurrent) player.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) else null)
            ?.takeIf { it > 0 } ?: store.duration(ep.id).takeIf { it > 0 } ?: ep.durationMs
    var position by remember(ep.id) { mutableLongStateOf(knownProgress) }
    var dragRange by remember(ep.id) { mutableStateOf<ChapterTimeline.SeekRange?>(null) }
    var drag by remember(ep.id) { mutableFloatStateOf(0f) }
    val state = player.playback
    LaunchedEffect(ep.id, state, knownProgress, isCurrent) {
        do {
            position =
                if (isCurrent && state != null && state.position >= 0)
                    state.position +
                        (if (state.state == PlaybackState.STATE_PLAYING)
                            ((SystemClock.elapsedRealtime() - state.lastPositionUpdateTime) *
                                    state.playbackSpeed)
                                .toLong()
                        else 0)
                else knownProgress
            if (!playingNow) break
            delay(500)
        } while (true)
    }

    val chapterState = rememberChapters(store, ep, chapterImportRevision)
    val showCurrentChapter =
        isCurrent &&
            when (state?.state) {
                PlaybackState.STATE_PLAYING,
                PlaybackState.STATE_PAUSED,
                PlaybackState.STATE_BUFFERING -> true
                else -> false
            }
    val currentChapter by
        remember(ep.id, showCurrentChapter, duration) {
            derivedStateOf(structuralEqualityPolicy()) {
                if (showCurrentChapter && (duration <= 0 || position < duration))
                    ChapterTimeline.currentIndex(chapterState.chapters, position)
                else -1
            }
        }
    val liveRange =
        ChapterTimeline.seekRange(
            chapterState.chapters,
            position,
            duration,
            Store.isAudiobook(ep.id),
        )
    // Keep the range fixed while scrubbing, even if playback crosses a chapter boundary.
    val seekRange = dragRange ?: liveRange
    val chapterMarkers =
        remember(chapterState.chapters, duration) {
            ChapterTimeline.markerFractions(chapterState.chapters, duration)
        }
    val currentChapterTitle =
        remember(chapterState.chapters, currentChapter, seekRange.chapterIndex) {
            ChapterTimeline.playerTitle(
                chapterState.chapters,
                seekRange.chapterIndex.takeIf { it >= 0 } ?: currentChapter,
            )
        }
    var artworkOpen by rememberSaveable(ep.id) { mutableStateOf(false) }
    val artClick =
        Modifier.clickable(role = Role.Button, onClickLabel = "Open artwork") { artworkOpen = true }
    val color = MaterialTheme.colorScheme.primary
    val context = LocalContext.current
    val description =
        remember(ep.description, color) { notesWithLinks(context, ep.description, color) }
    if (artworkOpen) ArtworkViewer(store, ep.artwork, ep.artworkUrls) { artworkOpen = false }
    val published =
        remember(ep.date) {
            EpisodeDates.timestamp(ep.date)
                .takeIf { it != Long.MIN_VALUE }
                ?.let { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it)) }
        }
    val byline =
        remember(ep.id, ep.author, published, revision) {
            if (Store.isAudiobook(ep.id)) ep.author.orEmpty().trim()
            else
                listOfNotNull(
                        store.subscriptionName(store.episodeSubscriptionKey(ep.id)),
                        published,
                    )
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
        }
    val detailsPager = rememberPagerState { 2 }
    var chapterOpenRequest by remember(ep.id) { mutableIntStateOf(0) }
    val detailsState =
        rememberSaveable(saver = AnchoredDraggableState.Saver<DetailsAnchor>()) {
            AnchoredDraggableState(DetailsAnchor.PEEK)
        }
    val detailScope = rememberCoroutineScope()
    val warning =
        remember(ep.id, revision, status) {
            if (status == Store.FAILED) store.downloadIssue(ep.id) else store.downloadWarning(ep.id)
        }
    val panelOpen =
        detailsState.currentValue == DetailsAnchor.OPEN ||
            detailsState.targetValue == DetailsAnchor.OPEN
    fun openTab(index: Int) {
        if (index == 1) chapterOpenRequest++
        detailScope.launch { detailsState.animateTo(DetailsAnchor.OPEN) }
        detailScope.launch { detailsPager.animateScrollToPage(index) }
    }
    fun closePanel() {
        detailScope.launch { detailsState.animateTo(DetailsAnchor.PEEK) }
    }
    val notesScroll = listOf(rememberLazyListState(), rememberLazyListState())
    if (commentConverterOpen) {
        CommentChaptersScreen(
            modifier = modifier,
            episodeTitle = ep.title,
            podcastKey = store.episodeSubscriptionKey(ep.id),
            onImport = { json ->
                withContext(Dispatchers.IO) { store.importCommentChapters(ep.id, json) }
                notesScroll[1].requestScrollToItem(0)
            },
            close = { onCommentConverter(false) },
        )
        return
    }

    val notesBody: @Composable ColumnScope.(Boolean, Boolean, (Int) -> Unit) -> Unit =
        { enabled, sliding, selectTab ->
            EpisodeDetails(
                detailsPager,
                notesScroll,
                detailsState,
                chapterState.chapters.isNotEmpty(),
                enabled,
                sliding,
                selectTab,
                onPullFinished = { close ->
                    detailScope.launch {
                        detailsState.animateTo(
                            if (close) DetailsAnchor.PEEK else DetailsAnchor.OPEN
                        )
                    }
                },
                description = { EpisodeDescription(description) },
                chapters = {
                    chapterList(
                        chapterState,
                        currentChapter,
                        ep,
                        player,
                        isCurrent,
                        enabled,
                        chapterPicker,
                        onCommentConverter,
                    )
                },
            )
        }
    val controls: @Composable (Boolean, Boolean, Boolean) -> Unit =
        { compact, denseTransport, coverThumb ->
            PlayerPanel(
                player = player,
                modifier = Modifier.fillMaxWidth(),
                ep = ep,
                isCurrent = isCurrent,
                position = position,
                seekRange = seekRange,
                dragging = dragRange != null,
                drag = drag,
                playingNow = playingNow,
                selectedSpeed = selectedSpeed,
                previewChapter =
                    if (dragRange == null) ""
                    else
                        ChapterTimeline.playerTitle(
                            chapterState.chapters,
                            ChapterTimeline.currentIndex(
                                chapterState.chapters,
                                seekRange.absolutePosition(drag),
                            ),
                        ),
                chapterMarkers = if (seekRange.chapterIndex >= 0) emptyList() else chapterMarkers,
                onDrag = {
                    if (dragRange == null) dragRange = liveRange
                    drag = it
                },
                onSeek = {
                    dragRange?.let { player.jump(ep, it.absolutePosition(drag), isCurrent) }
                    dragRange = null
                },
                compact = compact,
                denseTransport = denseTransport,
                coverThumb = coverThumb,
            )
        }

    val bookPercentage =
        if (Store.isAudiobook(ep.id)) {
            ListeningProgress.percentageTenths(position, duration, store.listened(ep.id))
                .takeIf { it >= 0 }
                ?.let { "${it / 10}.${it % 10}%" }
        } else null

    var downloadProgress by remember(ep.id, status) { mutableStateOf<Float?>(null) }
    LaunchedEffect(ep.id, status) {
        if (status == Store.PENDING) {
            while (true) {
                downloadProgress = withContext(Dispatchers.IO) { store.downloadProgress(ep.id) }
                delay(750)
            }
        }
    }

    val topActions: @Composable (Modifier, Boolean, Boolean) -> Unit =
        { actionModifier, dualPane, coverStyle ->
            PlayerTopActions(
                { onDownload(ep) },
                status,
                selectedSpeed,
                onSpeed,
                onRemove,
                actionModifier,
                onSwap =
                    if (dualPane) ({ store.setSwapUnfoldedPlayer(!swapUnfoldedPlayer) }) else null,
                downloadable = true,
                downloadProgress = downloadProgress,
                coverStyle = coverStyle,
            )
        }
    val staticNotes: @Composable ColumnScope.() -> Unit = {
        notesBody(true, false) { page ->
            detailScope.launch { detailsPager.animateScrollToPage(page) }
        }
    }
    var compactNotesOpen by rememberSaveable(ep.id) { mutableStateOf(false) }
    val physicalFold = LocalTabletopFold.current
    var playerOrigin by remember { mutableStateOf(Offset.Zero) }
    var playerSize by remember { mutableStateOf(IntSize.Zero) }
    BoxWithConstraints(
        modifier.clipToBounds().onGloballyPositioned { bounds ->
            playerOrigin = bounds.positionInWindow()
            playerSize = bounds.size
        }
    ) {
        val validFold =
            physicalFold
                ?.takeIf {
                    FlexPlayerLayout.intersects(
                        it.left.toFloat(),
                        it.top.toFloat(),
                        it.right.toFloat(),
                        it.bottom.toFloat(),
                        playerOrigin.x,
                        playerOrigin.y,
                        playerSize.width.toFloat(),
                        playerSize.height.toFloat(),
                    )
                }
                ?.let { PlayerFlexSplit(it.top - playerOrigin.y, it.bottom - playerOrigin.y, 1f) }
        var lastValidFold by remember { mutableStateOf<PlayerFlexSplit?>(null) }
        SideEffect { if (validFold != null) lastValidFold = validFold }
        val flexProgress by
            animateFloatAsState(
                if (validFold != null) 1f else 0f,
                animationSpec = tween(380, easing = FastOutSlowInEasing),
                label = "Tabletop posture",
            )
        val flex =
            (validFold ?: lastValidFold)
                ?.takeIf { validFold != null || flexProgress > 0f }
                ?.copy(progress = flexProgress)
        val dualPane = PlayerWindowLayout.useDualPane(maxWidth.value, maxHeight.value)

        val compactLayout = PlayerWindowLayout.useCompactPlayer(maxWidth.value, maxHeight.value)
        val chapterPageOpen =
            detailsPager.settledPage == 1 &&
                when {
                    compactLayout -> compactNotesOpen
                    dualPane && flex == null -> true
                    else -> panelOpen
                }
        // Snap once on opening / switching to Chapters. Position changes during browsing do not
        // restart this effect. Wait for delayed ABS/RSS chapter data before choosing the index.
        LaunchedEffect(ep.id, chapterPageOpen, chapterOpenRequest) {
            if (chapterPageOpen) {
                val index =
                    snapshotFlow {
                            if (chapterState.chapterLoading) null
                            else
                                ChapterTimeline.openingListIndex(
                                    chapterState.chapters,
                                    position,
                                    chapterState.chapterError,
                                )
                        }
                        .filterNotNull()
                        .first()
                if (index >= 0) notesScroll[1].scrollToItem(index, 0)
            }
        }

        if (PlayerWindowLayout.useCompactPlayer(maxWidth.value, maxHeight.value)) {
            val coverStyle = PlayerWindowLayout.useCoverSplit(maxWidth.value, maxHeight.value)
            CompactPlayer(
                store = store,
                ep = ep,
                compactNotesOpen = compactNotesOpen,
                closeNotes = { compactNotesOpen = false },
                openNotes = { page ->
                    if (page == 1) chapterOpenRequest++
                    detailsPager.requestScrollToPage(page)
                    compactNotesOpen = true
                },
                modifier = Modifier.fillMaxSize(),
                scrollSwipe = scrollSwipe,
                artClick = artClick,
                currentChapterTitle = currentChapterTitle,
                warning = warning,
                status = status,
                duration = duration,
                ringButton = {
                    PlayerRingButton(playingNow, if (isCurrent) miniProgress else null) {
                        if (isCurrent) player.toggle() else player.play(ep)
                    }
                },
                notes = staticNotes,
                coverStyle = coverStyle,
                header = {
                    PlayerTopHeader(
                        bookPercentage,
                        leading = {
                            CollapsePlayerButton(
                                onCollapsePlayer,
                                Modifier.then(playerSwipe),
                                coverStyle,
                            )
                        },
                        trailing = { topActions(Modifier, false, coverStyle) },
                    )
                },
                controls = { dense -> controls(true, dense, false) },
                coverControls = { controls(true, false, true) },
            )
            return@BoxWithConstraints
        }
        BackHandler(panelOpen && (!dualPane || flex != null)) { closePanel() }
        val screenHeight = maxHeight
        // Show just the grab handle when the sliding sheet is at rest. The tabs
        // become visible on opening, not while the sheet is tucked away.
        val peek = minOf(48.dp, screenHeight * .5f)
        val handleHeight = peek
        val compactPlayerHeight = minOf(62.dp, (screenHeight - peek - 1.dp).coerceAtLeast(0.dp))
        val density = LocalDensity.current
        val flatOpenPx = with(density) { compactPlayerHeight.toPx() }
        val peekPx = with(density) { (screenHeight - peek).toPx() }
        val hingeOpenPx =
            ((flex?.bottomPx ?: flatOpenPx) + with(density) { 8.dp.toPx() }).coerceIn(
                0f,
                (peekPx - 1f).coerceAtLeast(0f),
            )
        val openPx = flatOpenPx + (hingeOpenPx - flatOpenPx) * (flex?.progress ?: 0f)
        val compactEdge = with(density) { (compactPlayerHeight + 34.dp).toPx() }
        val anchors =
            remember(openPx, peekPx) {
                DraggableAnchors {
                    DetailsAnchor.OPEN at openPx
                    DetailsAnchor.PEEK at peekPx
                }
            }
        SideEffect { detailsState.updateAnchors(anchors, detailsState.targetValue) }
        val noteOffset =
            detailsState.offset.takeIf { it.isFinite() }?.coerceIn(openPx, peekPx)
                ?: if (detailsState.currentValue == DetailsAnchor.OPEN) openPx else peekPx
        val showCompact = !dualPane && flex == null && noteOffset <= compactEdge
        val notesVisible = panelOpen || noteOffset < peekPx - 2f
        val handle: @Composable (Modifier) -> Unit = { handleModifier ->
            Box(
                handleModifier
                    .fillMaxWidth()
                    .anchoredDraggable(detailsState, Orientation.Vertical)
                    .clickable(
                        role = Role.Button,
                        onClickLabel = if (panelOpen) "Collapse details" else "Expand details",
                    ) {
                        if (panelOpen) closePanel() else openTab(detailsPager.currentPage)
                    }
                    .semantics {
                        contentDescription = if (panelOpen) "Collapse details" else "Expand details"
                    },
                contentAlignment = Alignment.Center,
            ) {
                Spacer(
                    Modifier.size(34.dp, 4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .65f))
                )
            }
        }
        if (dualPane) {
            val t = flex?.progress ?: 0f
            // Keep the flat Fold's player and notes mounted. Resize and move the
            // two regions into tabletop positions on the same animation clock.
            Layout(
                modifier = Modifier.fillMaxSize(),
                content = {
                    Box(Modifier.fillMaxSize()) {
                        FullEpisodePlayer(
                            store,
                            Modifier.fillMaxSize().padding(top = 48.dp),
                            if (panelOpen && flex != null) Modifier else playerSwipe,
                            if (panelOpen && flex != null) Modifier else scrollSwipe,
                            ep,
                            warning,
                            currentChapterTitle,
                            artClick,
                            byline = byline,
                            showChapters = {
                                chapterOpenRequest++
                                detailsPager.requestScrollToPage(1)
                                if (flex != null)
                                    detailScope.launch {
                                        detailsState.animateTo(DetailsAnchor.OPEN)
                                    }
                            },
                            forceStacked = true,
                            flex = flex?.copy(progress = FlexPlayerLayout.wideProgress(t)),
                            wideFlex = true,
                            controls = { controls(false, false, false) },
                        )
                        PlayerTopHeader(
                            bookPercentage,
                            Modifier.align(Alignment.TopCenter),
                            leading = {
                                CollapsePlayerButton(onCollapsePlayer, Modifier.then(playerSwipe))
                            },
                            trailing = {
                                if (panelOpen && flex != null)
                                    PlayerRingButton(
                                        playingNow,
                                        if (isCurrent) miniProgress else null,
                                    ) {
                                        if (isCurrent) player.toggle() else player.play(ep)
                                    }
                                topActions(Modifier, flex == null, false)
                            },
                        )
                    }
                    Surface(
                        Modifier.fillMaxSize()
                            .padding(
                                top = 8.dp * (1f - t),
                                bottom = 8.dp * (1f - t),
                                start = if (swapUnfoldedPlayer) 12.dp * (1f - t) else 0.dp,
                                end = if (swapUnfoldedPlayer) 0.dp else 12.dp * (1f - t),
                            )
                            .semantics { paneTitle = "Episode details" },
                        shape =
                            if (flex == null) RoundedCornerShape(24.dp)
                            else RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        Column(Modifier.fillMaxSize()) {
                            if (t > 0f) handle(Modifier.height(handleHeight * t))
                            if (t < 1f || notesVisible) {
                                notesBody(t < 1f || panelOpen, t > 0f) { page ->
                                    if (flex != null) openTab(page)
                                    else
                                        detailScope.launch {
                                            detailsPager.animateScrollToPage(page)
                                        }
                                }
                            }
                        }
                    }
                },
            ) { measurables, constraints ->
                val w = constraints.maxWidth
                val h = constraints.maxHeight
                val spacing = 12.dp.roundToPx()
                val regions =
                    FlexPlayerLayout.regions(
                        w,
                        h,
                        spacing,
                        peekPx.roundToInt(),
                        openPx.roundToInt(),
                        noteOffset.roundToInt(),
                        swapUnfoldedPlayer,
                        t,
                    )
                val playerPlaceable =
                    measurables[0].measure(
                        Constraints.fixed(regions.playerWidth, regions.playerHeight)
                    )
                val notesPlaceable =
                    measurables[1].measure(
                        Constraints.fixed(regions.notesWidth, regions.notesHeight)
                    )
                layout(w, h) {
                    playerPlaceable.placeRelative(regions.playerX, 0)
                    notesPlaceable.placeRelative(regions.notesX, regions.notesY)
                }
            }
            return@BoxWithConstraints
        }
        Box(Modifier.fillMaxSize().padding(bottom = peek)) {
            val mainModifier =
                Modifier.fillMaxSize()
                    .padding(top = 48.dp)
                    .then(if (showCompact) Modifier.clearAndSetSemantics {} else Modifier)
            FullEpisodePlayer(
                store,
                mainModifier,
                if (panelOpen) Modifier else playerSwipe,
                if (panelOpen) Modifier else scrollSwipe,
                ep,
                warning,
                currentChapterTitle,
                artClick,
                byline = byline,
                showChapters = {
                    chapterOpenRequest++
                    detailsPager.requestScrollToPage(1)
                    detailScope.launch { detailsState.animateTo(DetailsAnchor.OPEN) }
                },
                flex = flex,
                controls = { controls(false, false, false) },
            )
            if (showCompact) {
                CompactEpisodeHeader(
                    store,
                    ep,
                    playingNow,
                    if (isCurrent) miniProgress else null,
                    onToggle = { if (isCurrent) player.toggle() else player.play(ep) },
                    onCollapse = { closePanel() },
                    onCollapsePlayer = onCollapsePlayer,
                )
            } else {
                PlayerTopHeader(
                    bookPercentage,
                    Modifier.align(Alignment.TopCenter),
                    leading = {
                        CollapsePlayerButton(
                            onCollapsePlayer,
                            Modifier.then(if (panelOpen) Modifier else playerSwipe),
                        )
                    },
                    trailing = {
                        if (panelOpen && flex != null)
                            PlayerRingButton(playingNow, if (isCurrent) miniProgress else null) {
                                if (isCurrent) player.toggle() else player.play(ep)
                            }
                        topActions(Modifier, false, false)
                    },
                )
            }
        }
        Surface(
            modifier =
                Modifier.fillMaxWidth()
                    .height(
                        with(density) { (screenHeight.toPx() - openPx).coerceAtLeast(0f).toDp() }
                    )
                    .offset {
                        val initial =
                            if (detailsState.currentValue == DetailsAnchor.OPEN) openPx else peekPx
                        IntOffset(
                            0,
                            (detailsState.offset.takeIf { it.isFinite() } ?: initial)
                                .coerceIn(openPx, peekPx)
                                .roundToInt(),
                        )
                    },
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            shadowElevation = 6.dp,
        ) {
            Column(Modifier.fillMaxSize()) {
                handle(Modifier.height(handleHeight))
                if (notesVisible) notesBody(panelOpen, true, ::openTab)
            }
        }
    }
}
