package app.ramblepodcast.ui.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.ramblepodcast.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun LicenseSettingsLink() {
    var visible by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf(-1) }
    ListItem(
        headlineContent = { Text("Licenses") },
        supportingContent = { Text("GPLv3") },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        trailingContent = {
            Icon(
                painterResource(R.drawable.ic_library_next), null,
                Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary,
            )
        },
        modifier = Modifier.clickable(role = Role.Button) {
            selected = -1
            visible = true
        },
    )
    if (!visible) return
    val entry = licenseEntries.getOrNull(selected)
    val context = LocalContext.current
    val body by key(entry) {
        produceState<String?>(null) {
            if (entry != null) {
                value = withContext(Dispatchers.IO) {
                    try {
                        entry.assets.joinToString("\n\n") { name ->
                            context.assets.open("licenses/$name").bufferedReader(Charsets.UTF_8).use { it.readText().trim() }
                        }
                    } catch (_: java.io.IOException) {
                        "The bundled license text could not be opened. See the project repository for the notices."
                    }
                }
            }
        }
    }
    val back = {
        if (entry != null) selected = -1 else visible = false
    }
    AlertDialog(
        onDismissRequest = back,
        title = { Text(entry?.title ?: "Licenses") },
        text = {
            key(selected) {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    if (entry == null) {
                        licenseEntries.forEachIndexed { index, item ->
                            ListItem(
                                headlineContent = { Text(item.title) },
                                supportingContent = { Text(item.license) },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                modifier = Modifier.clickable(role = Role.Button) { selected = index },
                            )
                        }
                    } else {
                        val text = body
                        if (text == null) {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        } else {
                            SelectionContainer {
                                Text(text, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        entry.termsUrl?.let { url ->
                            TextButton(onClick = {
                                try {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
                                } catch (_: ActivityNotFoundException) {
                                    Toast.makeText(context, "No app can open the license terms.", Toast.LENGTH_SHORT).show()
                                }
                            }) { Text("View license terms") }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { visible = false }) { Text("Close") } },
        dismissButton = if (entry != null) ({ TextButton(onClick = back) { Text("Back") } }) else null,
    )
}
