package app.ramblepodcast.ui.player

import androidx.compose.runtime.*
import app.ramblepodcast.data.Feed
import app.ramblepodcast.data.Store
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class ChapterState {
    var chapterError by mutableStateOf(false)
    var chapterLoading by mutableStateOf(true)
    var usingImportedChapters by mutableStateOf(false)
    var savedImportUnavailable by mutableStateOf(false)
    var chapters by mutableStateOf(emptyList<Feed.Chapter>())
}

@Composable
internal fun rememberChapters(
    store: Store,
    ep: Feed.Episode,
    chapterImportRevision: Int,
): ChapterState {
    val result = remember(ep.id) { ChapterState() }
    with(result) {
        LaunchedEffect(ep.id, ep.chapters, ep.embeddedChapters, chapterImportRevision) {
            chapterError = false
            savedImportUnavailable = false
            val local =
                try {
                    withContext(Dispatchers.IO) { store.importedChapters(ep.id) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    savedImportUnavailable = true
                    null
                }
            usingImportedChapters = local != null
            if (local != null) {
                chapters = local
                chapterLoading = false
            } else {
                chapters = ep.embeddedChapters
                chapterLoading = ep.chapters.isNotEmpty() || chapters.isEmpty()
                if (chapterLoading)
                    try {
                        chapters = withContext(Dispatchers.IO) { store.chapters(ep) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        chapterError = ep.chapters.isNotEmpty() && chapters.isEmpty()
                    } finally {
                        chapterLoading = false
                    }
            }
        }
    }
    return result
}
