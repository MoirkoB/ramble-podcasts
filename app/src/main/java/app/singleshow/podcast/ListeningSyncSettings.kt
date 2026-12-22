package app.singleshow.podcast

import android.app.Activity
import android.content.SharedPreferences
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import java.text.DateFormat
import java.util.Date

@Composable
internal fun ListeningSyncSettings() {
    val context = LocalContext.current
    val sync = remember(context) { ListeningSync.get(context) }
    val client = remember(context) { Identity.getAuthorizationClient(context) }
    var revision by remember { mutableIntStateOf(0) }
    var working by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    DisposableEffect(sync) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> revision++ }
        sync.preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { sync.preferences.unregisterOnSharedPreferenceChangeListener(listener) }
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

    Text("Sync across phones", style = MaterialTheme.typography.titleMedium)
    Text(
        "Sync listening progress and played episodes. Add the same feeds on both phones. Downloads and RSS links stay on this phone.",
        style = MaterialTheme.typography.bodyMedium,
    )
    if (!connected) {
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
        TextButton(
            onClick = {
                sync.disconnect()
                working = false
                notice = null
            }
        ) {
            Text("Disconnect")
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
