@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.ramblepodcast.ui.settings

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.core.net.toUri
import app.ramblepodcast.BuildConfig
import app.ramblepodcast.R
import app.ramblepodcast.data.update.GithubUpdates
import app.ramblepodcast.data.update.ReleaseUpdate
import app.ramblepodcast.data.update.UpdateCheckPolicy
import app.ramblepodcast.data.update.UpdateCheckPolicy.Frequency
import app.ramblepodcast.ui.common.SettingsBackButton
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * In-memory operation state survives Activity recreation. Never stores credentials or
 * auto-installs.
 */
internal object RambleUpdater {
    data class Status(
        val checking: Boolean = false,
        val release: ReleaseUpdate? = null,
        val downloading: Boolean = false,
        val progress: Float = 0f,
        val apk: File? = null,
        val message: String = "",
    )

    private val worker = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutable = MutableStateFlow(Status())
    val state = mutable.asStateFlow()

    private fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences("github_updates", Context.MODE_PRIVATE)

    fun automaticChecks(context: Context): Boolean =
        preferences(context).getBoolean("automatic_checks", true)

    fun frequency(context: Context): Frequency =
        Frequency.fromPreference(preferences(context).getString("check_frequency", null))

    @Synchronized
    fun setAutomaticChecks(context: Context, enabled: Boolean) {
        preferences(context).edit { putBoolean("automatic_checks", enabled) }
        if (enabled) check(context, false)
    }

    @Synchronized
    fun setFrequency(context: Context, frequency: Frequency) {
        preferences(context).edit { putString("check_frequency", frequency.name) }
        check(context, false)
    }

    @Synchronized
    fun check(context: Context, manual: Boolean) {
        val app = context.applicationContext
        val current = mutable.value
        if (current.checking || current.downloading || (!manual && current.apk != null)) return
        val prefs = preferences(app)
        val now = System.currentTimeMillis()
        val previous = prefs.getLong("last_check", 0)
        if (
            !UpdateCheckPolicy.shouldCheck(
                manual,
                automaticChecks(app),
                frequency(app),
                previous,
                now,
            )
        )
            return
        prefs.edit { putLong("last_check", now) }
        mutable.value = Status(checking = true)
        worker.launch {
            mutable.value =
                try {
                    val release = GithubUpdates.latest(BuildConfig.VERSION_NAME)
                    if (release == null) Status(message = "You're up to date.")
                    else Status(release = release)
                } catch (e: Exception) {
                    Status(
                        message =
                            if (e is java.io.IOException) e.message ?: "Couldn't check for updates."
                            else "Couldn't check for updates. Try again."
                    )
                }
        }
    }

    @Synchronized
    fun download(context: Context) {
        val current = mutable.value
        val release = current.release ?: return
        if (current.checking || current.downloading || current.apk != null) return
        val app = context.applicationContext
        mutable.value = Status(release = release, downloading = true)
        worker.launch {
            try {
                val file =
                    GithubUpdates.download(app, release) { fraction ->
                        mutable.value =
                            Status(
                                release = release,
                                downloading = true,
                                progress = fraction.toFloat(),
                            )
                    }
                mutable.value = Status(release = release, apk = file, message = "Ready to install.")
            } catch (e: Exception) {
                mutable.value =
                    Status(
                        release = release,
                        message =
                            if (e is java.io.IOException) e.message ?: "Couldn't download update."
                            else "Couldn't download update. Try again.",
                    )
            }
        }
    }

    @Synchronized
    fun shouldNotify(context: Context, version: String): Boolean {
        val prefs =
            context.applicationContext.getSharedPreferences("github_updates", Context.MODE_PRIVATE)
        if (prefs.getString("last_notified", "") == version) return false
        prefs.edit { putString("last_notified", version) }
        return true
    }

    suspend fun install(context: Context, release: ReleaseUpdate, apk: File): String? {
        return try {
            withContext(Dispatchers.IO) {
                GithubUpdates.verify(context.applicationContext, apk, release)
            }
            if (!context.packageManager.canRequestPackageInstalls()) {
                context.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        "package:${context.packageName}".toUri(),
                    )
                )
                "Allow installation from Ramble, then tap Install update again."
            } else {
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
                context.startActivity(
                    Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                )
                null
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            // Android can evict the cache between download and install.
            if (failure is java.io.IOException) {
                val current = mutable.value
                if (current.apk == apk)
                    mutable.compareAndSet(current, current.copy(apk = null, message = ""))
            }
            "Android couldn't open the verified update. Check your installation permissions or download again."
        }
    }
}

