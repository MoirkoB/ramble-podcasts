@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.ramblepodcast.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.ramblepodcast.R
import app.ramblepodcast.data.Store
import app.ramblepodcast.data.SubscriptionVisibility.Surface
import app.ramblepodcast.ui.common.SettingsBackButton

private val visibilityColumn = 64.dp

@Composable
internal fun PodcastManagerScreen(
    store: Store,
    subscriptions: List<Store.Subscription>,
    onAdd: () -> Unit,
    onAddAbs: () -> Unit,
    onClose: () -> Unit,
) {
    var renameKey by rememberSaveable { mutableStateOf<String?>(null) }
    var removeKey by rememberSaveable { mutableStateOf<String?>(null) }
    var menuKey by remember { mutableStateOf<String?>(null) }
    BackHandler(onBack = onClose)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Subscriptions") },
                navigationIcon = { SettingsBackButton(onClick = onClose) },
            )
        },
    ) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = onAdd, modifier = Modifier.weight(1f)) { Text("Add RSS") }
                OutlinedButton(onClick = onAddAbs, modifier = Modifier.weight(1f)) { Text("Add ABS") }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(Modifier.weight(1f))
                VisibilityHeading(R.drawable.ic_subscription_phone, "Phone")
                VisibilityHeading(R.drawable.ic_subscription_car, "Car")
            }
            HorizontalDivider()
            LazyColumn(
                Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            ) {
                items(subscriptions, key = { it.key }) { subscription ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 60.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f)) {
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable(role = Role.Button, onClickLabel = "Subscription options") {
                                        menuKey = subscription.key
                                    }
                                    .padding(end = 8.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(subscription.displayName, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    if (subscription.audiobook) Text(
                                        "Audiobookshelf", style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Icon(
                                    painterResource(R.drawable.ic_subscription_more),
                                    contentDescription = null,
                                    modifier = Modifier.padding(start = 4.dp).size(24.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            DropdownMenu(
                                expanded = menuKey == subscription.key,
                                onDismissRequest = { menuKey = null },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Rename") },
                                    onClick = {
                                        menuKey = null
                                        renameKey = subscription.key
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("Remove", color = MaterialTheme.colorScheme.error) },
                                    onClick = {
                                        menuKey = null
                                        removeKey = subscription.key
                                    },
                                )
                            }
                        }
                        VisibilitySwitch(store, subscription, Surface.PHONE)
                        VisibilitySwitch(store, subscription, Surface.CAR)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
    subscriptions.firstOrNull { it.key == renameKey }?.let { subscription ->
        var name by remember(subscription.key, subscription.displayName) {
            mutableStateOf(subscription.displayName)
        }
        AlertDialog(
            onDismissRequest = { renameKey = null },
            title = { Text("Rename subscription") },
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
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = {
                    store.renameSubscription(subscription.key, "")
                    renameKey = null
                }) { Text("Use original name") }
            },
        )
    }
    subscriptions.firstOrNull { it.key == removeKey }?.let { subscription ->
        AlertDialog(
            onDismissRequest = { removeKey = null },
            title = { Text("Remove subscription?") },
            text = {
                Text("“${subscription.displayName}” will be removed from both lists. Downloads and listening history are kept.")
            },
            dismissButton = { TextButton(onClick = { removeKey = null }) { Text("Cancel") } },
            confirmButton = {
                TextButton(onClick = {
                    store.removeSubscription(subscription.key)
                    removeKey = null
                }) {
                    Text("Remove", color = MaterialTheme.colorScheme.error)
                }
            },
        )
    }

}

@Composable
private fun VisibilityHeading(icon: Int, label: String) {
    Box(Modifier.width(visibilityColumn).height(32.dp), contentAlignment = Alignment.Center) {
        Icon(
            painterResource(icon),
            contentDescription = label,
            modifier = Modifier.size(24.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun VisibilitySwitch(
    store: Store,
    subscription: Store.Subscription,
    surface: Surface,
) {
    val enabled = subscription.visibility.enabled(surface)
    var checked by remember(subscription.key, enabled, surface) { mutableStateOf(enabled) }
    Box(Modifier.width(visibilityColumn), contentAlignment = Alignment.Center) {
        Switch(
            checked = checked,
            onCheckedChange = {
                checked = it
                store.setSubscriptionActive(subscription.key, surface, it)
            },
            modifier = Modifier.semantics {
                contentDescription = subscription.displayName + if (surface == Surface.PHONE)
                    " on phone" else " in car"
            },
        )
    }
}
