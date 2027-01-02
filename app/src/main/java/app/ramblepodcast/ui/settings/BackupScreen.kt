@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.ramblepodcast.ui.settings

import android.content.SharedPreferences
import android.net.Uri
import android.os.CancellationSignal
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.unit.dp
import app.ramblepodcast.data.Store
import app.ramblepodcast.data.backup.AutomaticBackup
import app.ramblepodcast.ui.common.SettingsBackButton
import java.io.IOException
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun BackupScreen(
    store: Store,
    onClose: () -> Unit,
    embedded: Boolean = false,
    onBusyChange: (Boolean) -> Unit = {},
) {
    var manualExpanded by rememberSaveable { mutableStateOf(true) }
    var transferExpanded by rememberSaveable { mutableStateOf(false) }
    var autoExpanded by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val resolver = context.contentResolver
    val automatic = remember(context) { AutomaticBackup(context) }
    var revision by remember { mutableIntStateOf(0) }
    DisposableEffect(automatic) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> revision++ }
        automatic.addListener(listener)
        onDispose { automatic.removeListener(listener) }
    }
    val scheduled = remember(automatic, revision) { automatic.days() }
    val target = remember(automatic, revision) { automatic.target() }
    val lastBackup = remember(automatic, revision) { automatic.lastBackup() }
    val automaticFailed = remember(automatic, revision) { automatic.failed() }
    val operation = rememberBackupOperation()
    val progress = operation.progress
    val imports = rememberSubscriptionImport(store, operation)
    BackHandler { if (progress == null) onClose() }

    fun run(label: String, errorLabel: String, action: () -> String) =
        operation.run(label, errorLabel, action)

    val backupPicker =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/json")
        ) { uri ->
            if (uri != null)
                run("Writing backup…", "Couldn't write the backup. Try a different location.") {
                    val bytes = store.exportBackup()
                    val output =
                        resolver.openOutputStream(uri, "wt")
                            ?: throw IOException("Output unavailable")
                    output.use { it.write(bytes) }
                    "Backup saved."
                }
        }
    val automaticPicker =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/json")
        ) { uri ->
            if (uri != null)
                run("Writing backup…", "Couldn't save the backup to that file.") {
                    if (!automatic.select(uri, store)) {
                        "Backup saved once. This location didn't grant access for automatic backups."
                    } else if (!automatic.configure(automatic.days())) {
                        "Backup saved, but Android couldn't schedule the next backup."
                    } else {
                        "Backup saved."
                    }
                }
        }
    val recoveryPicker =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/json")
        ) { uri ->
            if (uri != null)
                run("Saving recovery copy…", "Couldn't save the recovery copy.") {
                    automatic.exportRecovery(uri)
                    "Recovery copy saved."
                }
        }
    val opmlExportPicker =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/xml")) { uri
            ->
            if (uri != null)
                run(
                    "Exporting subscriptions…",
                    "Couldn't export subscriptions. Try a different location.",
                ) {
                    val bytes = store.exportOpml()
                    val output =
                        resolver.openOutputStream(uri, "wt")
                            ?: throw IOException("Output unavailable")
                    output.use { it.write(bytes) }
                    "OPML exported."
                }
        }
    SideEffect { onBusyChange(progress != null) }
    DisposableEffect(Unit) { onDispose { onBusyChange(false) } }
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
                if (!embedded) SettingsBackButton(onClick = onClose, enabled = progress == null)
                Text(
                    "Backup and import",
                    Modifier.padding(if (embedded) 12.dp else 0.dp),
                    style = MaterialTheme.typography.titleLarge,
                )
            }
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BackupGroup("Ramble backup", manualExpanded, { manualExpanded = !manualExpanded }) {
                if (manualExpanded) {
                    Text(
                        "Save subscriptions, listening progress and settings. Downloaded audio isn't included.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "Choose on-device storage or Google Drive in the file picker.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = progress == null,
                        onClick = { backupPicker.launch("Ramble-backup.json") },
                    ) {
                        Text("Back up Ramble")
                    }
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = progress == null,
                        onClick = imports.restore,
                    ) {
                        Text("Restore backup")
                    }
                }
            }
            BackupGroup("Automatic backups", autoExpanded, { autoExpanded = !autoExpanded }) {
                if (!autoExpanded) {
                    Text(
                        if (target == null) "No backup destination"
                        else if (scheduled == 0) "Automatic backups off" else "Scheduled",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (automaticFailed)
                        Text("The last backup failed.", color = MaterialTheme.colorScheme.error)
                    if (lastBackup > 0)
                        Text(
                            "Last saved: " +
                                DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                                    .format(Date(lastBackup))
                        )
                }
                if (autoExpanded) {
                    Text(
                        if (target == null)
                            "Choose a destination. To use Google Drive, select Drive in the file picker."
                        else if (AutomaticBackup.isDrive(target)) "Destination: Google Drive"
                        else "Destination: selected file",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "Backup files can contain private subscription links.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = progress == null,
                        onClick = { automaticPicker.launch("Ramble-auto-backup.json") },
                    ) {
                        Text(if (target == null) "Choose destination" else "Change destination")
                    }
                    if (target != null) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(0 to "Off", 1 to "Daily", 7 to "Weekly").forEach { (days, label)
                                ->
                                FilterChip(
                                    selected = scheduled == days,
                                    enabled = progress == null,
                                    onClick = {
                                        run(
                                            "Updating schedule…",
                                            "Couldn't update the schedule. Try choosing the destination again.",
                                        ) {
                                            if (!automatic.configure(days))
                                                throw IOException("Couldn't schedule backup")
                                            if (days == 0) "Automatic backups off."
                                            else "Backup schedule updated."
                                        }
                                    },
                                    label = { Text(label) },
                                )
                            }
                        }
                        Text(
                            "Each backup updates the same file. Android may delay scheduled backups.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (lastBackup > 0) {
                            Text(
                                "Last saved: " +
                                    DateFormat.getDateTimeInstance(
                                            DateFormat.MEDIUM,
                                            DateFormat.SHORT,
                                        )
                                        .format(Date(lastBackup)),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        if (automaticFailed) {
                            Text(
                                "The last backup failed. Try again or change the destination.",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        OutlinedButton(
                            enabled = progress == null,
                            onClick = {
                                run(
                                    "Writing backup…",
                                    "Couldn't update the backup file. Check the destination.",
                                ) {
                                    automatic.save(store, CancellationSignal(), false)
                                    "Backup saved."
                                }
                            },
                        ) {
                            Text("Back up now")
                        }
                    }
                    if (automatic.hasRecovery()) {
                        TextButton(
                            enabled = progress == null,
                            onClick = { recoveryPicker.launch("Ramble-recovery.json") },
                        ) {
                            Text("Save local recovery copy")
                        }
                    }
                }
            }
            BackupGroup(
                "Transfer subscriptions",
                transferExpanded,
                { transferExpanded = !transferExpanded },
            ) {
                if (transferExpanded) {
                    Text(
                        "OPML transfers subscriptions only. New imports stay inactive until you turn them on.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = progress == null,
                        onClick = { opmlExportPicker.launch("Ramble-subscriptions.opml") },
                    ) {
                        Text("Export OPML")
                    }
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = progress == null,
                        onClick = imports.opml,
                    ) {
                        Text("Import OPML")
                    }
                }
            }
            Text(
                "Backups and OPML files can contain private subscription links. Keep them somewhere you trust. On a new phone, choose your backup destination and download folder again.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            BackupOperationFeedback(operation)
        }
    }
}