@Composable
internal fun UpdateScreen(back: () -> Unit, embedded: Boolean) {
    val context = LocalContext.current
    val state by RambleUpdater.state.collectAsState()
    val scope = rememberCoroutineScope()
    var installMessage by remember { mutableStateOf<String?>(null) }
    var installing by remember { mutableStateOf(false) }
    Scaffold(
        contentWindowInsets =
            if (embedded) WindowInsets(0, 0, 0, 0) else ScaffoldDefaults.contentWindowInsets,
        topBar = {
            TopAppBar(
                title = { Text(if (embedded) "About" else "Updates") },
                navigationIcon = { SettingsBackButton(back) },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                "Installed: ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.titleMedium,
            )
            if (state.checking) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (state.message.isNotBlank())
                Text(state.message, style = MaterialTheme.typography.bodyMedium)
            val release = state.release
            if (release != null) {
                Text(
                    "Ramble ${release.version} available",
                    style = MaterialTheme.typography.headlineSmall,
                )
                if (release.notes.isNotBlank())
                    Text(release.notes, style = MaterialTheme.typography.bodyMedium)
                if (state.downloading) {
                    LinearProgressIndicator(
                        progress = { state.progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("${(100*state.progress).toInt()}% downloaded")
                }
                val apk = state.apk
                if (apk == null)
                    Button(
                        onClick = {
                            installMessage = null
                            RambleUpdater.download(context)
                        },
                        enabled = !state.downloading && !state.checking,
                    ) {
                        Text("Download update")
                    }
                else
                    Button(
                        enabled = !installing,
                        onClick = {
                            installing = true
                            scope.launch {
                                try {
                                    installMessage = RambleUpdater.install(context, release, apk)
                                } finally {
                                    installing = false
                                }
                            }
                        },
                    ) {
                        Text("Install update")
                    }
            }
            installMessage?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            OutlinedButton(
                onClick = {
                    installMessage = null
                    RambleUpdater.check(context, true)
                },
                enabled = !state.checking && !state.downloading && !installing,
            ) {
                Text("Check for updates")
            }
            UpdateCheckPreferences()
            if (embedded) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Column {
                        WebsiteSettingsLink()
                        GitHubSettingsLink()
                        LicenseSettingsLink()
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdateCheckPreferences() {
    val context = LocalContext.current
    var automatic by remember { mutableStateOf(RambleUpdater.automaticChecks(context)) }
    var frequency by remember { mutableStateOf(RambleUpdater.frequency(context)) }
    var chooseFrequency by remember { mutableStateOf(false) }
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column {
            Setting(
                title = "Automatic checks",
                checked = automatic,
                toggle = {
                    automatic = it
                    RambleUpdater.setAutomaticChecks(context, it)
                },
                description = "When you open Ramble",
            )
            ListItem(
                headlineContent = { Text("Frequency") },
                supportingContent = { Text(frequency.label) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier =
                    Modifier.clickable(enabled = automatic, role = Role.Button) {
                        chooseFrequency = true
                    },
                trailingContent = {
                    Icon(
                        painterResource(R.drawable.ic_library_next),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint =
                            if (automatic) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                    )
                },
            )
        }
    }
    if (chooseFrequency) {
        AlertDialog(
            onDismissRequest = { chooseFrequency = false },
            title = { Text("Check frequency") },
            text = {
                Column(Modifier.selectableGroup()) {
                    Frequency.values().forEach { option ->
                        val selected = option == frequency
                        Row(
                            modifier =
                                Modifier.fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .selectable(
                                        selected = selected,
                                        role = Role.RadioButton,
                                        onClick = {
                                            frequency = option
                                            chooseFrequency = false
                                            RambleUpdater.setFrequency(context, option)
                                        },
                                    ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = selected, onClick = null)
                            Text(option.label, Modifier.padding(start = 16.dp))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { chooseFrequency = false }) { Text("Cancel") } },
        )
    }
}
