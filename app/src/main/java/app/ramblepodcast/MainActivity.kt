package app.ramblepodcast

import android.Manifest
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.core.content.edit
import androidx.lifecycle.lifecycleScope
import androidx.window.layout.WindowInfoTracker
import app.ramblepodcast.artwork.PodcastThemeArtwork
import app.ramblepodcast.data.Feed
import app.ramblepodcast.data.JobSchedules
import app.ramblepodcast.data.NewEpisodeNotifications
import app.ramblepodcast.data.Store
import app.ramblepodcast.data.sync.ListeningSync
import app.ramblepodcast.data.sync.ListeningSyncJob
import app.ramblepodcast.ui.common.PodcastTheme
import app.ramblepodcast.ui.library.LibraryScreen
import app.ramblepodcast.ui.player.BookFold
import app.ramblepodcast.ui.player.ChapterPicker
import app.ramblepodcast.ui.player.LocalBookFold
import app.ramblepodcast.ui.player.LocalTabletopFold
import app.ramblepodcast.ui.player.PhonePlayback
import app.ramblepodcast.ui.player.TabletopFold
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private lateinit var store: Store
    private var absProgressPoll: Job? = null
    private var postureJob: Job? = null
    private var tabletopFold by mutableStateOf<TabletopFold?>(null)
    private var bookFold by mutableStateOf<BookFold?>(null)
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
    private var notificationOpenRequest by mutableIntStateOf(0)
    private var requestingNotifications = false
    private var refreshOnLaunch = false
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            requestingNotifications = false
            if (!granted) store.setNewEpisodeNotifications(false)
            revision++
            refreshOnLaunchIfReady()
        }

    private fun refreshOnLaunchIfReady() {
        if (refreshOnLaunch && !requestingNotifications) {
            refreshOnLaunch = false
            store.refresh()
        }
    }

    private fun needsNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED

    private fun notificationPermissionAsked(): Boolean =
        getPreferences(Context.MODE_PRIVATE).getBoolean("newEpisodePermissionAsked", false)

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < 33 || requestingNotifications) return
        requestingNotifications = true
        getPreferences(Context.MODE_PRIVATE).edit { putBoolean("newEpisodePermissionAsked", true) }
        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun maybeRequestNotificationPermission() {
        if (
            store.hasFeed() &&
                store.newEpisodeNotifications() &&
                needsNotificationPermission() &&
                !notificationPermissionAsked()
        )
            requestNotificationPermission()
    }

    private fun setEpisodeNotifications(enabled: Boolean) {
        store.setNewEpisodeNotifications(enabled)
        if (!enabled) return
        if (
            needsNotificationPermission() &&
                (!notificationPermissionAsked() ||
                    shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))
        ) {
            requestNotificationPermission()
        } else if (!NewEpisodeNotifications.allowed(this)) {
            val settings =
                if (
                        needsNotificationPermission() ||
                            !getSystemService(NotificationManager::class.java)
                                .areNotificationsEnabled()
                    ) {
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    } else {
                        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_CHANNEL_ID, NewEpisodeNotifications.CHANNEL)
                    }
                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            try {
                startActivity(settings)
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(
                        this,
                        "Enable notifications in Android settings.",
                        Toast.LENGTH_SHORT,
                    )
                    .show()
            }
        }
        revision++
    }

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
                if (intent?.getBooleanExtra(Store.CATALOG_CHANGED, false) == true) {
                    catalogRevision++
                    maybeRequestNotificationPermission()
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        store = Store.get(this)
        NewEpisodeNotifications.configure(this)
        if (savedInstanceState == null && intent.action == NewEpisodeNotifications.OPEN_LIBRARY)
            notificationOpenRequest++
        chapterPicker.pendingEpisodeId = savedInstanceState?.getString("chapterPickerEpisodeId")
        chapterImportRevision = store.chapterImportGeneration()

        player = PhonePlayback(this)
        setContent {
            var podcastKey by rememberSaveable { mutableStateOf<String?>(null) }
            val subscriptions = remember(revision) { store.subscriptions() }
            // The browsing library uses its selected subscription (or Ramble's
            // original palette for the combined feed). The episode player and dock
            // independently derive their accent from the actual episode artwork.
            val cover =
                remember(podcastKey, subscriptions) {
                    PodcastThemeArtwork.choose(subscriptions, podcastKey)
                }
            PodcastTheme(store, cover) {
                CompositionLocalProvider(
                    LocalTabletopFold provides tabletopFold,
                    LocalBookFold provides bookFold,
                ) {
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
                        notificationOpenRequest = notificationOpenRequest,
                        onEpisodeNotifications = ::setEpisodeNotifications,
                    )
                }
            }
        }
        JobSchedules.restore(this)
        refreshOnLaunch = store.hasFeed()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == NewEpisodeNotifications.OPEN_LIBRARY) notificationOpenRequest++
    }

    override fun onResume() {
        super.onResume()
        revision++
        maybeRequestNotificationPermission()
        refreshOnLaunchIfReady()
        store.refreshAudiobooks()
        store.refreshAbsProgress()
        store.queueCurrentHardcover()
        app.ramblepodcast.ui.settings.RambleUpdater.check(this, false)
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
        postureJob?.cancel()
        postureJob =
            lifecycleScope.launch {
                try {
                    WindowInfoTracker.getOrCreate(this@MainActivity)
                        .windowLayoutInfo(this@MainActivity)
                        .collect { layout ->
                            tabletopFold = TabletopFold.from(layout)
                            bookFold = BookFold.from(layout)
                        }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Unsupported devices keep the ordinary layout.
                    tabletopFold = null
                    bookFold = null
                }
            }
        ListeningSyncJob.configure(this)
        ListeningSync.get(this).kick(null)
        absProgressPoll =
            lifecycleScope.launch {
                while (isActive) {
                    delay(30_000)
                    store.refreshAbsProgress()
                }
            }
    }

    override fun onStop() {
        postureJob?.cancel()
        postureJob = null
        absProgressPoll?.cancel()
        absProgressPoll = null
        player.disconnect()
        unregisterReceiver(storeEvents)
        super.onStop()
    }
}
