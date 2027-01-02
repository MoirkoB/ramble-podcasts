@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.ramblepodcast.ui.settings

import android.app.Activity
import android.content.SharedPreferences
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.ramblepodcast.data.sync.ListeningSync
import app.ramblepodcast.ui.common.SettingsBackButton
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import java.text.DateFormat
import java.util.Date

@Composable
internal fun ListeningSyncSettings() {
    val context = LocalContext.current
    val sync = remember(context) { ListeningSync.get(context) }
    val client = remember(context) { Identity.getAuthorizationClient(context) }
    var details by rememberSaveable { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    var working by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    DisposableEffect(sync) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> revision++ }
        sync.addListener(listener)
        onDispose { sync.removeListener(listener) }
    }
    val connected = remember(revision, sync) { sync.enabled() }
    val last = remember(revision, sync) { sync.lastSync() }
    val failed = remember(revision, sync) { sync.failed() }

    fun finishAuthorization(result: AuthorizationResult) {
        sync.connect(result) { ok ->
            working = false
            notice =
                if (ok) null
                else "Couldn't connect to Drive. Check Ramble's Google setup and try again."
        }
    }

    val authorization =
        rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
            result ->
            if (result.resultCode == Activity.RESULT_OK) {
                try {
                    val data = result.data ?: error("No authorization result")
                    finishAuthorization(client.getAuthorizationResultFromIntent(data))
                } catch (_: Exception) {
                    working = false
                    notice = "Couldn't finish Google sign-in."
                }
            } else working = false
        }

    if (!connected) {
        Text(
            "Sync listening progress and played episodes through Google Drive. Downloads and feed URLs stay on this phone.",
            style = MaterialTheme.typography.bodyMedium,
        )
        OutlinedButton(
            enabled = !working,
            onClick = {
                working = true
                notice = null
                client
                    .authorize(ListeningSync.request(null))
                    .addOnSuccessListener { result ->
                        if (!result.hasResolution()) finishAuthorization(result)
                        else {
                            val intent = result.pendingIntent
                            if (intent == null) {
                                working = false
                                notice = "Google sign-in isn't available."
                            } else
                                authorization.launch(
                                    IntentSenderRequest.Builder(intent.intentSender).build()
                                )
                        }
                    }
                    .addOnFailureListener {
                        working = false
                        notice = "Couldn't connect. Check Ramble's Google setup and try again."
                    }
            },
        ) {
            Text("Connect Google Drive")
        }
    } else {
        Text(
            if (last > 0)
                if (android.text.format.DateUtils.isToday(last))
                    "Last synced today at " +
                        android.text.format.DateFormat.getTimeFormat(context).format(Date(last))
                else
                    "Last synced: " +
                        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                            .format(Date(last))
            else "First sync pending",
            style = MaterialTheme.typography.bodySmall,
        )
        if (failed)
            Text(
                "Sync couldn't finish. Check your connection or reconnect Drive.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        OutlinedButton(
            enabled = !working,
            onClick = {
                working = true
                sync.kick { working = false }
            },
        ) {
            Text("Sync now")
        }
        HorizontalDivider()
        DisclosureRow("Sync details", details) { details = !details }
        if (details) {
            Text(
                "Listening progress and played state sync. Add the same feeds on both phones. Downloads and feed URLs stay local.",
                style = MaterialTheme.typography.bodyMedium,
            )
            TextButton(
                onClick = {
                    details = false
                    sync.disconnect()
                    working = false
                    notice = null
                }
            ) {
                Text("Disconnect")
            }
        }
    }
    notice?.let {
        Text(
            it,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
internal fun SyncScreen(onBack: () -> Unit, embedded: Boolean) {
    Scaffold(
        contentWindowInsets =
            if (embedded) WindowInsets(0, 0, 0, 0) else ScaffoldDefaults.contentWindowInsets,
        topBar = {
            TopAppBar(
                title = { Text("Sync across phones") },
                navigationIcon = { if (!embedded) SettingsBackButton(onBack) },
                windowInsets =
                    if (embedded) WindowInsets(0, 0, 0, 0) else TopAppBarDefaults.windowInsets,
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ListeningSyncSettings()
                }
            }
        }
    }
}
