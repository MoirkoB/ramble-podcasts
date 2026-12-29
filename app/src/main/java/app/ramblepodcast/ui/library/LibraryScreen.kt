@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
)

package app.ramblepodcast.ui.library

import app.ramblepodcast.R
import app.ramblepodcast.data.Feed
import app.ramblepodcast.data.Store
import app.ramblepodcast.playback.Playback
import app.ramblepodcast.playback.PlaybackOrder
import app.ramblepodcast.ui.common.SettingsBackButton
import app.ramblepodcast.ui.player.ChapterPicker
import app.ramblepodcast.ui.player.EpisodeScreen
import app.ramblepodcast.ui.player.MiniPlayerBar
import app.ramblepodcast.ui.player.PhonePlayback
import app.ramblepodcast.ui.player.PlayerDragRule
import app.ramblepodcast.ui.player.PlayerExpansionState
import app.ramblepodcast.ui.player.PlayerOverlay
import app.ramblepodcast.ui.player.SpeedControl
import app.ramblepodcast.ui.player.miniPlayerProgress
import app.ramblepodcast.ui.settings.BackupScreen
import app.ramblepodcast.ui.settings.DownloadManagerScreen
import app.ramblepodcast.ui.settings.FeedDialog
import app.ramblepodcast.ui.settings.SettingsScreen
import app.ramblepodcast.ui.settings.PodcastManagerScreen
import app.ramblepodcast.ui.settings.AbsDialog
import app.ramblepodcast.ui.settings.Welcome

