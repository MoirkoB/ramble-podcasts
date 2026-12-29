@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
)

package app.ramblepodcast.ui.settings

import app.ramblepodcast.BuildConfig

import app.ramblepodcast.R
import app.ramblepodcast.data.Store
import app.ramblepodcast.data.NewEpisodeNotifications

import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
internal fun Welcome(store: Store, modifier: Modifier, busy: Boolean, addAbs: () -> Unit, add: () -> Unit) {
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
            OutlinedButton(onClick = addAbs, enabled = enabled) { Text("Add ABS") }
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
    modifier: Modifier,
    onPodcasts: () -> Unit,
    onDownloads: () -> Unit,
    onBackup: () -> Unit,
    revision: Int,
    onEpisodeNotifications: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val notificationsEnabled = remember(revision) {
        store.newEpisodeNotifications() && NewEpisodeNotifications.allowed(context)
    }
    LazyColumn(
        modifier,
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        item {
            Section("Subscriptions")
            ListItem(
                headlineContent = { Text("Manage Subscriptions") },
                modifier = Modifier.clickable(role = Role.Button, onClick = onPodcasts),
            )
            ListItem(
                headlineContent = { Text("New episode notifications") },
                modifier = Modifier.toggleable(
                    value = notificationsEnabled,
                    role = Role.Switch,
                    onValueChange = onEpisodeNotifications,
                ),
                trailingContent = { Switch(checked = notificationsEnabled, onCheckedChange = null) },
            )
        }
        item {
            Section("Downloads")
            ListItem(
                headlineContent = { Text("Manage Downloads") },
                modifier = Modifier.clickable(role = Role.Button, onClick = onDownloads),
            )
            Setting(
                "Download new episodes",
                remember(revision) { store.autoDownload() },
                store::setAutoDownload,
            )
            Setting(
                "Remove finished episodes",
                remember(revision) { store.autoDelete() },
                store::setAutoDelete,
            )
            Setting("Wi-Fi only", remember(revision) { store.wifiOnly() }, store::setWifiOnly)
            Section("Appearance")
            Setting(
                "Open player on launch",
                remember(revision) { store.openPlayerOnLaunch() },
                store::setOpenPlayerOnLaunch,
                description = "Fresh launches only, including paused episodes",
            )
            Setting(
                "Audiobook chapter progress",
                remember(revision) { store.audiobookChapterProgress() },
                store::setAudiobookChapterProgress,
                description = "Show progress for the current chapter instead of the full book",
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
