@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
)

package app.ramblepodcast.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
    embedded: Boolean,
    revision: Int,
    onEpisodeNotifications: (Boolean) -> Unit,
) {
    var renameKey by rememberSaveable { mutableStateOf<String?>(null) }
    var removeKey by rememberSaveable { mutableStateOf<String?>(null) }
    var menuKey by remember { mutableStateOf<String?>(null) }
    BackHandler(onBack = onClose)
    Scaffold(
        contentWindowInsets =
            if (embedded) WindowInsets(0, 0, 0, 0) else ScaffoldDefaults.contentWindowInsets,
        topBar = {
            TopAppBar(
                title = {
                    Text("Manage Subscriptions", maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                windowInsets =
                    if (embedded) WindowInsets(0, 0, 0, 0) else TopAppBarDefaults.windowInsets,
                navigationIcon = { if (!embedded) SettingsBackButton(onClick = onClose) },
            )
        },
    ) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = onAdd, modifier = Modifier.weight(1f)) { Text("Add RSS") }
                OutlinedButton(onClick = onAddAbs, modifier = Modifier.weight(1f)) {
                    Text("Add ABS")
                }
            }
            LazyColumn(
                Modifier.weight(1f, fill = false)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .clip(MaterialTheme.shapes.large)
                    .background(MaterialTheme.colorScheme.surfaceContainer),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            ) {
                if (embedded)
                    item { EpisodeNotificationSetting(store, revision, onEpisodeNotifications) }
                stickyHeader {
                    Column(
                        Modifier.fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Spacer(Modifier.weight(1f))
                            VisibilityHeading(R.drawable.ic_subscription_phone, "Phone")
                            VisibilityHeading(R.drawable.ic_subscription_car, "Car")
                        }
                        HorizontalDivider()
                    }
                }
                items(subscriptions, key = { it.key }) { subscription ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f)) {
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable(
                                        role = Role.Button,
                                        onClickLabel = "Subscription options",
                                    ) {
                                        menuKey = subscription.key
                                    }
                                    .padding(end = 8.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        subscription.displayName,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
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
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                tonalElevation = 0.dp,
                                shadowElevation = 8.dp,
                                border =
                                    BorderStroke(
                                        1.dp,
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                            alpha = .45f
                                        ),
                                    ),
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Rename") },
                                    onClick = {
                                        menuKey = null
                                        renameKey = subscription.key
                                    },
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text("Remove", color = MaterialTheme.colorScheme.error)
                                    },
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
    subscriptions
        .firstOrNull { it.key == renameKey }
        ?.let { subscription ->
            var name by
                rememberSaveable(subscription.key) { mutableStateOf(subscription.displayName) }
            var restoreOriginal by rememberSaveable(subscription.key) { mutableStateOf(false) }
            AlertDialog(
                onDismissRequest = { renameKey = null },
                title = { Text("Rename subscription") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        OutlinedTextField(
                            name,
                            {
                                name = it.take(100)
                                restoreOriginal = false
                            },
                            label = { Text("Display name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        TextButton(
                            onClick = {
                                name = subscription.title
                                restoreOriginal = true
                            }
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_library_restore),
                                null,
                                Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Use original name")
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            // Store clears the override when the saved label equals the real source
                            // title.
                            store.renameSubscription(
                                subscription.key,
                                if (restoreOriginal) "" else name.trim(),
                            )
                            renameKey = null
                        },
                        enabled = name.isNotBlank(),
                    ) {
                        Text("Save")
                    }
                },
                dismissButton = { TextButton(onClick = { renameKey = null }) { Text("Cancel") } },
            )
        }
    subscriptions
        .firstOrNull { it.key == removeKey }
        ?.let { subscription ->
            AlertDialog(
                onDismissRequest = { removeKey = null },
                title = { Text("Remove ${subscription.displayName}?") },
                text = {
                    Text(
                        "This subscription will be removed from the phone and car lists. Downloads and listening history are kept."
                    )
                },
                dismissButton = { TextButton(onClick = { removeKey = null }) { Text("Cancel") } },
                confirmButton = {
                    TextButton(
                        onClick = {
                            store.removeSubscription(subscription.key)
                            removeKey = null
                        }
                    ) {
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
private fun VisibilitySwitch(store: Store, subscription: Store.Subscription, surface: Surface) {
    val enabled = subscription.visibility.enabled(surface)
    var checked by remember(subscription.key, enabled, surface) { mutableStateOf(enabled) }
    Box(Modifier.width(visibilityColumn), contentAlignment = Alignment.Center) {
        Switch(
            checked = checked,
            onCheckedChange = {
                checked = it
                store.setSubscriptionActive(subscription.key, surface, it)
            },
            modifier =
                Modifier.semantics {
                    contentDescription =
                        subscription.displayName +
                            if (surface == Surface.PHONE) " on phone" else " in car"
                },
        )
    }
}
