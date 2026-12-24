@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
)

package app.ramblepodcast.ui.settings
import app.ramblepodcast.BuildConfig

import app.ramblepodcast.R
import app.ramblepodcast.data.Store

import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun Welcome(store: Store, modifier: Modifier, busy: Boolean, add: () -> Unit) {
    val operation = rememberBackupOperation()
    val imports = rememberSubscriptionImport(store, operation)
    val enabled = !busy && operation.progress == null
    BackHandler(enabled = operation.progress != null) {}
    Box(modifier.padding(24.dp), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.widthIn(max = 420.dp).verticalScroll(rememberScrollState()),
        ) {
            Image(
                painterResource(R.drawable.ic_show),
                null,
                Modifier.size(76.dp).clip(RoundedCornerShape(24.dp)),
            )
            Text(
                "Set up Ramble",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Button(onClick = add, enabled = enabled) { Text("Add RSS feed") }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
            ) {
                OutlinedButton(onClick = imports.restore, enabled = enabled) {
                    Text("Restore backup")
                }
                OutlinedButton(onClick = imports.opml, enabled = enabled) { Text("Import OPML") }
            }
            BackupOperationFeedback(operation)
        }
    }
}

@Composable
internal fun FeedDialog(
    busy: Boolean,
    error: String,
    close: () -> Unit,
    loadFeed: (String) -> Unit,
) {
    var url by remember { mutableStateOf("") }
    val clipboard = LocalContext.current.getSystemService(ClipboardManager::class.java)
    AlertDialog(
        onDismissRequest = { if (!busy) close() },
        title = { Text("Add a podcast") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("RSS URL") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = {
                        IconButton(
                            enabled = !busy,
                            onClick = {
                                val item =
                                    clipboard
                                        ?.primaryClip
                                        ?.takeIf { it.itemCount > 0 }
                                        ?.getItemAt(0)
                                val pasted =
                                    item?.text?.toString()?.takeIf { it.isNotBlank() }
                                        ?: item
                                            ?.uri
                                            ?.takeIf { it.scheme == "https" || it.scheme == "http" }
                                            ?.toString()
                                if (!pasted.isNullOrBlank()) url = pasted.trim()
                            },
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_paste_feed),
                                contentDescription = "Paste RSS URL",
                            )
                        }
                    },
                )
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(onClick = { loadFeed(url) }, enabled = url.isNotBlank() && !busy) {
                Text("Add")
            }
        },
        dismissButton = { TextButton(onClick = close, enabled = !busy) { Text("Cancel") } },
    )
}

