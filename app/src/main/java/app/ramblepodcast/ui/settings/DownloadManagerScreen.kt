package app.ramblepodcast.ui.settings

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.ramblepodcast.R
import app.ramblepodcast.data.Store
import app.ramblepodcast.ui.common.DownloadRemovalContent
import app.ramblepodcast.ui.common.SettingsBackButton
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
    embedded: Boolean = false,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var episodes by remember(store) { mutableStateOf<List<Store.SavedEpisode>?>(null) }
    var problem by remember(store) { mutableStateOf<String?>(null) }
    var confirmation by remember(store) { mutableStateOf<Store.SavedEpisode?>(null) }
    var removing by remember(store) { mutableStateOf(false) }
    var choosingStorage by rememberSaveable { mutableStateOf(false) }
    var request by remember(store) { mutableIntStateOf(0) }
    var preferencesExpanded by rememberSaveable { mutableStateOf(false) }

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
        contentWindowInsets =
            if (embedded) WindowInsets(0, 0, 0, 0) else ScaffoldDefaults.contentWindowInsets,
        topBar = {
            Row(
                Modifier.fillMaxWidth()
                    .then(if (embedded) Modifier else Modifier.statusBarsPadding())
                    .padding(start = 4.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!embedded) SettingsBackButton(onClick = onClose)
                else Spacer(Modifier.size(12.dp, 48.dp))
                Text("Manage Downloads", style = MaterialTheme.typography.titleLarge)
            }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        ) {
            item(key = "location") {
                val location = remember(revision) { store.downloadFolderLabel() }
                ListItem(
                    headlineContent = { Text("Download location") },
                    supportingContent = { Text(location) },
                    colors =
                        ListItemDefaults.colors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer
                        ),
                    trailingContent = {
                        Icon(
                            painterResource(R.drawable.ic_library_next),
                            null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    modifier =
                        Modifier.clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) {
                            choosingStorage = true
                        },
                )
                if (folderError.isNotBlank() && !choosingStorage)
                    Text(
                        folderError,
                        Modifier.padding(8.dp),
                        color = MaterialTheme.colorScheme.error,
                    )
            }
            if (embedded)
                item(key = "preferences") {
                    Surface(
                        Modifier.fillMaxWidth().padding(top = 8.dp),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        Column {
                            DisclosureRow("Download preferences", preferencesExpanded) {
                                preferencesExpanded = !preferencesExpanded
                            }
                            if (preferencesExpanded) DownloadPreferences(store, revision)
                        }
                    }
                }
            val snapshot = episodes
            if (snapshot == null || snapshot.isEmpty()) {
                item(key = "empty") {
                    Column(
                        Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        when {
                            problem != null -> {
                                Text(problem.orEmpty(), color = MaterialTheme.colorScheme.error)
                                TextButton(onClick = { request++ }) { Text("Retry") }
                            }
                            snapshot == null -> CircularProgressIndicator()
                            else -> {
                                Icon(
                                    painterResource(R.drawable.ic_player_download),
                                    null,
                                    Modifier.size(42.dp),
                                )
                                Text("No downloads", style = MaterialTheme.typography.titleMedium)
                            }
                        }
                    }
                }
            } else {
                item(key = "summary") {
                    val total =
                        remember(snapshot) {
                            snapshot.fold(0L) { sum, entry ->
                                val bytes = entry.bytes.coerceAtLeast(0)
                                if (Long.MAX_VALUE - sum < bytes) Long.MAX_VALUE else sum + bytes
                            }
                        }
                    val unknown = remember(snapshot) { snapshot.any { it.bytes < 0 } }
                    val count =
                        if (snapshot.size == 1) "1 download" else "${snapshot.size} downloads"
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
                        color = MaterialTheme.colorScheme.primary,
                    )
                    problem?.let {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(it, Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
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
                                maxLines = 3,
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
                        IconButton(enabled = !removing, onClick = { confirmation = episode }) {
                            Icon(
                                painterResource(R.drawable.ic_delete_download),
                                "Remove download",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    HorizontalDivider()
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
                DownloadRemovalContent(
                    store,
                    store.find(episode.id),
                    episode.title,
                    episode.showName,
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
        title = { Text("Podcast download location") },
        text = {
            val location = remember(revision) { store.downloadFolderLabel() }
            Column(
                Modifier.verticalScroll(rememberScrollState()).selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val inApp = location == "App storage"
                LocationOption("App storage", R.drawable.ic_subscription_phone, inApp, null) {
                    if (!inApp) useAppStorage()
                    onDismiss()
                }
                LocationOption(
                    "Choose folder",
                    R.drawable.ic_library_folder,
                    !inApp,
                    location.takeUnless { inApp },
                ) {
                    onDismiss()
                    chooseFolder()
                }
                Text("Existing downloads stay where they are. Audiobooks use app storage.")
                if (folderError.isNotEmpty())
                    Text(folderError, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun LocationOption(
    label: String,
    icon: Int,
    active: Boolean,
    detail: String?,
    choose: () -> Unit,
) {
    val palette = MaterialTheme.colorScheme
    ListItem(
        headlineContent = { Text(label) },
        leadingContent = { Icon(painterResource(icon), null, tint = palette.primary) },
        supportingContent =
            if (detail == null) null
            else {
                { Text(detail, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            },
        trailingContent = {
            if (active)
                Icon(painterResource(R.drawable.ic_library_check), null, tint = palette.primary)
            else if (icon == R.drawable.ic_library_folder)
                Icon(painterResource(R.drawable.ic_library_next), null)
        },
        colors =
            ListItemDefaults.colors(
                containerColor = if (active) palette.secondaryContainer else palette.surface
            ),
        modifier =
            Modifier.clip(RoundedCornerShape(14.dp))
                .selectable(active, role = Role.RadioButton, onClick = choose),
    )
}
