@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.ramblepodcast.ui.settings

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.ramblepodcast.data.Feed
import app.ramblepodcast.data.Store
import app.ramblepodcast.data.hardcover.HardcoverApi
import app.ramblepodcast.data.hardcover.HardcoverSync
import app.ramblepodcast.ui.common.SettingsBackButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class HardcoverState(
    val username: String,
    val connected: Boolean,
    val enabled: Boolean,
    val reconnect: Boolean,
    val message: String,
    val books: List<HardcoverSync.Book>,
)

private fun HardcoverSync.snapshot() =
    HardcoverState(username(), connected(), enabled(), reconnectRequired(), message(), books())

@Composable
internal fun HardcoverScreen(
    store: Store,
    back: () -> Unit,
    embedded: Boolean,
    onBusyChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val sync =
        remember(context.applicationContext) { HardcoverSync.get(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf(sync.snapshot()) }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var showBooks by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf<Feed.Episode?>(null) }
    var candidates by remember { mutableStateOf<List<HardcoverApi.Read>>(emptyList()) }
    var showDisconnect by remember { mutableStateOf(false) }

    fun refresh() {
        state = sync.snapshot()
    }
    fun perform(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        notice = ""
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                notice = HardcoverSync.safeError(failure)
            } finally {
                refresh()
                busy = false
            }
        }
    }
    fun choose(episode: Feed.Episode) {
        perform {
            val result = withContext(Dispatchers.IO) { sync.candidates() }
            candidates = result
            target = episode
            showBooks = false
        }
    }

    LaunchedEffect(busy) { onBusyChange(busy) }
    DisposableEffect(Unit) { onDispose { onBusyChange(false) } }
    // Conflate multi-key edits and read the local queue only when its contents change.
    DisposableEffect(sync) {
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        val update = Runnable { refresh() }
        val unsubscribe =
            sync.observe {
                handler.removeCallbacks(update)
                handler.post(update)
            }
        refresh()
        onDispose {
            unsubscribe.run()
            handler.removeCallbacks(update)
        }
    }

    Scaffold(
        contentWindowInsets =
            if (embedded) WindowInsets(0, 0, 0, 0) else ScaffoldDefaults.contentWindowInsets,
        topBar = {
            TopAppBar(
                title = { Text("Hardcover") },
                navigationIcon = { if (!embedded) SettingsBackButton(back, enabled = !busy) },
                windowInsets =
                    if (embedded) WindowInsets(0, 0, 0, 0) else TopAppBarDefaults.windowInsets,
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            if (state.connected) state.username else "Connect Hardcover",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        if (!state.connected) {
                            Text(
                                "Sync audiobook progress to Hardcover.",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        if (!state.connected || state.reconnect) {
                            Button(
                                enabled = !busy,
                                onClick = {
                                    perform {
                                        val url =
                                            withContext(Dispatchers.IO) {
                                                sync.beginAuthorization()
                                            }
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, url.toUri())
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(if (state.connected) "Reconnect" else "Connect")
                            }
                        }
                        if (state.connected) {
                            ListItem(
                                headlineContent = { Text("Sync progress") },
                                supportingContent = {
                                    Text("Whole-book percentage, one way to Hardcover.")
                                },
                                trailingContent = {
                                    Switch(state.enabled, onCheckedChange = null, enabled = !busy)
                                },
                                colors =
                                    ListItemDefaults.colors(containerColor = Color.Transparent),
                                modifier =
                                    Modifier.toggleable(
                                        state.enabled,
                                        enabled = !busy,
                                        role = Role.Switch,
                                    ) { enabled ->
                                        sync.setEnabled(enabled)
                                        if (enabled) store.queueCurrentHardcover()
                                        refresh()
                                    },
                            )
                            if (!state.reconnect) {
                                OutlinedButton(
                                    onClick = { showBooks = true },
                                    enabled = !busy,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text("Match an audiobook")
                                }
                                if (state.enabled)
                                    TextButton(
                                        enabled = !busy,
                                        onClick = {
                                            perform {
                                                withContext(Dispatchers.IO) {
                                                    store.queueCurrentHardcover()
                                                    sync.retry()
                                                    sync.flush { true }
                                                }
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text("Sync now")
                                    }
                            }
                            TextButton(
                                enabled = !busy,
                                onClick = { showDisconnect = true },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Disconnect")
                            }
                        }
                        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        val error = notice.ifEmpty { state.message }
                        if (error.isNotEmpty()) {
                            Text(
                                error,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
            if (state.connected && state.books.isNotEmpty()) {
                item {
                    Text(
                        "Audiobooks",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
                items(state.books, key = { it.id }) { book ->
                    val episode = store.find(book.id)
                    val status =
                        when {
                            book.manual -> book.error.ifEmpty { "Not linked" }
                            !state.enabled -> "Sync paused"
                            book.libraryId == 0 -> "Finding a match"
                            book.pending() -> "Pending · ${book.percent}%"
                            book.sent >= 0 -> "Synced · ${book.sent}%"
                            else -> "Linked"
                        }
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                            ListItem(
                                headlineContent = {
                                    Text(book.title, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                },
                                supportingContent = {
                                    Column {
                                        if (book.matchedTitle.isNotEmpty()) Text(book.matchedTitle)
                                        Text(
                                            status,
                                            color =
                                                if (book.manual) MaterialTheme.colorScheme.error
                                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            )
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                if (episode != null && !state.reconnect) {
                                    TextButton(enabled = !busy, onClick = { choose(episode) }) {
                                        Text(if (book.libraryId > 0) "Change match" else "Match")
                                    }
                                }
                                if (book.libraryId > 0) {
                                    TextButton(
                                        enabled = !busy,
                                        onClick = {
                                            perform {
                                                withContext(Dispatchers.IO) { sync.unlink(book.id) }
                                            }
                                        },
                                    ) {
                                        Text("Unlink")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDisconnect) {
        AlertDialog(
            onDismissRequest = { showDisconnect = false },
            title = { Text("Disconnect Hardcover?") },
            text = { Text("Stops syncing and removes the saved book matches from this device.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDisconnect = false
                        perform { withContext(Dispatchers.IO) { sync.disconnect() } }
                    }
                ) {
                    Text("Disconnect")
                }
            },
            dismissButton = { TextButton(onClick = { showDisconnect = false }) { Text("Cancel") } },
        )
    }

    if (showBooks) {
        val episodes =
            remember(showBooks, state.books) {
                store
                    .hardcoverBooks()
                    .sortedWith(
                        compareByDescending<Feed.Episode> { it.id == store.lastId() }
                            .thenByDescending {
                                store.position(it.id) > 0 && !store.listened(it.id)
                            }
                            .thenBy { it.title.lowercase() }
                    )
            }
        var filter by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { if (!busy) showBooks = false },
            title = { Text("Choose an audiobook") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        filter,
                        { filter = it },
                        singleLine = true,
                        label = { Text("Search audiobooks") },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                    )
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(
                            episodes.filter {
                                it.title.contains(filter, true) || it.author.contains(filter, true)
                            },
                            key = { it.id },
                        ) { ep ->
                            val percent = store.hardcoverPercentage(ep)
                            ListItem(
                                headlineContent = { Text(ep.title) },
                                supportingContent = {
                                    Text(ep.author.ifEmpty { "Audiobookshelf" })
                                },
                                trailingContent = { if (percent >= 0) Text("$percent%") },
                                colors =
                                    ListItemDefaults.colors(containerColor = Color.Transparent),
                                modifier =
                                    Modifier.clickable(enabled = !busy && percent >= 0) {
                                        choose(ep)
                                    },
                            )
                        }
                    }
                    if (episodes.isEmpty()) Text("No Audiobookshelf titles available.")
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (notice.isNotEmpty()) Text(notice, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(enabled = !busy, onClick = { showBooks = false }) { Text("Cancel") }
            },
        )
    }

    target?.let { episode ->
        var filter by remember(episode.id) { mutableStateOf("") }
        val assignedIds =
            remember(episode.id, state.books) {
                state.books
                    .filter { it.id != episode.id && it.libraryId > 0 }
                    .map { it.libraryId }
                    .toSet()
            }
        val ordered =
            remember(episode.id, episode.title, candidates) {
                candidates.sortedWith(
                    compareByDescending<HardcoverApi.Read> {
                            it.title.equals(episode.title, ignoreCase = true)
                        }
                        .thenBy { it.title.lowercase() }
                )
            }
        AlertDialog(
            onDismissRequest = { if (!busy) target = null },
            title = { Text("Match to Hardcover") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(episode.title, style = MaterialTheme.typography.titleSmall)
                    OutlinedTextField(
                        filter,
                        { filter = it },
                        singleLine = true,
                        label = { Text("Filter currently reading") },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                    )
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(
                            ordered.filter {
                                it.title.contains(filter, true) ||
                                    it.authors.contains(filter, true) ||
                                    it.bookId.toString() == filter.trim()
                            },
                            key = { it.libraryId },
                        ) { read ->
                            val assigned = read.libraryId in assignedIds
                            val selectable = read.eligible() && !assigned
                            ListItem(
                                headlineContent = { Text(read.title) },
                                supportingContent = {
                                    Column {
                                        if (read.authors.isNotEmpty()) Text(read.authors)
                                        Text(read.editionLabel())
                                        Text(if (assigned) "Already linked" else "#${read.bookId}")
                                    }
                                },
                                trailingContent = {
                                    if (read.percent >= 0) Text("${read.percent}%")
                                },
                                colors =
                                    ListItemDefaults.colors(containerColor = Color.Transparent),
                                modifier =
                                    Modifier.clickable(enabled = !busy && selectable) {
                                        perform {
                                            withContext(Dispatchers.IO) {
                                                sync.link(
                                                    episode.id,
                                                    episode.title,
                                                    episode.author,
                                                    store.hardcoverPercentage(episode),
                                                    read.libraryId,
                                                    read.readId,
                                                )
                                                store.queueHardcoverBook(episode.id, true)
                                            }
                                            target = null
                                        }
                                    },
                            )
                        }
                    }
                    if (ordered.none { it.eligible() })
                        Text(
                            "Set the book to Currently Reading in Hardcover, with an edition that has a length."
                        )
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (notice.isNotEmpty()) Text(notice, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(enabled = !busy, onClick = { choose(episode) }) { Text("Refresh") }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { target = null }) { Text("Cancel") }
            },
        )
    }
}
