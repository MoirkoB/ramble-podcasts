@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
)

package app.ramblepodcast.ui.library

import android.media.MediaMetadata
import android.media.session.PlaybackState
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.ramblepodcast.R
import app.ramblepodcast.artwork.PodcastThemeArtwork
import app.ramblepodcast.data.Feed
import app.ramblepodcast.data.Store
import app.ramblepodcast.playback.Playback
import app.ramblepodcast.playback.PlaybackOrder
import app.ramblepodcast.ui.common.PagerPodcastTheme
import app.ramblepodcast.ui.common.roomyLayout
import app.ramblepodcast.ui.common.subscriptionPage
import app.ramblepodcast.ui.player.ChapterPicker
import app.ramblepodcast.ui.player.EpisodeScreen
import app.ramblepodcast.ui.player.LocalBookFold
import app.ramblepodcast.ui.player.MiniPlayerBar
import app.ramblepodcast.ui.player.PhonePlayback
import app.ramblepodcast.ui.player.PlayerDragRule
import app.ramblepodcast.ui.player.PlayerExpansionState
import app.ramblepodcast.ui.player.PlayerOverlay
import app.ramblepodcast.ui.player.SidebarMiniPlayer
import app.ramblepodcast.ui.player.SpeedControl
import app.ramblepodcast.ui.player.miniPlayerProgress
import app.ramblepodcast.ui.player.miniPlayerSubtitle
import app.ramblepodcast.ui.settings.AbsDialog
import app.ramblepodcast.ui.settings.FeedDialog
import app.ramblepodcast.ui.settings.SettingsDestination
import app.ramblepodcast.ui.settings.Welcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun LibraryScreen(
    store: Store,
    player: PhonePlayback,
    revision: Int,
    catalogRevision: Int,
    podcastKey: String?,
    onPodcastSelected: (String?) -> Unit,
    subscriptions: List<Store.Subscription>,
    chapterPicker: ChapterPicker,
    chapterImportRevision: Int,
    folderError: String,
    chooseFolder: () -> Unit,
    useAppStorage: () -> Unit,
    onDownload: (Feed.Episode) -> Unit,
    notificationOpenRequest: Int,
    onEpisodeNotifications: (Boolean) -> Unit,
) {
    val feed = remember(revision) { store.feed }
    val hasFeed = remember(revision) { store.hasFeed() }
    var settings by rememberSaveable { mutableStateOf(false) }
    var destination by rememberSaveable { mutableStateOf<SettingsDestination?>(null) }
    var commentConverterEpisodeId by rememberSaveable { mutableStateOf<String?>(null) }
    var editAbs by remember { mutableStateOf(false) }
    var absAttempt by remember { mutableStateOf<Long?>(null) }
    var absError by remember { mutableStateOf("") }
    var editFeed by remember { mutableStateOf(false) }
    var speedEpisodeId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDeleteId by rememberSaveable { mutableStateOf<String?>(null) }
    var addingFromKeys by remember { mutableStateOf<Set<String>?>(null) }
    var addError by remember { mutableStateOf("") }
    var podcastMenu by remember { mutableStateOf(false) }
    val activePodcasts = remember(subscriptions) { subscriptions.filter { it.visibility.phone } }
    val selectedPodcast = activePodcasts.firstOrNull { it.key == podcastKey }
    val selectedPodcastKey = selectedPodcast?.key

    var selecting by rememberSaveable { mutableStateOf(false) }
    var selection by
        rememberSaveable(
            stateSaver =
                Saver<Set<String>, ArrayList<String>>(
                    save = { ArrayList(it) },
                    restore = { it.toSet() },
                )
        ) {
            mutableStateOf(emptySet<String>())
        }
    var bulkRunning by remember { mutableStateOf(false) }
    val scrollStates = rememberSaveableStateHolder()
    var handledNotification by rememberSaveable { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    var openPlayerId by rememberSaveable { mutableStateOf<String?>(null) }
    val expansion = remember { PlayerExpansionState(openPlayerId) }
    var miniHeight by remember { mutableIntStateOf(0) }
    fun settlePlayer(open: Boolean) {
        if (!open) commentConverterEpisodeId = null
        openPlayerId = if (open) expansion.episodeId else null
        scope.launch { expansion.settle(open) }
    }
    fun exitSelection() {
        selecting = false
        selection = emptySet()
    }
    fun toggleSelection(id: String) {
        selection = if (id in selection) selection - id else selection + id
    }
    // Only explicit choices restart the pager. A swipe must never scroll itself back.
    var pickerGeneration by remember { mutableIntStateOf(0) }
    fun choosePodcast(key: String?) {
        pickerGeneration++
        podcastMenu = false
        if (podcastKey == key) return
        onPodcastSelected(key)
        exitSelection()
    }
    LaunchedEffect(notificationOpenRequest) {
        if (notificationOpenRequest == 0 || notificationOpenRequest == handledNotification)
            return@LaunchedEffect
        settings = false
        destination = null
        editFeed = false
        speedEpisodeId = null
        confirmDeleteId = null
        settlePlayer(false)
        choosePodcast(null)
        exitSelection()
    }
    LaunchedEffect(podcastKey, selectedPodcastKey, subscriptions) {
        if (podcastKey != null && selectedPodcastKey == null && subscriptions.isNotEmpty()) {
            onPodcastSelected(null)
            exitSelection()
        }
    }

    val downloadStates by rememberDownloadStates(store, catalogRevision)

    val shown = rememberVisibleEpisodes(store, feed, revision, selectedPodcastKey)
    val phoneOrder = remember(shown) { shown.map { it.id } }
    // Neighbouring pages are previews; only the selected feed owns the playback queue.
    SideEffect { store.publishPhonePlaybackOrder(phoneOrder) }
    LaunchedEffect(shown, selecting) {
        if (selecting) {
            val visibleIds = shown.map { it.id }.toSet()
            selection = selection.intersect(visibleIds)
        }
    }
    val nowId = player.metadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)
    val advancedFrom = player.playback?.extras?.getString(Playback.ADVANCED_FROM_KEY)
    val advancedTo = player.playback?.extras?.getString(Playback.ADVANCED_TO_KEY)
    LaunchedEffect(nowId, advancedFrom, advancedTo) {
        if (
            commentConverterEpisodeId == null &&
                nowId != null &&
                nowId == advancedTo &&
                advancedFrom != null &&
                openPlayerId == advancedFrom &&
                expansion.episodeId == advancedFrom &&
                store.find(nowId) != null
        ) {
            openPlayerId = nowId
            expansion.replaceOpenEpisode(nowId)
        }
    }
    val current = nowId?.let(store::find)
    val miniDismissed = remember(revision, nowId) { nowId?.let(store::miniPlayerDismissed) == true }
    val miniEpisode = if (miniDismissed) null else current
    val miniProgress = miniPlayerProgress(store, player, current, revision)
    val (miniSubtitle, miniRemaining) =
        miniPlayerSubtitle(store, miniEpisode, miniProgress, revision, chapterImportRevision)
    val expanded = expansion.episodeId?.let(store::find)
    val swapUnfoldedPlayer = remember(revision) { store.swapUnfoldedPlayer() }
    val snack = remember { SnackbarHostState() }
    val updateContext = LocalContext.current
    val updateStatus by app.ramblepodcast.ui.settings.RambleUpdater.state.collectAsState()
    val availableUpdate = updateStatus.release?.version
    LaunchedEffect(availableUpdate, settings, expanded?.id) {
        if (
            availableUpdate != null &&
                !settings &&
                expanded == null &&
                app.ramblepodcast.ui.settings.RambleUpdater.shouldNotify(
                    updateContext,
                    availableUpdate,
                )
        ) {
            if (
                snack.showSnackbar("Ramble $availableUpdate available", actionLabel = "View") ==
                    SnackbarResult.ActionPerformed
            ) {
                destination = SettingsDestination.UPDATES
                settings = true
            }
        }
    }
    fun bulk(action: EpisodeAction) {
        val targets = shown.filter { it.id in selection }
        if (targets.isEmpty() || bulkRunning) {
            return
        }
        bulkRunning = true
        scope.launch {
            val result =
                try {
                    withContext(Dispatchers.IO) { applyEpisodeAction(store, targets, action) }
                        .also { exitSelection() }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    "Couldn’t complete the selected action. Check the current list and retry."
                } finally {
                    bulkRunning = false
                }
            if (result.isNotEmpty()) {
                snack.showSnackbar(result)
            }
        }
    }
    val error = remember(revision) { store.error }
    val refreshing = remember(revision) { store.refreshing }
    val playbackError =
        player.playback?.takeIf { it.state == PlaybackState.STATE_ERROR }?.errorMessage?.toString()
    LaunchedEffect(playbackError) {
        if (!playbackError.isNullOrBlank()) snack.showSnackbar(playbackError)
    }
    val addingSubscription = remember(revision) { store.addingSubscription }
    val subscriptionAddError = remember(revision) { store.subscriptionAddError }
    LaunchedEffect(revision, addingSubscription, subscriptionAddError) {
        val initialKeys = addingFromKeys ?: return@LaunchedEffect
        if (subscriptions.any { it.key !in initialKeys }) {
            editFeed = false
            addingFromKeys = null
            addError = ""
        } else if (!addingSubscription && subscriptionAddError.isNotEmpty()) {
            addingFromKeys = null
            addError = subscriptionAddError
        }
    }
    LaunchedEffect(revision, addingSubscription) {
        val attempt = absAttempt ?: return@LaunchedEffect
        if (store.absConnectedRevision != attempt) {
            editAbs = false
            absAttempt = null
            absError = ""
        } else if (!addingSubscription && subscriptionAddError.isNotEmpty()) {
            absError = subscriptionAddError
            absAttempt = null
        }
    }
    if (editAbs) {
        AbsDialog(
            busy = absAttempt != null || addingSubscription,
            error = absError,
            close = { editAbs = false },
            connect = { server, username, password, key ->
                absError = ""
                absAttempt = store.absConnectedRevision
                store.addAudiobookshelf(server, username, password, key)
            },
        )
    }
    if (editFeed) {
        FeedDialog(
            busy = addingFromKeys != null || addingSubscription,
            error = addError,
            close = { editFeed = false },
            loadFeed = { input ->
                addError = ""
                addingFromKeys = subscriptions.map { it.key }.toSet()
                store.addSubscription(input.trim())
            },
        )
    }
    if (settings) {
        app.ramblepodcast.ui.settings.SettingsHost(
            store = store,
            revision = revision,
            catalogRevision = catalogRevision,
            subscriptions = subscriptions,
            destination = destination,
            navigate = { destination = it },
            exit = {
                destination = null
                settings = false
            },
            onAdd = {
                addError = ""
                editFeed = true
            },
            onAddAbs = {
                absError = ""
                editAbs = true
            },
            folderError = folderError,
            chooseFolder = chooseFolder,
            useAppStorage = useAppStorage,
            onEpisodeNotifications = onEpisodeNotifications,
        )
        return
    }
    BackHandler(selecting) { exitSelection() }
    BackHandler(expanded != null) { settlePlayer(false) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val split = roomyLayout(maxWidth.value, maxHeight.value, density.fontScale)
        val sidebarDock =
            split &&
                activePodcasts.isNotEmpty() &&
                BookLibraryLayout.useSidebarDock(maxWidth.value, maxHeight.value)
        val windowHeight = maxHeight
        val flatSidebarWidth = (maxWidth * .32f).coerceIn(200.dp, 280.dp)
        val short = split && SubscriptionViewport.shortSidebar(maxHeight.value)
        val keys =
            remember(activePodcasts) { listOf<String?>(null) + activePodcasts.map { it.key } }
        // Restore by subscription identity. A saved numeric page is unsafe after a reorder.
        val pager =
            if (!split && keys.size > 1 && (feed != null || hasFeed)) {
                remember(keys, pickerGeneration) {
                    PagerState(subscriptionPage(keys, selectedPodcastKey), 0f) { keys.size }
                }
            } else null
        // currentPage changes as the new feed crosses the viewport centre, including
        // a reversal. Never publish a preview to the playback queue.
        val viewport =
            SubscriptionViewport.resolve(
                keys,
                selectedPodcastKey,
                pager?.currentPage ?: -1,
                pager?.isScrollInProgress == true,
                selecting,
            )
        val headerPodcast = activePodcasts.firstOrNull { it.key == viewport.heading }
        if (viewport.queue != selectedPodcastKey) SideEffect { onPodcastSelected(viewport.queue) }
        // A sidebar card does not occupy a bottom dock across the whole screen.
        // Expand/collapse against the full-height player rather than drawing a
        // duplicate horizontal preview bar over the episode pane.
        val travel = with(density) { maxHeight.toPx() } - (if (sidebarDock) 0 else miniHeight)
        val detailTravel =
            if (miniEpisode != null && expanded?.id == miniEpisode.id) travel
            else with(density) { maxHeight.toPx() }
        val drag = rememberDraggableState { delta -> expansion.drag(delta, travel) }
        // Both mini-player presentations invoke the same expansion, playback and dismissal paths.
        val miniModifier =
            if (miniEpisode != null)
                Modifier.onSizeChanged { miniHeight = it.height }
                    .draggable(
                        state = drag,
                        orientation = Orientation.Vertical,
                        enabled = miniHeight > 0 && travel > 0f,
                        onDragStarted = { expansion.begin(miniEpisode.id) },
                        onDragStopped = { velocity ->
                            val open =
                                PlayerDragRule.shouldOpen(
                                    expansion.fraction,
                                    velocity,
                                    travel,
                                    density.density,
                                )
                            openPlayerId = if (open) expansion.episodeId else null
                            expansion.settle(open, if (travel > 0f) -velocity / travel else 0f)
                        },
                    )
            else Modifier
        val openMini: () -> Unit = {
            if (miniEpisode != null) {
                expansion.begin(miniEpisode.id)
                settlePlayer(true)
            }
        }
        val paletteCovers =
            remember(activePodcasts, subscriptions) {
                listOf(PodcastThemeArtwork.choose(subscriptions, null)) +
                    activePodcasts.map { it.artwork }
            }
        PagerPodcastTheme(
            store,
            paletteCovers,
            pager?.currentPage,
            pager?.currentPageOffsetFraction ?: 0f,
        ) {
            Scaffold(
                modifier =
                    if (expanded == null) Modifier.fillMaxSize()
                    else Modifier.fillMaxSize().clearAndSetSemantics {},
                snackbarHost = { if (expanded == null) SnackbarHost(snack) },
                topBar = {
                    if (
                        selecting ||
                            ((!split || activePodcasts.isEmpty()) &&
                                (hasFeed || subscriptions.isNotEmpty()))
                    )
                        TopAppBar(
                            title = {
                                if (!selecting) {
                                    PodcastSelector(
                                        store,
                                        activePodcasts,
                                        headerPodcast,
                                        podcastMenu,
                                        onMenuChanged = { podcastMenu = it },
                                        choosePodcast = ::choosePodcast,
                                    )
                                } else
                                    Text(
                                        selection.size.toString() + " selected",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                            },
                            navigationIcon = {
                                if (selecting)
                                    TextButton(onClick = { exitSelection() }) { Text("Close") }
                            },
                            actions = {
                                if (!selecting && (hasFeed || subscriptions.isNotEmpty())) {
                                    IconButton(onClick = { settings = true }) {
                                        Icon(
                                            painterResource(R.drawable.ic_settings_cog),
                                            contentDescription = "Settings",
                                        )
                                    }
                                }
                            },
                        )
                },
                bottomBar = {
                    if (selecting) {
                        SelectionBar(
                            shown,
                            selection,
                            bulkRunning,
                            onSelectionChanged = { selection = it },
                            bulk = ::bulk,
                        )
                    } else if (!sidebarDock && !settings && miniEpisode != null) {
                        MiniPlayerBar(
                            store,
                            player.playing(),
                            miniEpisode,
                            miniProgress,
                            miniModifier,
                            onOpen = openMini,
                            onToggle = { player.toggle() },
                            onDismiss = player.dismissAction(miniEpisode.id),
                            subtitle = miniSubtitle,
                            remaining = miniRemaining,
                        )
                    }
                },
            ) { insets ->
                val physicalBookFold = LocalBookFold.current
                val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                var rowOrigin by remember { mutableStateOf(Offset.Zero) }
                var rowSize by remember { mutableStateOf(IntSize.Zero) }
                val validBook =
                    physicalBookFold
                        ?.takeIf { split && activePodcasts.isNotEmpty() }
                        ?.let {
                            BookLibraryLayout.target(
                                it.left.toFloat(),
                                it.top.toFloat(),
                                it.right.toFloat(),
                                it.bottom.toFloat(),
                                rowOrigin.x,
                                rowOrigin.y,
                                rowSize.width.toFloat(),
                                rowSize.height.toFloat(),
                                density.density,
                                rtl,
                            )
                        }
                // Keep the existing sidebar and episode list mounted. Animate their measured
                // widths in one continuous transition, including when a fold reverses midway.
                var lastValidBook by
                    remember(rowSize.width, rtl) { mutableStateOf<LibraryBookSplit?>(null) }
                SideEffect { if (validBook != null) lastValidBook = validBook }
                val bookProgress by
                    animateFloatAsState(
                        if (validBook != null) 1f else 0f,
                        animationSpec = tween(380, easing = FastOutSlowInEasing),
                        label = "Library book posture",
                    )
                val geometry =
                    BookLibraryLayout.blend(
                        with(density) { flatSidebarWidth.toPx() },
                        density.density,
                        validBook ?: lastValidBook,
                        bookProgress,
                    )
                val sidebarWidth = with(density) { geometry.startWidth.toDp() }
                val dividerWidth = with(density) { geometry.dividerWidth.toDp() }
                Row(
                    Modifier.fillMaxSize().padding(insets).onGloballyPositioned { coordinates ->
                        rowOrigin = coordinates.positionInWindow()
                        rowSize = coordinates.size
                    }
                ) {
                    if (split && activePodcasts.isNotEmpty()) {
                        Column(
                            Modifier.width(sidebarWidth).fillMaxHeight(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            SubscriptionSidebar(
                                store,
                                activePodcasts,
                                selectedPodcastKey,
                                onChoose = ::choosePodcast,
                                onSettings = { settings = true },
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                short = short,
                                enabled = !selecting,
                            )
                            if (sidebarDock && !selecting && miniEpisode != null) {
                                val cardSize =
                                    BookLibraryLayout.cardSize(
                                            sidebarWidth.value,
                                            windowHeight.value,
                                        )
                                        .dp
                                SidebarMiniPlayer(
                                    store,
                                    player.playing(),
                                    miniEpisode,
                                    miniProgress,
                                    Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp)
                                        .size(cardSize)
                                        .then(miniModifier),
                                    onOpen = openMini,
                                    onToggle = { player.toggle() },
                                    onDismiss = player.dismissAction(miniEpisode.id),
                                    subtitle = miniSubtitle,
                                    remaining = miniRemaining,
                                )
                            }
                        }
                        // A separating physical hinge may occupy pixels; keep controls outside
                        // that gap. The visual divider stays centred inside it.
                        Box(
                            Modifier.width(dividerWidth)
                                .fillMaxHeight()
                                .background(MaterialTheme.colorScheme.background),
                            contentAlignment = Alignment.Center,
                        ) {
                            VerticalDivider()
                        }
                    }
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        if (split && !short && !selecting && activePodcasts.isNotEmpty()) {
                            Row(
                                Modifier.fillMaxWidth()
                                    .padding(horizontal = 12.dp)
                                    .heightIn(min = 56.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                PodcastSelectorArt(
                                    store,
                                    selectedPodcast?.artwork,
                                    32.dp,
                                    selectedPodcast?.audiobook == true,
                                )
                                Text(
                                    selectedPodcast?.displayName
                                        ?: stringResource(R.string.app_name),
                                    Modifier.weight(1f),
                                    style = MaterialTheme.typography.titleLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                IconButton(onClick = { settings = true }) {
                                    Icon(painterResource(R.drawable.ic_settings_cog), "Settings")
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                        val pane = Modifier.weight(1f).fillMaxWidth()
                        when {
                            subscriptions.isNotEmpty() && activePodcasts.isEmpty() ->
                                NoActivePodcasts(pane) {
                                    destination = SettingsDestination.SUBSCRIPTIONS
                                    settings = true
                                }
                            feed == null && !hasFeed ->
                                Welcome(
                                    store,
                                    pane,
                                    refreshing,
                                    addAbs = {
                                        absError = ""
                                        editAbs = true
                                    },
                                ) {
                                    addError = ""
                                    editFeed = true
                                }
                            else -> {
                                val pageContent: @Composable (String?, Modifier) -> Unit =
                                    { pageKey, modifier ->
                                        scrollStates.SaveableStateProvider(pageKey ?: "all") {
                                            val listState = rememberLazyListState()
                                            val isSelected = pageKey == selectedPodcastKey
                                            val pageEpisodes =
                                                if (isSelected) shown
                                                else
                                                    rememberVisibleEpisodes(
                                                        store,
                                                        feed,
                                                        revision,
                                                        pageKey,
                                                    )
                                            if (isSelected && pageKey == null) {
                                                LaunchedEffect(notificationOpenRequest) {
                                                    if (
                                                        notificationOpenRequest !=
                                                            handledNotification
                                                    ) {
                                                        handledNotification =
                                                            notificationOpenRequest
                                                        listState.scrollToItem(0)
                                                    }
                                                }
                                            }
                                            EpisodeList(
                                                store = store,
                                                modifier = modifier,
                                                listState = listState,
                                                episodes = pageEpisodes,
                                                downloadStates = downloadStates,
                                                refreshing = refreshing,
                                                error = error,
                                                selecting = selecting && isSelected,
                                                selection =
                                                    if (isSelected) selection else emptySet(),
                                                activeId = nowId,
                                                showSource = pageKey == null,
                                                emptyMessage =
                                                    when {
                                                        feed == null -> "No episodes yet"
                                                        activePodcasts
                                                            .firstOrNull { it.key == pageKey }
                                                            ?.audiobook == true ->
                                                            "No unfinished audiobooks"
                                                        else -> "Nothing left to ramble about."
                                                    },
                                                open = { id ->
                                                    if (
                                                        isSelected &&
                                                            pager?.isScrollInProgress != true
                                                    ) {
                                                        if (selecting) toggleSelection(id)
                                                        else {
                                                            expansion.begin(id)
                                                            settlePlayer(true)
                                                        }
                                                    }
                                                },
                                                hold = { id ->
                                                    if (
                                                        isSelected &&
                                                            pager?.isScrollInProgress != true
                                                    ) {
                                                        selecting = true
                                                        toggleSelection(id)
                                                    }
                                                },
                                            )
                                        }
                                    }
                                if (pager == null) {
                                    pageContent(selectedPodcastKey, pane)
                                } else
                                    key(pager) {
                                        HorizontalPager(
                                            state = pager,
                                            modifier = pane.clipToBounds(),
                                            key = { index -> keys[index] ?: "all" },
                                            userScrollEnabled =
                                                !selecting &&
                                                    expanded == null &&
                                                    !podcastMenu &&
                                                    !bulkRunning,
                                            flingBehavior =
                                                PagerDefaults.flingBehavior(
                                                    state = pager,
                                                    pagerSnapDistance = PagerSnapDistance.atMost(1),
                                                ),
                                        ) { index ->
                                            pageContent(keys[index], Modifier.fillMaxSize())
                                        }
                                    }
                            }
                        }
                    }
                }
            }
            if (expanded != null && detailTravel > 0f) {
                PlayerOverlay(
                    store = store,
                    player = player,
                    expanded = expanded,
                    expansion = expansion,
                    detailTravel = detailTravel,
                    docked = !sidebarDock && expanded.id == miniEpisode?.id,
                    miniProgress = miniProgress,
                    miniSubtitle = miniSubtitle,
                    miniRemaining = miniRemaining,
                    commentPickerVisible = commentConverterEpisodeId != null,
                    snack = snack,
                    scope = scope,
                    onOpenChange = { openPlayerId = it },
                    onClose = { settlePlayer(false) },
                ) { modifier, playerSwipe, scrollSwipe ->
                    EpisodeScreen(
                        store = store,
                        player = player,
                        chapterPicker = chapterPicker,
                        chapterImportRevision = chapterImportRevision,
                        onDownload = onDownload,
                        modifier = modifier,
                        ep = expanded,
                        status = downloadStates[expanded.id] ?: Store.NONE,
                        isCurrent = expanded.id == nowId,
                        onRemove = { confirmDeleteId = expanded.id },
                        onSpeed = { speedEpisodeId = expanded.id },
                        revision = revision,
                        playerSwipe = playerSwipe,
                        scrollSwipe = scrollSwipe,
                        miniProgress = miniProgress,
                        swapUnfoldedPlayer = swapUnfoldedPlayer,
                        onCollapsePlayer = { settlePlayer(false) },
                        commentConverterOpen = commentConverterEpisodeId == expanded.id,
                        onCommentConverter = { opened ->
                            commentConverterEpisodeId = if (opened) expanded.id else null
                        },
                    )
                }
            }
        }
    }
    speedEpisodeId?.let(store::find)?.let { episode ->
        key(episode.id) {
            SpeedControl(store.episodeSpeed(episode.id), { speedEpisodeId = null }) { value ->
                store.setEpisodeSpeed(episode.id, value)
                speedEpisodeId = null
            }
        }
    }
    confirmDeleteId?.let(store::find)?.let { ep ->
        val isPending = downloadStates[ep.id] == Store.PENDING

        RemoveDownloadDialog(
            store,
            ep,
            isPending,
            onDismiss = { confirmDeleteId = null },
            onConfirm = {
                confirmDeleteId = null
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { store.removeDownload(ep.id) }
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        snack.showSnackbar("Couldn’t remove the download.")
                    }
                }
            },
        )
    }
}

@Composable
private fun rememberDownloadStates(store: Store, catalogRevision: Int): State<Map<String, Int>> =
    produceState<Map<String, Int>>(emptyMap(), catalogRevision) {
        do {
            value = withContext(Dispatchers.IO) { store.downloadStates() }
            if (Store.PENDING !in value.values) break
            delay(1600)
        } while (true)
    }

@Composable
private fun rememberVisibleEpisodes(
    store: Store,
    feed: Feed?,
    revision: Int,
    selectedPodcastKey: String?,
): List<Feed.Episode> {
    // Use the same ordered rows for browsing and autoplay.
    val ordered = remember(feed) { PlaybackOrder.oldestFirst(feed?.episodes.orEmpty()) }
    val shown =
        remember(ordered, revision, selectedPodcastKey) {
            PlaybackOrder.filterEpisodes(
                ordered,
                selectedPodcastKey,
                store::episodeSubscriptionKey,
                store::listened,
            )
        }
    return shown
}

@Composable
private fun RemoveDownloadDialog(
    store: Store,
    ep: Feed.Episode,
    isPending: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { onDismiss() },
        title = { Text(if (isPending) "Cancel download?" else "Remove download?") },
        text = {
            app.ramblepodcast.ui.common.DownloadRemovalContent(
                store,
                ep,
                ep.title,
                store.episodeShowName(ep.id),
                isPending,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(if (isPending) "Cancel download" else "Remove") }
        },
        dismissButton = { TextButton(onClick = { onDismiss() }) { Text("Cancel") } },
    )
}
