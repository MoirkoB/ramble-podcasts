package app.ramblepodcast
 
import app.ramblepodcast.artwork.PodcastThemeArtwork
import app.ramblepodcast.data.Feed
import app.ramblepodcast.data.JobSchedules
import app.ramblepodcast.data.Store
import app.ramblepodcast.data.sync.ListeningSync
import app.ramblepodcast.data.sync.ListeningSyncJob
import app.ramblepodcast.ui.common.PodcastTheme
import app.ramblepodcast.ui.library.LibraryScreen
import app.ramblepodcast.ui.player.ChapterPicker
import app.ramblepodcast.ui.player.PhonePlayback

import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private lateinit var store: Store
    private lateinit var player: PhonePlayback
    private var revision by mutableIntStateOf(0)
    private var catalogRevision by mutableIntStateOf(0)
    private var folderError by mutableStateOf("")
    private val folderPicker =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            val uri = data?.data
            if (result.resultCode == RESULT_OK && data != null && uri != null) {
                lifecycleScope.launch {
                    folderError =
                        withContext(Dispatchers.IO) {
                            try {
                                store.setDownloadFolder(uri, data.flags)
                                ""
                            } catch (_: Exception) {
                                "Couldn’t use that folder. Pick a folder that allows writing."
                            }
                        }
                    revision++
                }
            }
        }

    private fun chooseFolder() {
        folderError = ""
        try {
            folderPicker.launch(
                Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                    .addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                            Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
                    )
            )
        } catch (_: ActivityNotFoundException) {
            folderError = "The Android folder picker isn’t available."
        }
    }

    // Keep result launchers registered in the same order across activity recreation.
    private val chapterPicker = ChapterPicker(this)
    private var chapterImportRevision by mutableIntStateOf(0)

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("chapterPickerEpisodeId", chapterPicker.pendingEpisodeId)
    }

    private fun useAppStorage() {
        lifecycleScope.launch {
            folderError =
                withContext(Dispatchers.IO) {
                    try {
                        store.setDownloadFolder(null, 0)
                        ""
                    } catch (_: Exception) {
                        "Couldn’t switch storage."
                    }
                }
            revision++
        }
    }

    private fun queueDownload(episode: Feed.Episode) {
        lifecycleScope.launch {
            if (!withContext(Dispatchers.IO) { store.download(episode) }) {
                Toast.makeText(this@MainActivity, "Couldn’t queue download", Toast.LENGTH_SHORT)
                    .show()
            }
        }
    }

    private val storeEvents =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.getBooleanExtra(Store.CHAPTER_IMPORT_CHANGED, false) == true) {
                    chapterImportRevision = store.chapterImportGeneration()
                    return
                }
                revision++
                if (intent?.getBooleanExtra(Store.CATALOG_CHANGED, false) == true) catalogRevision++
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        store = Store.get(this)
        chapterPicker.pendingEpisodeId = savedInstanceState?.getString("chapterPickerEpisodeId")
        chapterImportRevision = store.chapterImportGeneration()

        player = PhonePlayback(this, store, restored = savedInstanceState != null)
        setContent {
            var podcastKey by rememberSaveable { mutableStateOf<String?>(null) }
            val subscriptions = remember(revision) { store.subscriptions() }
            val cover =
                remember(podcastKey, subscriptions) {
                    PodcastThemeArtwork.choose(subscriptions, podcastKey)
                }
            PodcastTheme(store, cover) {
                LibraryScreen(
                    store = store,
                    player = player,
                    revision = revision,
                    catalogRevision = catalogRevision,
                    podcastKey = podcastKey,
                    onPodcastSelected = { podcastKey = it },
                    subscriptions = subscriptions,
                    chapterPicker = chapterPicker,
                    chapterImportRevision = chapterImportRevision,
                    folderError = folderError,
                    chooseFolder = ::chooseFolder,
                    useAppStorage = ::useAppStorage,
                    onDownload = ::queueDownload,
                )
            }
        }
        JobSchedules.restore(this)
        if (store.hasFeed()) store.refresh()
    }

    override fun onStart() {
        super.onStart()
        androidx.core.content.ContextCompat.registerReceiver(
            this,
            storeEvents,
            IntentFilter(Store.STATE_ACTION),
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        revision++
        catalogRevision++
        chapterImportRevision = store.chapterImportGeneration()
        player.connect()
        ListeningSyncJob.configure(this)
        ListeningSync.get(this).kick(null)
    }

    override fun onStop() {
        player.disconnect()
        unregisterReceiver(storeEvents)
        super.onStop()
    }
}
