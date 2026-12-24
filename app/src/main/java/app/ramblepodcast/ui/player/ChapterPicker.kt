package app.ramblepodcast.ui.player

import app.ramblepodcast.data.Store

import android.content.ActivityNotFoundException
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The picker can outlive the displayed episode. Keep its original ID until the result returns. */
internal class ChapterPicker(private val activity: ComponentActivity) {
    var pendingEpisodeId: String? = null
    var editing by mutableStateOf(false)
        private set

    private val store
        get() = Store.get(activity)

    private val chapterPicker =
        activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            val id = pendingEpisodeId
            pendingEpisodeId = null
            if (id != null && uri != null)
                editChapterImport("Couldn’t open that chapter file.", "Chapters imported.") {
                    val input =
                        try {
                            activity.contentResolver.openInputStream(uri)
                        } catch (_: Exception) {
                            null
                        } ?: throw java.io.IOException("Couldn’t open that chapter file.")
                    input.use { store.importChapters(id, it) }
                }
        }

    fun choose(id: String) {
        if (editing || pendingEpisodeId != null) return
        pendingEpisodeId = id
        try {
            // Different document providers label .json as JSON, text, or binary.
            // Accept locally by contents, not by a possibly incorrect MIME label.
            chapterPicker.launch(arrayOf("*/*"))
        } catch (_: ActivityNotFoundException) {
            pendingEpisodeId = null
            Toast.makeText(activity, "The Android file picker isn’t available.", Toast.LENGTH_SHORT)
                .show()
        }
    }

    private fun editChapterImport(fallback: String, success: String? = null, edit: () -> Unit) {
        if (editing) return
        editing = true
        activity.lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { edit() }
                if (success != null) Toast.makeText(activity, success, Toast.LENGTH_SHORT).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(
                        activity,
                        (e as? java.io.IOException)?.message ?: fallback,
                        Toast.LENGTH_LONG,
                    )
                    .show()
            } finally {
                editing = false
            }
        }
    }

    fun remove(episodeId: String) {
        editChapterImport("Couldn’t remove the imported chapters.") {
            store.removeChapterImport(episodeId)
        }
    }
}
