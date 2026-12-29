@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
)

package app.ramblepodcast.ui.player

import app.ramblepodcast.data.EpisodeDates
import app.ramblepodcast.data.Feed
import app.ramblepodcast.data.Store
import app.ramblepodcast.ui.common.ArtworkViewer

import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.os.SystemClock
import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
    val chapterProgress = remember(revision, ep.id) { store.audiobookChapterProgress() }
    val liveRange = ChapterTimeline.seekRange(
        chapterState.chapters, position, duration, Store.isAudiobook(ep.id), chapterProgress,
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
    val detailsPager = rememberPagerState { 2 }
    val detailsState =
        rememberSaveable(saver = AnchoredDraggableState.Saver<DetailsAnchor>()) {
            AnchoredDraggableState(DetailsAnchor.PEEK)
        }
    val detailScope = rememberCoroutineScope()
    val warning =
        remember(revision, status) {
            if (status == Store.FAILED) store.downloadIssue(ep.id) else store.downloadWarning(ep.id)
        }
    val panelOpen =
        detailsState.currentValue == DetailsAnchor.OPEN ||
            detailsState.targetValue == DetailsAnchor.OPEN
    fun openTab(index: Int) {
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
                description = { EpisodeDescription(ep.title, ep.author.takeIf { it.isNotBlank() } ?: published, description) },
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
    val controls: @Composable (Boolean) -> Unit = { compact ->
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
        )
    }

    var downloadProgress by remember(ep.id, status) { mutableStateOf<Float?>(null) }
    LaunchedEffect(ep.id, status) {
        if (status == Store.PENDING) {
            while (true) {
                downloadProgress = withContext(Dispatchers.IO) { store.downloadProgress(ep.id) }
                delay(750)
            }
        }
    }

    val topActions: @Composable (Modifier, Boolean) -> Unit = { actionModifier, dualPane ->
        PlayerTopActions(
            { onDownload(ep) },
            status,
            selectedSpeed,
            onSpeed,
            onRemove,
            actionModifier,
            onSwap = if (dualPane) ({ store.setSwapUnfoldedPlayer(!swapUnfoldedPlayer) }) else null,
            downloadable = true,
            downloadProgress = downloadProgress,
        )
    }
    val staticNotes: @Composable ColumnScope.() -> Unit = {
        notesBody(true, false) { page ->
            detailScope.launch { detailsPager.animateScrollToPage(page) }
        }
    }
    var compactNotesOpen by rememberSaveable(ep.id) { mutableStateOf(false) }
    BoxWithConstraints(modifier.clipToBounds()) {
        if (PlayerWindowLayout.useCompactPlayer(maxWidth.value, maxHeight.value)) {
            CompactPlayer(
                store = store,
                ep = ep,
                compactNotesOpen = compactNotesOpen,
                closeNotes = { compactNotesOpen = false },
                openNotes = { page ->
                    detailsPager.requestScrollToPage(page)
                    compactNotesOpen = true
                },
                modifier = Modifier.fillMaxSize(),
                scrollSwipe = scrollSwipe,
                artClick = artClick,
                currentChapterTitle = currentChapterTitle,
                warning = warning,
                ringButton = {
                    PlayerRingButton(playingNow, if (isCurrent) miniProgress else null) {
                        if (isCurrent) player.toggle() else player.play(ep)
                    }
                },
                notes = staticNotes,
                header = {
                    CollapsePlayerButton(onCollapsePlayer, Modifier.then(playerSwipe))
                    topActions(Modifier, false)
                },
                controls = { controls(true) },
            )
            return@BoxWithConstraints
        }
        if (PlayerWindowLayout.useDualPane(maxWidth.value, maxHeight.value)) {
            val playerPane: @Composable RowScope.() -> Unit = {
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    FullEpisodePlayer(
                        store,
                        Modifier.fillMaxSize().padding(top = 48.dp),
                        playerSwipe,
                        scrollSwipe,
                        ep,
                        status,
                        duration,
                        warning,
                        currentChapterTitle,
                        artClick,
                        forceStacked = true,
                        controls = { controls(false) },
                    )
                    CollapsePlayerButton(
                        onCollapsePlayer,
                        Modifier.align(Alignment.TopStart).padding(start = 6.dp).then(playerSwipe),
                    )

                    topActions(Modifier.align(Alignment.TopEnd).padding(end = 6.dp), true)
                }
            }
            val notesPane: @Composable RowScope.() -> Unit = {
                Surface(
                    Modifier.weight(1f)
                        .fillMaxHeight()
                        .padding(
                            top = 8.dp,
                            bottom = 8.dp,
                            start = if (swapUnfoldedPlayer) 12.dp else 0.dp,
                            end = if (swapUnfoldedPlayer) 0.dp else 12.dp,
                        )
                        .semantics { paneTitle = "Episode details" },
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Column(Modifier.fillMaxSize()) { staticNotes() }
                }
            }
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (swapUnfoldedPlayer) {
                    notesPane()
                    playerPane()
                } else {
                    playerPane()
                    notesPane()
                }
            }
            return@BoxWithConstraints
        }
        BackHandler(panelOpen) { closePanel() }
        val screenHeight = maxHeight
        val peek = minOf(78.dp, screenHeight * .5f)
        val handleHeight = 30.dp
        val compactPlayerHeight = minOf(62.dp, (screenHeight - peek - 1.dp).coerceAtLeast(0.dp))
        val density = LocalDensity.current
        val openPx = with(density) { compactPlayerHeight.toPx() }
        val peekPx = with(density) { (screenHeight - peek).toPx() }
        val compactEdge = with(density) { (compactPlayerHeight + 34.dp).toPx() }
        val anchors =
            remember(openPx, peekPx) {
                DraggableAnchors {
                    DetailsAnchor.OPEN at openPx
                    DetailsAnchor.PEEK at peekPx
                }
            }
        SideEffect { detailsState.updateAnchors(anchors, detailsState.targetValue) }
        val showCompact by
            remember(detailsState, compactEdge) {
                derivedStateOf {
                    detailsState.offset.isFinite() && detailsState.offset <= compactEdge
                }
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
                status,
                duration,
                warning,
                currentChapterTitle,
                artClick,
                controls = { controls(false) },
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
                CollapsePlayerButton(
                    onCollapsePlayer,
                    Modifier.align(Alignment.TopStart)
                        .padding(start = 6.dp)
                        .then(if (panelOpen) Modifier else playerSwipe),
                )

                topActions(Modifier.align(Alignment.TopEnd).padding(end = 6.dp), false)
            }
        }
        Surface(
            modifier =
                Modifier.fillMaxWidth().height(screenHeight - compactPlayerHeight).offset {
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
                Box(
                    Modifier.fillMaxWidth()
                        .height(handleHeight)
                        .anchoredDraggable(detailsState, Orientation.Vertical)
                        .clickable(
                            role = Role.Button,
                            onClickLabel = if (panelOpen) "Collapse details" else "Expand details",
                        ) {
                            if (panelOpen) closePanel() else openTab(detailsPager.currentPage)
                        }
                        .semantics {
                            contentDescription =
                                if (panelOpen) "Collapse details" else "Expand details"
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Spacer(
                        Modifier.size(34.dp, 4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .65f)
                            )
                    )
                }
                notesBody(panelOpen, true, ::openTab)
            }
        }
    }
}
