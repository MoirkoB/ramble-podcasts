package app.ramblepodcast.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

@Composable
internal fun AbsDialog(
    busy: Boolean,
    error: String,
    close: () -> Unit,
    connect: (String, String, String, String) -> Unit,
) {
    var server by remember { mutableStateOf("") }
    var http by remember { mutableStateOf(false) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!busy) close() },
        title = { Text("Add Audiobookshelf") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !http,
                        onClick = { http = false },
                        label = { Text("HTTPS") },
                        enabled = !busy,
                    )
                    FilterChip(
                        selected = http,
                        onClick = { http = true },
                        label = { Text("HTTP") },
                        enabled = !busy,
                    )
                }
                OutlinedTextField(
                    server,
                    { value ->
                        when {
                            value.startsWith("https://", ignoreCase = true) -> {
                                http = false
                                server = value.substring(8)
                            }
                            value.startsWith("http://", ignoreCase = true) -> {
                                http = true
                                server = value.substring(7)
                            }
                            else -> server = value
                        }
                    },
                    label = { Text("Server address") },
                    prefix = { Text(if (http) "http://" else "https://") },
                    placeholder = { Text("server:13378") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    singleLine = true,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !apiKey,
                        onClick = {
                            if (!busy) {
                                apiKey = false
                                key = ""
                            }
                        },
                        label = { Text("Sign in") },
                        enabled = !busy,
                    )
                    FilterChip(
                        selected = apiKey,
                        onClick = {
                            if (!busy) {
                                apiKey = true
                                password = ""
                            }
                        },
                        label = { Text("API key") },
                        enabled = !busy,
                    )
                }
                if (apiKey)
                    OutlinedTextField(
                        key,
                        { key = it },
                        label = { Text("API key") },
                        enabled = !busy,
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )
                else {
                    OutlinedTextField(
                        username,
                        { username = it },
                        label = { Text("Username") },
                        enabled = !busy,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        password,
                        { password = it },
                        label = { Text("Password") },
                        enabled = !busy,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    )
                }
                if (http)
                    Text(
                        "HTTP is for trusted LAN or Tailscale connections. HTTP itself does not encrypt credentials or media.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                Text(
                    "Unfinished audiobooks from your accessible libraries appear here; progress syncs with your account.",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(
                enabled =
                    !busy &&
                        server.isNotBlank() &&
                        (if (apiKey) key.isNotBlank()
                        else username.isNotBlank() && password.isNotEmpty()),
                onClick = {
                    connect(
                        (if (http) "http://" else "https://") + server.trim(),
                        username.trim(),
                        password,
                        if (apiKey) key.trim() else "",
                    )
                },
            ) {
                Text("Connect")
            }
        },
        dismissButton = { TextButton(onClick = close, enabled = !busy) { Text("Cancel") } },
    )
}