import android.media.MediaMetadata
import android.media.session.PlaybackState
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
    var podcastsOpen by rememberSaveable { mutableStateOf(false) }
    var downloadManagerOpen by rememberSaveable { mutableStateOf(false) }
    var backupOpen by rememberSaveable { mutableStateOf(false) }
    var commentConverterEpisodeId by rememberSaveable { mutableStateOf<String?>(null) }
    var editAbs by remember { mutableStateOf(false) }
    var absAttempt by remember { mutableStateOf<Long?>(null) }
    var absError by remember { mutableStateOf("") }
    var editFeed by remember { mutableStateOf(false) }
    var speedEpisode by remember { mutableStateOf<Feed.Episode?>(null) }
    var confirmDelete by remember { mutableStateOf<Feed.Episode?>(null) }
    var addingFromKeys by remember { mutableStateOf<Set<String>?>(null) }
    var addError by remember { mutableStateOf("") }
    var podcastMenu by remember { mutableStateOf(false) }
    val activePodcasts = remember(subscriptions) { subscriptions.filter { it.visibility.phone } }
    val selectedPodcast = activePodcasts.firstOrNull { it.key == podcastKey }
    val selectedPodcastKey = selectedPodcast?.key

    var selecting by remember { mutableStateOf(false) }
    var selection by remember { mutableStateOf(emptySet<String>()) }
    var bulkRunning by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var openPlayerId by rememberSaveable { mutableStateOf<String?>(null) }
    val expansion = remember { PlayerExpansionState(openPlayerId) }
    var miniHeight by remember { mutableIntStateOf(0) }
    fun settlePlayer(open: Boolean) {
        if (!open) commentConverterEpisodeId = null
        openPlayerId = if (open) expansion.episodeId else null
        scope.launch { expansion.settle(open) }
    }
    LaunchedEffect(player.startupPlayerId) {
        val id = player.consumeStartupPlayerId() ?: return@LaunchedEffect
        if (
            selecting ||
                backupOpen ||
                podcastsOpen ||
                commentConverterEpisodeId != null ||
                downloadManagerOpen ||
                editFeed ||
                !player.shouldOpenPlayerOnEntry(id) ||
                expansion.episodeId == id
        )
            return@LaunchedEffect
        settings = false
        expansion.begin(id)
        settlePlayer(true)
    }
    fun exitSelection() {
        selecting = false
        selection = emptySet()
    }
    fun toggleSelection(id: String) {
        selection = if (id in selection) selection - id else selection + id
    }
    fun choosePodcast(key: String?) {
        podcastMenu = false
        if (podcastKey == key) return
        onPodcastSelected(key)
        exitSelection()
        scope.launch { listState.scrollToItem(0) }
    }
    LaunchedEffect(notificationOpenRequest) {
        if (notificationOpenRequest == 0) return@LaunchedEffect
        player.consumeStartupPlayerId()
        settings = false
        podcastsOpen = false
        backupOpen = false
        downloadManagerOpen = false
        editFeed = false
        speedEpisode = null
        confirmDelete = null
        settlePlayer(false)
        choosePodcast(null)
        exitSelection()
        listState.scrollToItem(0)
    }
    LaunchedEffect(podcastKey, selectedPodcastKey, subscriptions) {
        if (podcastKey != null && selectedPodcastKey == null && subscriptions.isNotEmpty()) {
            onPodcastSelected(null)
            exitSelection()
            listState.scrollToItem(0)
        }
    }

    val downloadStates by rememberDownloadStates(store, catalogRevision)

    val shown =
        rememberVisibleEpisodes(
            store,
            feed,
            revision,
            selectedPodcastKey,
        )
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
    val expanded = expansion.episodeId?.let(store::find)
    val swapUnfoldedPlayer = remember(revision) { store.swapUnfoldedPlayer() }
    val snack = remember { SnackbarHostState() }
    fun bulk(action: EpisodeAction) {
        val targets = selection.mapNotNull(store::find)
        if (targets.isEmpty() || bulkRunning) return
        bulkRunning = true
        scope.launch {
            val result = withContext(Dispatchers.IO) { applyEpisodeAction(store, targets, action) }
            bulkRunning = false
            exitSelection()
            if (result.isNotEmpty()) snack.showSnackbar(result)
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
    if (podcastsOpen) {
        PodcastManagerScreen(
            store,
            subscriptions,
            onAdd = {
                addError = ""
                editFeed = true
            },
            onAddAbs = { absError = ""; editAbs = true },
            onClose = { podcastsOpen = false },
        )
        return
    }
    if (backupOpen) {
        BackupScreen(store) { backupOpen = false }
        return
    }
    if (downloadManagerOpen) {
        BackHandler { downloadManagerOpen = false }
        DownloadManagerScreen(
            store = store,
            catalogRevision = catalogRevision,
            revision = revision,
            folderError = folderError,
            chooseFolder = chooseFolder,
            useAppStorage = useAppStorage,
            onClose = { downloadManagerOpen = false },
        )
        return
    }
    BackHandler(settings || selecting) { if (settings) settings = false else exitSelection() }
    BackHandler(expanded != null) { settlePlayer(false) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val travel = with(density) { maxHeight.toPx() } - miniHeight
        val detailTravel =
            if (miniEpisode != null && expanded?.id == miniEpisode.id) travel
            else with(density) { maxHeight.toPx() }
        val drag = rememberDraggableState { delta -> expansion.drag(delta, travel) }
        Scaffold(
            modifier =
                if (expanded == null) Modifier.fillMaxSize()
                else Modifier.fillMaxSize().clearAndSetSemantics {},
            snackbarHost = { if (expanded == null) SnackbarHost(snack) },
            topBar = {
                TopAppBar(
                    title = {
                        if (!selecting && !settings) {
                            PodcastSelector(
                                store,
                                activePodcasts,
                                selectedPodcast,
                                podcastMenu,
                                onMenuChanged = { podcastMenu = it },
                                choosePodcast = ::choosePodcast,
                            )
                        } else
                            Text(
                                if (selecting) selection.size.toString() + " selected"
                                else "Settings",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                    },
                    navigationIcon = {
                        if (selecting) TextButton(onClick = { exitSelection() }) { Text("Close") }
                        else if (settings) SettingsBackButton(onClick = { settings = false })
                    },
                    actions = {
                        if (!selecting && hasFeed && !settings) {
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
                } else if (!settings && miniEpisode != null) {
                    MiniPlayerBar(
                        store,
                        player.playing(),
                        miniEpisode,
                        miniProgress,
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
                                    expansion.settle(
                                        open,
                                        if (travel > 0f) -velocity / travel else 0f,
                                    )
                                },
                            ),
                        onOpen = {
                            expansion.begin(miniEpisode.id)
                            settlePlayer(true)
                        },
                        onToggle = { player.toggle() },
                        onDismiss = player.dismissAction(miniEpisode.id),
                    )
                }
            },
        ) { insets ->
            val area = Modifier.fillMaxSize()

            Crossfade(
                targetState = settings,
                modifier = area.padding(insets),
                animationSpec = tween(160),
                label = "screen transition",
            ) { showSettings ->
                when {
                    showSettings ->
                        SettingsScreen(
                            store,
                            area,
                            { podcastsOpen = true },
                            { downloadManagerOpen = true },
                            { backupOpen = true },
                            revision,
                            onEpisodeNotifications,
                        )

                    subscriptions.isNotEmpty() && activePodcasts.isEmpty() ->
                        NoActivePodcasts(area) { settings = true; podcastsOpen = true }
                    feed == null && !hasFeed ->
                        Welcome(store, area, refreshing, addAbs = { absError = ""; editAbs = true }) {
                            addError = ""
                            editFeed = true
                        }
                    else ->
                        EpisodeList(
                            store = store,
                            modifier = area,
                            listState = listState,
                            episodes = shown,
                            downloadStates = downloadStates,
                            refreshing = refreshing,
                            error = error,
                            selecting = selecting,
                            selection = selection,
                            showSource = selectedPodcastKey == null && activePodcasts.size > 1,
                            emptyMessage =
                                when {
                                    feed == null -> "Pull down to refresh."
                                    selectedPodcast?.audiobook == true -> "No unfinished audiobooks."
                                    feed.episodes.isEmpty() -> "No episodes yet."
                                    else -> "Nothing left to ramble about."
                                },
                            open = { id ->
                                if (selecting) toggleSelection(id)
                                else {
                                    expansion.begin(id)
                                    settlePlayer(true)
                                }
                            },
                            hold = { id ->
                                selecting = true
                                toggleSelection(id)
                            },
                        )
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
                docked = expanded.id == miniEpisode?.id,
                miniProgress = miniProgress,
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
                    onRemove = { confirmDelete = expanded },
                    onSpeed = { speedEpisode = expanded },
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
    speedEpisode?.let { episode ->
        key(episode.id) {
            SpeedControl(store.episodeSpeed(episode.id), { speedEpisode = null }) { value ->
                store.setEpisodeSpeed(episode.id, value)
                speedEpisode = null
            }
        }
    }
    confirmDelete?.let { ep ->
        val isPending = downloadStates[ep.id] == Store.PENDING

        RemoveDownloadDialog(
            isPending,
            onDismiss = { confirmDelete = null },
            onConfirm = {
                store.removeDownload(ep.id)
                confirmDelete = null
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
    val phoneOrder = remember(shown) { shown.map { it.id } }
    SideEffect { store.publishPhonePlaybackOrder(phoneOrder) }

    return shown
}

@Composable
private fun RemoveDownloadDialog(isPending: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = { onDismiss() },
        title = { Text(if (isPending) "Cancel download?" else "Remove download?") },
        text = { Text("Your listening progress will be kept.") },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(if (isPending) "Cancel download" else "Remove") }
        },
        dismissButton = { TextButton(onClick = { onDismiss() }) { Text("Keep it") } },
    )
}