internal class BackupOperation(private val scope: CoroutineScope) {
    var progress by mutableStateOf<String?>(null)
        private set

    var status by mutableStateOf<String?>(null)
        private set

    var failed by mutableStateOf(false)
        private set

    fun run(label: String, errorLabel: String, action: () -> String) {
        if (progress != null) return
        progress = label
        status = null
        failed = false
        scope.launch {
            try {
                status = withContext(Dispatchers.IO) { action() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed = true
                status = errorLabel
            } finally {
                progress = null
            }
        }
    }
}

@Composable
internal fun rememberBackupOperation(): BackupOperation {
    val scope = rememberCoroutineScope()
    return remember(scope) { BackupOperation(scope) }
}

@Composable
internal fun BackupOperationFeedback(operation: BackupOperation) {
    operation.progress?.let { label ->
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator()
            Text(label)
        }
    }
    operation.status?.let {
        Text(
            it,
            color =
                if (operation.failed) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurface,
        )
    }
}

internal class SubscriptionImportActions(val restore: () -> Unit, val opml: () -> Unit)

@Composable
internal fun rememberSubscriptionImport(
    store: Store,
    operation: BackupOperation,
): SubscriptionImportActions {
    val resolver = LocalContext.current.contentResolver
    var toRestore by rememberSaveable { mutableStateOf<Uri?>(null) }
    val restorePicker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) toRestore = uri
        }
    val opmlImportPicker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null)
                operation.run(
                    "Importing subscriptions…",
                    "Couldn't import the file. Choose a readable OPML file.",
                ) {
                    val input =
                        resolver.openInputStream(uri) ?: throw IOException("Input unavailable")
                    when (val added = input.use { store.importOpml(it) }) {
                        0 -> "No new subscriptions found."
                        1 -> "Added one inactive subscription."
                        else -> "Added $added inactive subscriptions."
                    }
                }
        }

    toRestore?.let { uri ->
        AlertDialog(
            onDismissRequest = { toRestore = null },
            title = { Text("Restore Ramble backup?") },
            text = {
                Text(
                    "This merges subscriptions and listening progress, and replaces settings included in the backup. It won't delete downloaded audio."
                )
            },
            dismissButton = { TextButton(onClick = { toRestore = null }) { Text("Cancel") } },
            confirmButton = {
                TextButton(
                    onClick = {
                        toRestore = null
                        operation.run(
                            "Restoring backup…",
                            "Couldn't restore the backup. Choose a readable Ramble backup file.",
                        ) {
                            val input =
                                resolver.openInputStream(uri)
                                    ?: throw IOException("Input unavailable")
                            input.use { store.restoreBackup(it) }
                            "Backup restored."
                        }
                    }
                ) {
                    Text("Restore")
                }
            },
        )
    }
    return SubscriptionImportActions(
        restore = { restorePicker.launch(arrayOf("*/*")) },
        opml = { opmlImportPicker.launch(arrayOf("*/*")) },
    )
}

@Composable
private fun BackupGroup(
    title: String,
    expanded: Boolean,
    toggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column {
            DisclosureRow(title, expanded, toggle)
            Column(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content,
            )
        }
    }
}
