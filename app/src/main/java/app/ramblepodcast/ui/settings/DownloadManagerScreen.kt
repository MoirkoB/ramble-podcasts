package app.ramblepodcast.ui.settings

import app.ramblepodcast.data.Store
import app.ramblepodcast.ui.common.SettingsBackButton

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun DownloadManagerScreen(
    store: Store,
    catalogRevision: Int,
    revision: Int,
    folderError: String,
    chooseFolder: () -> Unit,
    useAppStorage: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var episodes by remember(store) { mutableStateOf<List<Store.SavedEpisode>?>(null) }
    var problem by remember(store) { mutableStateOf<String?>(null) }
    var confirmation by remember(store) { mutableStateOf<Store.SavedEpisode?>(null) }
    var removing by remember(store) { mutableStateOf(false) }
    var choosingStorage by rememberSaveable { mutableStateOf(false) }
    var request by remember(store) { mutableIntStateOf(0) }

    LaunchedEffect(store, catalogRevision, request) {
        try {
            episodes = withContext(Dispatchers.IO) { store.savedEpisodes().toList() }
            problem = null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            problem = "Couldn't load downloads."
        }
    }

    Scaffold(
        topBar = {
            Row(
                Modifier.fillMaxWidth()
                    .padding(start = 4.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SettingsBackButton(onClick = onClose)
                Text("Manage Downloads", style = MaterialTheme.typography.titleLarge)
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            ListItem(
                headlineContent = { Text("Download location") },
                supportingContent = {
                    val location = remember(revision) { store.downloadFolderLabel() }
                    Text(if (location == "App storage") location else "$location · Audiobooks use app storage")
                },
                trailingContent = {
                    TextButton(onClick = { choosingStorage = true }) { Text("Change") }
                },
            )
            if (folderError.isNotBlank() && !choosingStorage) {
                Text(
                    folderError,
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    color = MaterialTheme.colorScheme.error,
                )
            }
            HorizontalDivider()
            val snapshot = episodes
            if (snapshot == null || snapshot.isEmpty()) {
                Box(
                    Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        problem != null ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(problem.orEmpty())
                                TextButton(onClick = { request++ }) { Text("Retry") }
                            }
                        snapshot == null -> CircularProgressIndicator()
                        else ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("No downloads", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Episodes and audiobooks saved for offline listening appear here.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                    }
                }
            } else {
                val total =
                    remember(snapshot) {
                        snapshot.fold(0L) { sum, entry ->
                            val bytes = entry.bytes.coerceAtLeast(0)
                            if (Long.MAX_VALUE - sum < bytes) Long.MAX_VALUE else sum + bytes
                        }
                    }
                val unknown = remember(snapshot) { snapshot.any { it.bytes < 0 } }
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(start = 20.dp, end = 12.dp, bottom = 24.dp),
                ) {
                    item {
                        val count = if (snapshot.size == 1) "1 download" else "${snapshot.size} downloads"
                        val totalLabel = Formatter.formatFileSize(context, total)
                        val summary =
                            when {
                                !unknown -> "$count · $totalLabel"
                                total > 0L -> "$count · At least $totalLabel"
                                else -> count
                            }
                        Text(
                            summary,
                            Modifier.padding(vertical = 12.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        problem?.let {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(it, color = MaterialTheme.colorScheme.error)
                                TextButton(onClick = { request++ }) { Text("Retry") }
                            }
                        }
                        HorizontalDivider()
                    }
                    items(snapshot, key = { it.id }) { episode ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    episode.title.ifBlank { "Untitled episode" },
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                val size =
                                    if (episode.bytes >= 0L)
                                        Formatter.formatFileSize(context, episode.bytes)
                                    else "Size unknown"
                                val source = episode.showName.ifBlank { "Unknown show" }
                                Text(
                                    "$source · $size",
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                if (episode.warning.isNotBlank())
                                    Text(
                                        episode.warning,
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                            }
                            TextButton(enabled = !removing, onClick = { confirmation = episode }) {
                                Text("Remove")
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }

    if (choosingStorage) {
        DownloadFolderDialog(
            store,
            revision,
            folderError,
            chooseFolder,
            useAppStorage,
            onDismiss = { choosingStorage = false },
        )
    }

    confirmation?.let { episode ->
        AlertDialog(
            onDismissRequest = { confirmation = null },
            title = { Text("Remove download?") },
            text = {
                Text(
                    "“${episode.title.ifBlank { "Untitled episode" }}” will no longer be available offline."
                )
            },
            dismissButton = { TextButton(onClick = { confirmation = null }) { Text("Cancel") } },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmation = null
                        removing = true
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) { store.removeDownload(episode.id) }
                                request++
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                problem = "Couldn't remove the download."
                            } finally {
                                removing = false
                            }
                        }
                    }
                ) {
                    Text("Remove", color = MaterialTheme.colorScheme.error)
                }
            },
        )
    }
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
                Text("Current: ${remember(revision) { store.downloadFolderLabel() }}")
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
