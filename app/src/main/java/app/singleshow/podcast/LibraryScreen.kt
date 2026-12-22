@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
)

package app.singleshow.podcast

import android.content.Context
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
import androidx.compose.ui.platform.LocalContext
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
) {
    val context = LocalContext.current
    val feed = remember(revision) { store.feed }
    val hasFeed = remember(revision) { store.hasFeed() }
    var settings by rememberSaveable { mutableStateOf(false) }
    var downloadManagerOpen by rememberSaveable { mutableStateOf(false) }
    var backupOpen by rememberSaveable { mutableStateOf(false) }
    var commentConverterEpisodeId by rememberSaveable { mutableStateOf<String?>(null) }
    val restoreGeneration = remember(revision) { store.restoreGeneration }
    var editFeed by remember { mutableStateOf(false) }
    var speedEpisode by remember { mutableStateOf<Feed.Episode?>(null) }
    var confirmDelete by remember { mutableStateOf<Feed.Episode?>(null) }
    var addingFromKeys by remember { mutableStateOf<Set<String>?>(null) }
    var addError by remember { mutableStateOf("") }
    val listPrefs =
        remember(context) { context.getSharedPreferences("episode_list", Context.MODE_PRIVATE) }
    var savedStatusFilter by rememberSaveable {
        mutableIntStateOf(listPrefs.getInt("status_filter", EpisodeFilter.ALL))
    }
    val statusFilter = EpisodeFilter.normalize(savedStatusFilter)
    var onlyDownloads by rememberSaveable {
        mutableStateOf(listPrefs.getBoolean("downloaded_only", false))
    }
    var viewMenu by rememberSaveable { mutableStateOf(false) }
    var podcastMenu by remember { mutableStateOf(false) }
    val activePodcasts = remember(subscriptions) { subscriptions.filter { it.active } }
    val selectedPodcast = activePodcasts.firstOrNull { it.key == podcastKey }
    val selectedPodcastKey = selectedPodcast?.key

    LaunchedEffect(restoreGeneration) {
        if (restoreGeneration > 0) {
            savedStatusFilter = listPrefs.getInt("status_filter", EpisodeFilter.ALL)
            onlyDownloads = listPrefs.getBoolean("downloaded_only", false)
        }
    }
    var choosingStorage by remember { mutableStateOf(false) }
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
                commentConverterEpisodeId != null ||
                downloadManagerOpen ||
                editFeed ||
                choosingStorage ||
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
            statusFilter,
            onlyDownloads,
            downloadStates,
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
    val artworkColors = remember(revision) { store.episodeArtworkColors() }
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
    if (backupOpen) {
        BackupScreen(store) { backupOpen = false }
        return
    }
    if (downloadManagerOpen) {
        BackHandler { downloadManagerOpen = false }
        DownloadManagerScreen(store, catalogRevision) { downloadManagerOpen = false }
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
                            val active = statusFilter != EpisodeFilter.ALL || onlyDownloads
                            IconButton(onClick = { viewMenu = true }) {
                                BadgedBox(badge = { if (active) Badge() }) {
                                    Icon(
                                        painterResource(R.drawable.ic_list_controls),
                                        contentDescription = "Filter episodes",
                                    )
                                }
                            }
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
                            folderError,
                            area,
                            {
                                addError = ""
                                editFeed = true
                            },
                            { choosingStorage = true },
                            { downloadManagerOpen = true },
                            { backupOpen = true },
                            revision,
                            subscriptions,
                        )

                    subscriptions.isNotEmpty() && subscriptions.none { it.active } ->
                        NoActivePodcasts(area) { settings = true }
                    feed == null && !hasFeed ->
                        Welcome(store, area, refreshing) {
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
                                    feed.episodes.isEmpty() ||
                                        (selectedPodcastKey != null &&
                                            statusFilter == EpisodeFilter.ALL &&
                                            !onlyDownloads) -> "No episodes yet."
                                    else -> "No matching episodes."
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
                artworkColors = artworkColors,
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
    if (viewMenu)
        EpisodeListFilters(statusFilter, onlyDownloads, { viewMenu = false }) { status, saved ->
            val changed = statusFilter != status || onlyDownloads != saved
            savedStatusFilter = status
            onlyDownloads = saved
            viewMenu = false
            listPrefs
                .edit()
                .putInt("status_filter", status)
                .putBoolean("downloaded_only", saved)
                .apply()
            if (changed) scope.launch { listState.scrollToItem(0) }
        }
    if (choosingStorage)
        DownloadFolderDialog(
            store,
            revision,
            folderError,
            chooseFolder,
            useAppStorage,
            onDismiss = { choosingStorage = false },
        )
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
    statusFilter: Int,
    onlyDownloads: Boolean,
    downloadStates: Map<String, Int>,
    revision: Int,
    selectedPodcastKey: String?,
): List<Feed.Episode> {
    // Keep playback order tied to the same filtered rows the listener can see.
    val shown =
        remember(feed, statusFilter, onlyDownloads, downloadStates, revision, selectedPodcastKey) {
            feed
                ?.episodes
                ?.filter { ep ->
                    (selectedPodcastKey == null ||
                        store.episodeSubscriptionKey(ep.id) == selectedPodcastKey) &&
                        (!onlyDownloads || downloadStates[ep.id] == Store.DOWNLOADED) &&
                        when (statusFilter) {
                            EpisodeFilter.UNPLAYED -> !store.listened(ep.id)
                            EpisodeFilter.PLAYED -> store.listened(ep.id)
                            else -> true
                        }
                }
                .orEmpty()
        }
    val autoPlayNext = remember(revision) { store.autoPlayNext() }
    val phoneOrder =
        remember(shown, autoPlayNext, statusFilter, onlyDownloads) {
            Store.PhonePlaybackOrder(
                if (autoPlayNext) shown.map { it.id } else emptyList(),
                statusFilter,
                onlyDownloads,
            )
        }
    SideEffect { store.publishPhonePlaybackOrder(phoneOrder) }

    return shown
}

@Composable
private fun DownloadFolderDialog(
    store: Store,
    revision: Int,
    folderError: String,
    chooseFolder: () -> Unit,
    useAppStorage: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { onDismiss() },
        title = { Text("Download location") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Current: ${remember(revision){store.downloadFolderLabel()}}")
                Text("Existing downloads stay where they are.")
                if (folderError.isNotEmpty())
                    Text(folderError, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { TextButton(onClick = { chooseFolder() }) { Text("Choose folder") } },
        dismissButton = {
            TextButton(
                onClick = {
                    useAppStorage()
                    onDismiss()
                }
            ) {
                Text("Use app storage")
            }
        },
    )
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