@Composable
internal fun SettingsScreen(
    store: Store,
    folderError: String,
    modifier: Modifier,
    onFeed: () -> Unit,
    onStorage: () -> Unit,
    onDownloads: () -> Unit,
    onBackup: () -> Unit,
    revision: Int,
    subscriptions: List<Store.Subscription>,
) {
    var renameKey by rememberSaveable { mutableStateOf<String?>(null) }
    LazyColumn(
        modifier,
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        item {
            Section("Podcasts")
            Text(
                "Only active podcasts appear in your episode list and get automatic updates.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(subscriptions, key = { "subscription:" + it.key }) { subscription ->
            var checked by
                remember(subscription.key, subscription.active) {
                    mutableStateOf(subscription.active)
                }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                ListItem(
                    headlineContent = {
                        Text(
                            subscription.displayName,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    supportingContent = { Text(if (checked) "Active" else "Inactive") },
                    modifier =
                        Modifier.weight(1f)
                            .toggleable(
                                value = checked,
                                role = Role.Switch,
                                onValueChange = {
                                    checked = it
                                    store.setSubscriptionActive(subscription.key, it)
                                },
                            ),
                    trailingContent = { Switch(checked = checked, onCheckedChange = null) },
                )
                TextButton(
                    onClick = { renameKey = subscription.key },
                    modifier =
                        Modifier.semantics {
                            contentDescription = "Rename " + subscription.displayName
                        },
                ) {
                    Text("Rename")
                }
            }
        }
        item { TextButton(onClick = onFeed) { Text("Add RSS feed") } }
        item {
            Section("Downloads")
            ListItem(
                headlineContent = { Text("Download manager") },
                modifier = Modifier.clickable(role = Role.Button, onClick = onDownloads),
            )
            ListItem(
                headlineContent = { Text("Download location") },
                supportingContent = { Text(remember(revision) { store.downloadFolderLabel() }) },
                trailingContent = { TextButton(onClick = onStorage) { Text("Change") } },
            )
            if (folderError.isNotBlank()) Text(folderError, color = MaterialTheme.colorScheme.error)
            Setting(
                "Check for new episodes",
                remember(revision) { store.autoScan() },
                store::setAutoScan,
            )
            Setting(
                "Download new episodes",
                remember(revision) { store.autoDownload() },
                store::setAutoDownload,
            )
            Setting(
                "Download when I play",
                remember(revision) { store.downloadOnPlay() },
                store::setDownloadOnPlay,
            )
            Setting("Wi-Fi only", remember(revision) { store.wifiOnly() }, store::setWifiOnly)
            Setting(
                "Remove finished downloads",
                remember(revision) { store.autoDelete() },
                store::setAutoDelete,
            )
            Section("Playback")
            Setting(
                "Play next episode",
                remember(revision) { store.autoPlayNext() },
                store::setAutoPlayNext,
                description = "Only if the next episode is from the same podcast",
            )
            Section("Appearance")
            Setting(
                "Episode artwork colors",
                remember(revision) { store.episodeArtworkColors() },
                store::setEpisodeArtworkColors,
            )
            Setting(
                "Swap unfolded player sides",
                remember(revision) { store.swapUnfoldedPlayer() },
                store::setSwapUnfoldedPlayer,
            )
            Setting(
                "Open player on launch",
                remember(revision) { store.openPlayerOnLaunch() },
                store::setOpenPlayerOnLaunch,
                description = "Fresh launches only, including paused episodes",
            )
            Section("Data")
            ListItem(
                headlineContent = { Text("Backup and import") },
                modifier = Modifier.clickable(role = Role.Button, onClick = onBackup),
            )
            Text(
                "${stringResource(R.string.app_name)} ${BuildConfig.VERSION_NAME}",
                Modifier.padding(top = 20.dp),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    subscriptions
        .firstOrNull { it.key == renameKey }
        ?.let { subscription ->
            var name by
                remember(subscription.key, subscription.displayName) {
                    mutableStateOf(subscription.displayName)
                }
            AlertDialog(
                onDismissRequest = { renameKey = null },
                title = { Text("Rename podcast") },
                text = {
                    OutlinedTextField(
                        name,
                        { name = it.take(100) },
                        label = { Text("Display name") },
                        singleLine = true,
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            store.renameSubscription(subscription.key, name.trim())
                            renameKey = null
                        },
                        enabled = name.isNotBlank(),
                    ) {
                        Text("Save")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            store.renameSubscription(subscription.key, "")
                            renameKey = null
                        }
                    ) {
                        Text("Use original name")
                    }
                },
            )
        }
}

@Composable
private fun Setting(
    title: String,
    checked: Boolean,
    toggle: (Boolean) -> Unit,
    description: String? = null,
) {
    var value by remember(checked) { mutableStateOf(checked) }
    ListItem(
        headlineContent = { Text(title) },
        supportingContent =
            if (description == null) null
            else {
                { Text(description) }
            },
        modifier =
            Modifier.toggleable(
                value = value,
                role = Role.Switch,
                onValueChange = {
                    value = it
                    toggle(it)
                },
            ),
        trailingContent = { Switch(checked = value, onCheckedChange = null) },
    )
}

@Composable
private fun Section(label: String) {
    Text(
        label,
        Modifier.padding(top = 16.dp, bottom = 4.dp),
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
    )
}
