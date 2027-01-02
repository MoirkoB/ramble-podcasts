@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
)

package app.ramblepodcast.ui.settings

import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.ramblepodcast.BuildConfig
import app.ramblepodcast.R
import app.ramblepodcast.data.NewEpisodeNotifications
import app.ramblepodcast.data.Store
import app.ramblepodcast.data.update.ReleaseUpdate
import app.ramblepodcast.ui.common.SettingsBackButton
import app.ramblepodcast.ui.common.roomyLayout

@Composable
internal fun Welcome(
    store: Store,
    modifier: Modifier,
    busy: Boolean,
    addAbs: () -> Unit,
    add: () -> Unit,
) {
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
            SettingsGroup("Add a subscription") {
                SettingsLink("RSS feed", add, enabled)
                SettingsLink("Audiobookshelf", addAbs, enabled)
            }
            SettingsGroup("Bring your data") {
                SettingsLink("Restore backup", imports.restore, enabled)
                SettingsLink("Import OPML", imports.opml, enabled)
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
    var url by rememberSaveable { mutableStateOf("") }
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
internal fun EpisodeNotificationSetting(
    store: Store,
    revision: Int,
    onEpisodeNotifications: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val notificationsEnabled =
        remember(revision) {
            store.newEpisodeNotifications() && NewEpisodeNotifications.allowed(context)
        }
    ListItem(
        headlineContent = { Text("New episode notifications") },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier =
            Modifier.toggleable(
                value = notificationsEnabled,
                role = Role.Switch,
                onValueChange = onEpisodeNotifications,
            ),
        trailingContent = { Switch(checked = notificationsEnabled, onCheckedChange = null) },
    )
}

@Composable
internal fun SettingsScreen(
    store: Store,
    modifier: Modifier,
    onPodcasts: () -> Unit,
    onDownloads: () -> Unit,
    onBackup: () -> Unit,
    onSync: () -> Unit,
    onHardcover: () -> Unit,
    onUpdates: () -> Unit,
    revision: Int,
    onEpisodeNotifications: (Boolean) -> Unit,
) {
    LazyColumn(
        modifier,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            SettingsGroup("Subscriptions") {
                SettingsLink("Manage Subscriptions", onPodcasts)
                EpisodeNotificationSetting(store, revision, onEpisodeNotifications)
            }
        }
        item {
            SettingsGroup("Downloads") {
                SettingsLink("Manage Downloads", onDownloads)
                DownloadPreferences(store, revision)
            }
        }
        item {
            SettingsGroup("Data") {
                SettingsLink("Backup and import", onBackup)
                SettingsLink("Sync across phones", onSync)
                SettingsLink("Hardcover", onHardcover)
            }
        }
        item {
            SettingsGroup("About") {
                SettingsLink("Updates", onUpdates)
                WebsiteSettingsLink()
                GitHubSettingsLink()
                LicenseSettingsLink()
            }
        }
        item {
            Text(
                "${stringResource(R.string.app_name)} ${BuildConfig.VERSION_NAME}",
                Modifier.padding(12.dp),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun Setting(
    title: String,
    checked: Boolean,
    toggle: (Boolean) -> Unit,
    description: String? = null,
) {
    var value by remember(checked) { mutableStateOf(checked) }
    ListItem(
        headlineContent = { Text(title) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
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
        style = MaterialTheme.typography.titleSmall,
    )
}

@Composable
internal fun DownloadPreferences(store: Store, revision: Int) {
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
}

@Composable
private fun SettingsLink(label: String, click: () -> Unit, enabled: Boolean = true) {
    ListItem(
        headlineContent = { Text(label) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        trailingContent = {
            Icon(
                painterResource(R.drawable.ic_library_next),
                null,
                Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        modifier = Modifier.clickable(enabled = enabled, role = Role.Button, onClick = click),
    )
}

@Composable
internal fun GitHubSettingsLink() {
    ExternalSettingsLink(
        "GitHub",
        "https://github.com/" + ReleaseUpdate.REPOSITORY,
        R.drawable.ic_github,
    )
}

@Composable
internal fun WebsiteSettingsLink() {
    ExternalSettingsLink(
        "Website",
        "https://moirkob.github.io/ramble-podcasts-abs/",
        R.drawable.ic_website,
    )
}

@Composable
private fun ExternalSettingsLink(label: String, url: String, icon: Int) {
    val context = LocalContext.current
    ListItem(
        headlineContent = { Text(label) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        trailingContent = {
            Icon(
                painterResource(icon),
                null,
                Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.onSurface,
            )
        },
        modifier =
            Modifier.clickable(role = Role.Button) {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(context, "No app can open $label.", Toast.LENGTH_SHORT).show()
                }
            },
    )
}

@Composable
private fun SettingsGroup(label: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Section(label)
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(content = content)
        }
    }
}

internal enum class SettingsDestination(val label: String) {
    SUBSCRIPTIONS("Subscriptions"),
    DOWNLOADS("Downloads"),
    BACKUP("Backup and import"),
    SYNC("Sync across phones"),
    HARDCOVER("Hardcover"),
    UPDATES("About"),
}

@Composable
internal fun SettingsHost(
    store: Store,
    revision: Int,
    catalogRevision: Int,
    subscriptions: List<Store.Subscription>,
    destination: SettingsDestination?,
    navigate: (SettingsDestination?) -> Unit,
    exit: () -> Unit,
    onAdd: () -> Unit,
    onAddAbs: () -> Unit,
    folderError: String,
    chooseFolder: () -> Unit,
    useAppStorage: () -> Unit,
    onEpisodeNotifications: (Boolean) -> Unit,
) {
    var locked by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    // SettingsHost exits the library Scaffold. Supply a real themed surface and
    // foreground, otherwise the split sidebar inherits the activity's window background.
    Surface(Modifier.fillMaxSize(), color = colors.background, contentColor = colors.onBackground) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val split = roomyLayout(maxWidth.value, maxHeight.value, LocalDensity.current.fontScale)
            val current = destination ?: if (split) SettingsDestination.SUBSCRIPTIONS else null
            // Preserve the initially displayed detail when folding to a compact window.
            LaunchedEffect(split, destination) {
                if (split && destination == null) navigate(SettingsDestination.SUBSCRIPTIONS)
            }
            val back: () -> Unit = {
                if (!locked) {
                    if (split || current == null) exit() else navigate(null)
                }
            }
            BackHandler(onBack = back)
            Row(
                Modifier.fillMaxSize()
                    .then(
                        if (split) Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
                        else Modifier
                    )
            ) {
                if (split) {
                    Surface(
                        Modifier.width(208.dp).fillMaxHeight(),
                        color = colors.surfaceContainerLow,
                        contentColor = colors.onSurface,
                    ) {
                        Column(Modifier.fillMaxSize().padding(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                SettingsBackButton(onClick = back, enabled = !locked)
                                Text(
                                    "Settings",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = colors.onSurface,
                                )
                            }
                            Column(
                                Modifier.weight(1f)
                                    .verticalScroll(rememberScrollState())
                                    .selectableGroup()
                            ) {
                                SettingsDestination.entries.forEach { item ->
                                    val active = current == item
                                    Text(
                                        item.label,
                                        Modifier.fillMaxWidth()
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(
                                                if (active)
                                                    MaterialTheme.colorScheme.secondaryContainer
                                                else Color.Transparent
                                            )
                                            .selectable(
                                                active,
                                                enabled = !locked,
                                                role = Role.Tab,
                                                onClick = { navigate(item) },
                                            )
                                            .heightIn(min = 48.dp)
                                            .padding(14.dp),
                                        style = MaterialTheme.typography.titleSmall,
                                        color =
                                            if (active) colors.onSecondaryContainer
                                            else colors.onSurface,
                                        fontWeight =
                                            if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    )
                                }
                                Text(
                                    "Ramble " + BuildConfig.VERSION_NAME,
                                    Modifier.padding(14.dp),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    VerticalDivider()
                }
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    when (current) {
                        SettingsDestination.SUBSCRIPTIONS ->
                            PodcastManagerScreen(
                                store,
                                subscriptions,
                                onAdd,
                                onAddAbs,
                                back,
                                split,
                                revision,
                                onEpisodeNotifications,
                            )
                        SettingsDestination.DOWNLOADS ->
                            DownloadManagerScreen(
                                store,
                                catalogRevision,
                                revision,
                                folderError,
                                chooseFolder,
                                useAppStorage,
                                back,
                                embedded = split,
                            )
                        SettingsDestination.BACKUP ->
                            BackupScreen(
                                store,
                                back,
                                embedded = split,
                                onBusyChange = { locked = it },
                            )
                        SettingsDestination.SYNC -> SyncScreen(back, embedded = split)
                        SettingsDestination.HARDCOVER ->
                            HardcoverScreen(
                                store,
                                back,
                                embedded = split,
                                onBusyChange = { locked = it },
                            )
                        SettingsDestination.UPDATES -> UpdateScreen(back, embedded = split)
                        null ->
                            Scaffold(
                                topBar = {
                                    TopAppBar(
                                        title = { Text("Settings") },
                                        navigationIcon = { SettingsBackButton(back) },
                                    )
                                }
                            ) { padding ->
                                SettingsScreen(
                                    store,
                                    Modifier.fillMaxSize().padding(padding),
                                    { navigate(SettingsDestination.SUBSCRIPTIONS) },
                                    { navigate(SettingsDestination.DOWNLOADS) },
                                    { navigate(SettingsDestination.BACKUP) },
                                    { navigate(SettingsDestination.SYNC) },
                                    { navigate(SettingsDestination.HARDCOVER) },
                                    { navigate(SettingsDestination.UPDATES) },
                                    revision,
                                    onEpisodeNotifications,
                                )
                            }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DisclosureRow(label: String, expanded: Boolean, toggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .clickable(role = Role.Button, onClick = toggle)
            .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Icon(
            painterResource(R.drawable.ic_library_down),
            null,
            Modifier.rotate(if (expanded) 180f else 0f),
            tint = MaterialTheme.colorScheme.primary,
        )
    }
}
