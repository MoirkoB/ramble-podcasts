package app.ramblepodcast.ui.common

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.ramblepodcast.data.Feed
import app.ramblepodcast.data.Store

@Composable
internal fun DownloadRemovalContent(
    store: Store,
    ep: Feed.Episode?,
    title: String,
    show: String,
    pending: Boolean = false,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Art(store, ep?.artwork.orEmpty(), Modifier.size(60.dp), ep?.artworkUrls.orEmpty())
            Column(Modifier.weight(1f)) {
                Text(
                    title.ifBlank { "Untitled episode" },
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium,
                )
                if (show.isNotBlank())
                    Text(
                        show,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                    )
            }
        }
        Text(
            if (pending) "This cancels the download. Your listening progress will be kept."
            else "This item will no longer be available offline."
        )
    }
}
