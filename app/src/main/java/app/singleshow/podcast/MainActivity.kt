@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
package app.singleshow.podcast

import android.content.*
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadata
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import android.text.Html
import android.text.SpannableString
import android.text.style.URLSpan
import android.text.util.Linkify
import android.text.format.Formatter
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.anchoredDraggable
import androidx.compose.foundation.gestures.animateTo
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.lifecycle.lifecycleScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    private lateinit var store: Store
    private lateinit var browser: MediaBrowser
    private var controller by mutableStateOf<MediaController?>(null)
    private var metadata by mutableStateOf<MediaMetadata?>(null)
    private var playback by mutableStateOf<PlaybackState?>(null)
    private var revision by mutableIntStateOf(0)
    private var catalogRevision by mutableIntStateOf(0)
    private lateinit var playerLaunchEntry: PlayerLaunchRule.Entry
    private var startupPlayerId by mutableStateOf<String?>(null)
    private var folderError by mutableStateOf("")
    private val folderPicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data=result.data
        val uri=data?.data
        if(result.resultCode==RESULT_OK && data!=null && uri!=null) {
            lifecycleScope.launch {
                folderError=withContext(Dispatchers.IO){
                    try{store.setDownloadFolder(uri,data.flags);""}
                    catch(_:Exception){"Couldn’t use that folder. Pick a folder that allows writing."}
                }
                revision++
            }
        }
    }
    private fun chooseFolder(){
        folderError=""
        try {
            folderPicker.launch(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION))
        }catch(_:ActivityNotFoundException){folderError="The Android folder picker isn’t available."}
    }
    private var chapterPickerEpisodeId: String? = null
    private var chapterImportRevision by mutableIntStateOf(0)
    private var chapterEditRunning by mutableStateOf(false)
    private val chapterPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val id=chapterPickerEpisodeId
        chapterPickerEpisodeId=null
        if(id!=null && uri!=null) editChapterImport("Couldn’t open that chapter file.","Chapters imported.") {
            val input=try{contentResolver.openInputStream(uri)}catch(_:Exception){null}
                ?:throw java.io.IOException("Couldn’t open that chapter file.")
            input.use{store.importChapters(id,it)}
        }
    }
    private fun chooseChapters(id:String) {
        if(chapterEditRunning||chapterPickerEpisodeId!=null)return
        chapterPickerEpisodeId=id
        try {
            // Different document providers label .json as JSON, text, or binary.
            // Accept locally by contents, not by a possibly incorrect MIME label.
            chapterPicker.launch(arrayOf("*/*"))
        }catch(_:ActivityNotFoundException){
            chapterPickerEpisodeId=null
            Toast.makeText(this,"The Android file picker isn’t available.",Toast.LENGTH_SHORT).show()
        }
    }
    private fun editChapterImport(fallback:String,success:String?=null,edit:()->Unit) {
        if(chapterEditRunning)return
        chapterEditRunning=true
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO){edit()}
                if(success!=null)Toast.makeText(this@MainActivity,success,Toast.LENGTH_SHORT).show()
            } catch(e:CancellationException) {
                throw e
            } catch(e:Exception) {
                Toast.makeText(this@MainActivity,
                    (e as? java.io.IOException)?.message ?: fallback,Toast.LENGTH_LONG).show()
            } finally {
                chapterEditRunning=false
            }
        }
    }
    override fun onSaveInstanceState(outState:Bundle){
        super.onSaveInstanceState(outState)
        outState.putString("chapterPickerEpisodeId",chapterPickerEpisodeId)
    }
    private fun useAppStorage() {
        lifecycleScope.launch {
            folderError=withContext(Dispatchers.IO){
                try{store.setDownloadFolder(null,0);""}
                catch(_:Exception){"Couldn’t switch storage."}
            }
            revision++
        }
    }
    private fun showName(f:Feed):String=store.showName(f)
    private val controls = object : MediaController.Callback() {
        override fun onMetadataChanged(value: MediaMetadata?) { metadata=value }
        override fun onPlaybackStateChanged(value: PlaybackState?) { playback=value }
    }
    private val storeEvents = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if(intent?.getBooleanExtra(Store.CHAPTER_IMPORT_CHANGED,false)==true){
                chapterImportRevision=store.chapterImportGeneration()
                return
            }
            revision++
            if(intent?.getBooleanExtra("catalog",false)==true) catalogRevision++
        }
    }
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        store=Store.get(this)
        chapterPickerEpisodeId=savedInstanceState?.getString("chapterPickerEpisodeId")
        chapterImportRevision=store.chapterImportGeneration()
        playerLaunchEntry=PlayerLaunchRule.Entry(savedInstanceState!=null)
        browser=MediaBrowser(this, ComponentName(this,Playback::class.java),object:MediaBrowser.ConnectionCallback(){
            override fun onConnected(){
                controller?.unregisterCallback(controls)
                controller=MediaController(this@MainActivity,browser.sessionToken).also {
                    metadata=it.metadata;playback=it.playbackState;it.registerCallback(controls)
                }
                if(playerLaunchEntry.consume()){
                    startupPlayerId=metadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)
                        ?.takeIf(::shouldOpenPlayerOnEntry)
                }
            }
            override fun onConnectionSuspended(){controller?.unregisterCallback(controls);controller=null}
            override fun onConnectionFailed(){controller?.unregisterCallback(controls);controller=null}
        },null)
        setContent {
            val isDark=isSystemInDarkTheme()
            val themeRevision=revision
            var podcastKey by rememberSaveable { mutableStateOf<String?>(null) }
            val subscriptions=remember(themeRevision){store.subscriptions()}
            val showNotice=remember(podcastKey,subscriptions){PodcastThemeArtwork.choose(subscriptions,podcastKey)}
            val hue by produceState<Float?>(null,showNotice) {
                value=null
                if(showNotice.isNotEmpty())value=withContext(Dispatchers.IO){
                    store.artFile(showNotice)?.let{file->
                        BitmapFactory.decodeFile(file.path)?.let{source->
                            val scaled=Bitmap.createScaledBitmap(source,32,32,true)
                            try {
                                val pixels=IntArray(32*32)
                                scaled.getPixels(pixels,0,32,0,0,32,32)
                                ArtworkHue.choose(pixels)
                            }finally{if(scaled!==source)scaled.recycle();source.recycle()}
                        }
                    }
                }
            }
            val primary by animateColorAsState(hue?.let{Color.hsv(it,if(isDark).27f else .68f,if(isDark).96f else .37f)}
                ?:if(isDark)Color(0xFFFFB691) else Color(0xFF944422), tween(210), label="show accent")
            val base by animateColorAsState(hue?.let{Color.hsv(it,if(isDark).22f else .035f,if(isDark).104f else .976f)}
                ?:if(isDark)Color(0xFF181321) else Color(0xFFFFFAF8),tween(210),label="show background")
            val tint by animateColorAsState(hue?.let{Color.hsv(it,if(isDark).39f else .13f,if(isDark).29f else .94f)}
                ?:if(isDark)Color(0xFF463348) else Color(0xFFF4DDD5),tween(210),label="show container")
            val color=if(isDark)darkColorScheme(primary=primary,onPrimary=Color(0xFF20161C),secondaryContainer=tint,
                onSecondaryContainer=Color(0xFFF1F2F1),background=base,surface=base,surfaceVariant=tint)
                else lightColorScheme(primary=primary,onPrimary=Color.White,secondaryContainer=tint,
                    onSecondaryContainer=Color(0xFF271916),background=base,surface=base,surfaceVariant=tint)
            MaterialTheme(colorScheme=color){ App(podcastKey,{podcastKey=it},subscriptions) }
        }
        ScanJob.configure(this)
        if(store.hasFeed())store.refresh()
    }
    override fun onStart() {
        super.onStart()
        androidx.core.content.ContextCompat.registerReceiver(this,storeEvents,IntentFilter(Store.STATE_ACTION),
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        revision++;catalogRevision++
        chapterImportRevision=store.chapterImportGeneration()
        if(!browser.isConnected)browser.connect()
        ListeningSyncJob.configure(this)
        ListeningSync.get(this).kick(null)
    }
    override fun onStop(){
        playerLaunchEntry.cancel()
        startupPlayerId=null
        controller?.unregisterCallback(controls);controller=null
        browser.disconnect();unregisterReceiver(storeEvents)
        super.onStop()
    }

    private fun shouldOpenPlayerOnEntry(id:String):Boolean{
        if(!store.openPlayerOnLaunch()||metadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)!=id||
            store.find(id)==null)return false
        val state=playback ?: return false
        val position=state.position.takeIf{it>=0} ?: store.position(id)
        return PlayerLaunchRule.shouldOpen(state.state,position,store.listened(id),store.miniPlayerDismissed(id))
    }

    private fun play(ep:Feed.Episode) {controller?.transportControls?.playFromMediaId(ep.id,null)}
    private fun toggle(){
        val controls=controller?.transportControls ?: return
        if(playing())controls.pause() else controls.play()
    }
    private fun playing():Boolean = playback?.state in listOf(PlaybackState.STATE_PLAYING,PlaybackState.STATE_BUFFERING)
    @Composable private fun App(podcastKey:String?,onPodcastSelected:(String?)->Unit,subscriptions:List<Store.Subscription>) {
        // Read revision so mutable repository snapshots are reflected in Compose.
        val tick=revision
        val catalog=catalogRevision
        val feed=remember(tick){store.feed}
        val hasFeed=remember(tick){store.hasFeed()}
        var settings by rememberSaveable { mutableStateOf(false) }
        var downloadManagerOpen by rememberSaveable { mutableStateOf(false) }
        var backupOpen by rememberSaveable { mutableStateOf(false) }
        var commentConverterEpisodeId by rememberSaveable { mutableStateOf<String?>(null) }
        val restoreGeneration=remember(tick){store.restoreGeneration}
        var editFeed by remember { mutableStateOf(false) }
        var speedEpisode by remember { mutableStateOf<Feed.Episode?>(null) }
        var confirmDelete by remember { mutableStateOf<Feed.Episode?>(null) }
        var addingFromKeys by remember { mutableStateOf<Set<String>?>(null) }
        var addError by remember { mutableStateOf("") }
        val listPrefs=remember{getSharedPreferences("episode_list",MODE_PRIVATE)}
        var savedStatusFilter by rememberSaveable { mutableIntStateOf(listPrefs.getInt("status_filter",0)) }
        val statusFilter=EpisodeFilter.normalize(savedStatusFilter)
        var onlyDownloads by rememberSaveable { mutableStateOf(listPrefs.getBoolean("downloaded_only",false)) }
        var viewMenu by rememberSaveable { mutableStateOf(false) }
        var podcastMenu by remember { mutableStateOf(false) }
        val activePodcasts=remember(subscriptions){subscriptions.filter { it.active }}
        val selectedPodcast=activePodcasts.firstOrNull { it.key==podcastKey }
        val selectedPodcastKey=selectedPodcast?.key

        LaunchedEffect(restoreGeneration){
            if(restoreGeneration>0){
                savedStatusFilter=listPrefs.getInt("status_filter",0)
                onlyDownloads=listPrefs.getBoolean("downloaded_only",false)
            }
        }
        var choosingStorage by remember { mutableStateOf(false) }
        var selecting by remember { mutableStateOf(false) }
        var selection by remember { mutableStateOf(emptySet<String>()) }
        var bulkRunning by remember { mutableStateOf(false) }
        val listState=rememberLazyListState()
        val scope=rememberCoroutineScope()
        var openPlayerId by rememberSaveable{mutableStateOf<String?>(null)}
        val expansion=remember{PlayerExpansionState(openPlayerId)}
        var miniHeight by remember{mutableIntStateOf(0)}
        fun settlePlayer(open:Boolean){
            if(!open)commentConverterEpisodeId=null
            openPlayerId=if(open)expansion.episodeId else null
            scope.launch{expansion.settle(open)}
        }
        LaunchedEffect(startupPlayerId){
            val id=startupPlayerId ?: return@LaunchedEffect
            startupPlayerId=null
            if(selecting || backupOpen || commentConverterEpisodeId!=null || downloadManagerOpen || editFeed || choosingStorage ||
                !shouldOpenPlayerOnEntry(id) || expansion.episodeId==id)return@LaunchedEffect
            settings=false
            expansion.begin(id)
            settlePlayer(true)
        }
        fun exitSelection(){selecting=false;selection=emptySet()}
        fun toggleSelection(id:String){selection=if(id in selection)selection-id else selection+id}
        fun choosePodcast(key:String?) {
            podcastMenu=false
            if (podcastKey==key) return
            onPodcastSelected(key)
            exitSelection()
            scope.launch { listState.scrollToItem(0) }
        }
        LaunchedEffect(podcastKey,selectedPodcastKey,subscriptions) {
            if (podcastKey!=null && selectedPodcastKey==null && subscriptions.isNotEmpty()) {
                onPodcastSelected(null)
                exitSelection()
                listState.scrollToItem(0)
            }
        }
        val downloadStates by produceState<Map<String,Int>>(emptyMap(),catalog) {
            do {
                value=withContext(Dispatchers.IO){store.downloadStates()}
                if(Store.PENDING !in value.values)break
                delay(1600)
            } while(true)
        }
        val shown=remember(feed,statusFilter,onlyDownloads,downloadStates,tick,selectedPodcastKey){
            feed?.episodes?.filter { ep ->
                (selectedPodcastKey==null || store.episodeSubscriptionKey(ep.id)==selectedPodcastKey) &&
                    (!onlyDownloads || downloadStates[ep.id]==Store.DOWNLOADED) &&
                    when(statusFilter) {
                        1 -> !store.listened(ep.id)
                        2 -> store.listened(ep.id)
                        else -> true
                    }
            }.orEmpty()
        }
        val autoPlayNext=remember(tick){store.autoPlayNext()}
        val phoneOrder=remember(shown,autoPlayNext,statusFilter,onlyDownloads){
            Store.PhonePlaybackOrder(if(autoPlayNext)shown.map{it.id} else emptyList(),statusFilter,onlyDownloads)
        }
        SideEffect{store.publishPhonePlaybackOrder(phoneOrder)}
        val nowId=metadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)
        val advancedFrom=playback?.extras?.getString(Playback.ADVANCED_FROM_KEY)
        val advancedTo=playback?.extras?.getString(Playback.ADVANCED_TO_KEY)
        LaunchedEffect(nowId,advancedFrom,advancedTo){
            if(commentConverterEpisodeId==null&&nowId!=null&&nowId==advancedTo&&advancedFrom!=null&&openPlayerId==advancedFrom&&
                expansion.episodeId==advancedFrom&&store.find(nowId)!=null){
                openPlayerId=nowId
                expansion.replaceOpenEpisode(nowId)
            }
        }
        val current=nowId?.let(store::find)
        val miniDismissed=remember(tick,nowId){nowId?.let(store::miniPlayerDismissed)==true}
        val miniEpisode=if(miniDismissed)null else current
        val miniProgress=miniPlayerProgress(current,tick)
        val expanded=expansion.episodeId?.let(store::find)
        val artworkColors=remember(tick){store.episodeArtworkColors()}
        val swapUnfoldedPlayer=remember(tick){store.swapUnfoldedPlayer()}
        val miniPreview by remember(expansion){derivedStateOf{expansion.fraction<.23f}}
        val snack=remember{SnackbarHostState()}
        fun bulk(mode:Int){
            val targets=selection.mapNotNull(store::find)
            if(targets.isEmpty()||bulkRunning)return
            bulkRunning=true
            scope.launch {
                val result=withContext(Dispatchers.IO) {
                    if(mode==0){
                        var queued=0;var already=0;var failed=0
                        targets.forEach { ep->
                            when(store.downloadState(ep.id)){
                                Store.PENDING,Store.DOWNLOADED->already++
                                else->if(store.download(ep))queued++ else failed++
                            }
                        }
                        buildList {
                            if(queued>0)add("$queued queued")
                            if(already>0)add("$already already saved or queued")
                            if(failed>0)add("$failed couldn’t be queued")
                        }.joinToString(" · ")
                    } else {
                        targets.forEach { store.setListened(it.id,mode==1) }
                        "${targets.size} marked ${if(mode==1)"played" else "unplayed"}"
                    }
                }
                bulkRunning=false;exitSelection()
                if(result.isNotEmpty())snack.showSnackbar(result)
            }
        }
        val error=remember(tick){store.error}
        val refreshing=remember(tick){store.refreshing}
        val playbackError=playback?.takeIf{it.state==PlaybackState.STATE_ERROR}?.errorMessage?.toString()
        LaunchedEffect(playbackError){if(!playbackError.isNullOrBlank())snack.showSnackbar(playbackError)}
        val addingSubscription=remember(tick){store.addingSubscription}
        val subscriptionAddError=remember(tick){store.subscriptionAddError}
        LaunchedEffect(tick,addingSubscription,subscriptionAddError) {
            val initialKeys=addingFromKeys ?: return@LaunchedEffect
            if (subscriptions.any { it.key !in initialKeys }) {
                editFeed=false
                addingFromKeys=null
                addError=""
            } else if (!addingSubscription && subscriptionAddError.isNotEmpty()) {
                addingFromKeys=null
                addError=subscriptionAddError
            }
        }
        if(backupOpen){
            BackupScreen(store){backupOpen=false}
            return
        }
        if(downloadManagerOpen){
            BackHandler{downloadManagerOpen=false}
            DownloadManagerScreen(store,catalog){downloadManagerOpen=false}
            return
        }
        BackHandler(settings||selecting){
            if(settings)settings=false else exitSelection()
        }
        BackHandler(expanded!=null){settlePlayer(false)}
        BoxWithConstraints(Modifier.fillMaxSize()) {
        val density=LocalDensity.current
        val travel=with(density){maxHeight.toPx()}-miniHeight
        val detailTravel=if(miniEpisode!=null&&expanded?.id==miniEpisode.id) travel else with(density){maxHeight.toPx()}
        val drag=rememberDraggableState{delta->expansion.drag(delta,travel)}
        Scaffold(
            modifier=if(expanded==null)Modifier.fillMaxSize() else Modifier.fillMaxSize().clearAndSetSemantics{},
            snackbarHost={if(expanded==null)SnackbarHost(snack)},
            topBar={
                TopAppBar(
                    title={
                        if(!selecting&&!settings) {
                            Box {
                                val header=selectedPodcast?.displayName ?: stringResource(R.string.app_name)
                                val choice=if(activePodcasts.isEmpty()) Modifier else Modifier.clickable(
                                    role=Role.Button,onClickLabel="Choose podcast"){podcastMenu=true}
                                Row(modifier=choice.padding(end=8.dp).heightIn(min=48.dp),
                                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)){
                                    PodcastSelectorArt(selectedPodcast?.artwork,31.dp)
                                    Text(header,Modifier.weight(1f,fill=false),maxLines=1,overflow=TextOverflow.Ellipsis)
                                    if(activePodcasts.isNotEmpty())Text("▾",style=MaterialTheme.typography.titleMedium,
                                        color=MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                DropdownMenu(expanded=podcastMenu&&activePodcasts.isNotEmpty(),
                                    onDismissRequest={podcastMenu=false},modifier=Modifier.widthIn(max=320.dp)){
                                    DropdownMenuItem(text={Text("All podcasts")},onClick={choosePodcast(null)},
                                        leadingIcon={PodcastSelectorArt(null,32.dp)},
                                        trailingIcon={if(selectedPodcastKey==null)Text("✓",Modifier.semantics { contentDescription="Selected" })})
                                    HorizontalDivider()
                                    activePodcasts.forEach { subscription ->
                                        DropdownMenuItem(text={Text(subscription.displayName,maxLines=2,overflow=TextOverflow.Ellipsis)},
                                            onClick={choosePodcast(subscription.key)},
                                            leadingIcon={PodcastSelectorArt(subscription.artwork,32.dp)},
                                            trailingIcon={if(selectedPodcastKey==subscription.key)Text("✓",Modifier.semantics { contentDescription="Selected" })})
                                    }
                                }
                            }
                        }else Text(if(selecting)selection.size.toString()+" selected" else "Settings",maxLines=1,overflow=TextOverflow.Ellipsis)
                    },
                    navigationIcon={
                        if(selecting)TextButton(onClick={exitSelection()}){Text("Close")}
                        else if(settings) SettingsBackButton(onClick={settings=false})
                    },
                    actions={
                        if(!selecting && hasFeed && !settings) {
                            val active=statusFilter!=0||onlyDownloads
                            IconButton(onClick={viewMenu=true}){
                                BadgedBox(badge={if(active)Badge()}){
                                    Icon(painterResource(R.drawable.ic_list_controls),contentDescription="Filter episodes")
                                }
                            }
                            IconButton(onClick={settings=true}){
                                Icon(painterResource(R.drawable.ic_settings_cog),contentDescription="Settings")
                            }
                        }
                    }
                )
            },
            bottomBar={
                if(selecting) {
                    Surface(tonalElevation=4.dp){
                        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal=12.dp,vertical=5.dp),
                            horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically){
                            val allSelected=shown.isNotEmpty()&&shown.all{it.id in selection}
                            val hasSelection=selection.isNotEmpty()&&!bulkRunning
                            PlayerAction(R.drawable.ic_select_episodes,if(allSelected)"Deselect all" else "Select all shown",allSelected,
                                {selection=if(allSelected)emptySet() else shown.map{it.id}.toSet()},
                                enabled=shown.isNotEmpty()&&!bulkRunning)
                            PlayerAction(R.drawable.ic_player_download,"Queue downloads",false,{bulk(0)},enabled=hasSelection)
                            PlayerAction(R.drawable.ic_player_played,"Mark played",false,{bulk(1)},enabled=hasSelection)
                            PlayerAction(R.drawable.ic_player_unplayed,"Mark unplayed",false,{bulk(2)},enabled=hasSelection)
                        }
                    }
                } else if(!settings && miniEpisode!=null) {
                    MiniPlayerBar(
                        miniEpisode,miniProgress,
                        Modifier.onSizeChanged{miniHeight=it.height}.draggable(
                            state=drag, orientation=Orientation.Vertical,
                            enabled=miniHeight>0&&travel>0f,
                            onDragStarted={ expansion.begin(miniEpisode.id) },
                            onDragStopped={velocity->
                                val open=PlayerDragRule.shouldOpen(expansion.fraction,velocity,travel,density.density)
                                openPlayerId=if(open)expansion.episodeId else null
                                expansion.settle(open,if(travel>0f) -velocity/travel else 0f)
                            }
                        ),
                        onOpen={expansion.begin(miniEpisode.id);settlePlayer(true)},
                        onToggle={toggle()},
                        onDismiss=controller?.let{ active->
                            { active.transportControls.sendCustomAction(Playback.DISMISS_MINI_ACTION,Bundle().apply{
                                putString(MediaMetadata.METADATA_KEY_MEDIA_ID,miniEpisode.id)
                            }) }
                        }
                    )
                }
            }
        ){ insets ->
            val area=Modifier.fillMaxSize()
            val route=if(settings)"settings" else "list"
            Crossfade(targetState=route, modifier=area.padding(insets),animationSpec=tween(160),label="screen transition"){ screen ->
            when {
                screen=="settings" -> Settings(area,{addError="";editFeed=true},
                    {choosingStorage=true},{downloadManagerOpen=true},{backupOpen=true},tick,subscriptions)
                subscriptions.isNotEmpty() && subscriptions.none { it.active } -> Box(
                    area.padding(24.dp),contentAlignment=Alignment.Center
                ) {
                    Column(horizontalAlignment=Alignment.CenterHorizontally,
                        verticalArrangement=Arrangement.spacedBy(12.dp)) {
                        Text("No active podcasts",style=MaterialTheme.typography.headlineSmall)
                        Text("Turn on a podcast to see its episodes.",color=MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(onClick={settings=true}){Text("Manage podcasts")}
                    }
                }
                feed==null && !hasFeed -> Welcome(area,refreshing){addError="";editFeed=true}
                else -> PullToRefreshBox(
                    isRefreshing=refreshing,onRefresh={if(!refreshing&&!selecting)store.refresh()},
                    modifier=area.semantics {
                        if(!refreshing&&!selecting)customActions=listOf(CustomAccessibilityAction("Refresh episodes"){store.refresh();true})
                    }
                ){
                    LazyColumn(state=listState,modifier=Modifier.fillMaxSize(),
                        contentPadding=PaddingValues(start=16.dp,end=16.dp,bottom=20.dp),
                        verticalArrangement=Arrangement.spacedBy(7.dp)){
                        if(error.isNotEmpty())item(key="refresh-error"){
                            Text(error,Modifier.padding(horizontal=4.dp,vertical=6.dp),color=MaterialTheme.colorScheme.error)
                        }
                        if(shown.isEmpty()&&!refreshing)item {
                            Text(if(feed==null)"Pull down to refresh." else if(feed.episodes.isEmpty() || (selectedPodcastKey!=null &&
                                statusFilter==0 && !onlyDownloads))"No episodes yet." else "No matching episodes.",
                                Modifier.padding(12.dp),color=MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        items(shown,key={it.id}) { ep ->
                            EpisodeRow(ep,downloadStates[ep.id]?:Store.NONE,selecting=selecting,selected=ep.id in selection,
                                source=if(selectedPodcastKey==null&&activePodcasts.size>1)store.episodeShowName(ep.id) else "",
                                open={if(selecting)toggleSelection(ep.id) else {expansion.begin(ep.id);settlePlayer(true)}},
                                hold={selecting=true;toggleSelection(ep.id)})
                        }
                    }
                }
            }
            }
        }
        if(expanded!=null&&detailTravel>0f){
            val docked=expanded.id==miniEpisode?.id
            val closeTravel=rememberUpdatedState(detailTravel)
            val closeDensity=rememberUpdatedState(density.density)
            val scrollPull=remember(expanded.id,expansion){
                EpisodePullDown(expansion,{closeTravel.value},{closeDensity.value}){open,velocity->
                    openPlayerId=if(open)expansion.episodeId else null
                    scope.launch{expansion.settle(open,velocity)}
                }
            }
            val closeDrag=rememberDraggableState{delta->expansion.drag(delta,detailTravel)}
            val playerSwipe=Modifier.draggable(
                state=closeDrag,orientation=Orientation.Vertical,
                onDragStarted={expansion.begin(expanded.id)},
                onDragStopped={velocity->
                    val open=!PlayerDragRule.shouldCollapse(expansion.fraction,velocity,detailTravel,density.density)
                    openPlayerId=if(open)expansion.episodeId else null
                    expansion.settle(open,-velocity/detailTravel)
                }
            )
            Box(Modifier.fillMaxSize()){
                Surface(
                    modifier=Modifier.fillMaxSize().graphicsLayer{
                        translationY=(1f-expansion.fraction)*detailTravel
                    }.semantics{
                        paneTitle="Episode player"
                        if(commentConverterEpisodeId==null)
                            customActions=listOf(CustomAccessibilityAction("Close episode"){settlePlayer(false);true})
                    },
                    color=MaterialTheme.colorScheme.background
                ){
                    Box(Modifier.fillMaxSize()){
                        key(expanded.id){
                            EpisodeArtworkTheme(expanded,artworkColors){
                                Scaffold(
                                    modifier=Modifier.fillMaxSize().graphicsLayer{
                                        if(docked)alpha=playerDetailAlpha(expansion.fraction)
                                    },
                                    snackbarHost={SnackbarHost(snack)},
                                    contentWindowInsets=WindowInsets.safeDrawing,
                                    containerColor=MaterialTheme.colorScheme.background
                                ){padding->
                                    Detail(Modifier.fillMaxSize().padding(padding),expanded,downloadStates[expanded.id]?:Store.NONE,
                                        expanded.id==nowId,onRemove={confirmDelete=expanded},onSpeed={speedEpisode=expanded},tick=tick,
                                        playerSwipe=playerSwipe,scrollSwipe=Modifier.nestedScroll(scrollPull),
                                        miniProgress=miniProgress,swapUnfoldedPlayer=swapUnfoldedPlayer,onCollapsePlayer={settlePlayer(false)},
                                        commentConverterOpen=commentConverterEpisodeId==expanded.id,
                                        onCommentConverter={opened->commentConverterEpisodeId=if(opened) expanded.id else null})
                                }
                            }
                        }
                        if(docked&&miniPreview) MiniPlayerBar(expanded,miniProgress,Modifier.fillMaxWidth().graphicsLayer{
                            alpha=1f-playerDetailAlpha(expansion.fraction)
                        }.clearAndSetSemantics{},onOpen=null,onToggle=null)
                    }
                }
            }
        }
        }
        if(viewMenu) EpisodeListFilters(statusFilter,onlyDownloads,{viewMenu=false}){status,saved->
            val changed=statusFilter!=status||onlyDownloads!=saved
            savedStatusFilter=status;onlyDownloads=saved;viewMenu=false
            listPrefs.edit().putInt("status_filter",status).putBoolean("downloaded_only",saved).apply()
            if(changed)scope.launch {listState.scrollToItem(0)}
        }
        if(choosingStorage) AlertDialog(
            onDismissRequest={choosingStorage=false},title={Text("Download location")},
            text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text("Current: ${remember(tick){store.downloadFolderLabel()}}")
                Text("Existing downloads stay where they are.")
                if(folderError.isNotEmpty())Text(folderError,color=MaterialTheme.colorScheme.error)
            }},
            confirmButton={TextButton(onClick={chooseFolder()}){Text("Choose folder")}},
            dismissButton={TextButton(onClick={useAppStorage();choosingStorage=false}){Text("Use app storage")}}
        )
        if(editFeed){
            FeedDialog(
                busy=addingFromKeys!=null||addingSubscription,
                error=addError,
                close={editFeed=false},
                loadFeed={input->
                    addError=""
                    addingFromKeys=subscriptions.map { it.key }.toSet()
                    store.addSubscription(input.trim())
                }
            )
        }
        speedEpisode?.let { episode ->
            key(episode.id){
                SpeedControl(store.episodeSpeed(episode.id),{speedEpisode=null}){value->
                    store.setEpisodeSpeed(episode.id,value)
                    speedEpisode=null
                }
            }
        }
        confirmDelete?.let { ep ->
            val isPending=downloadStates[ep.id]==Store.PENDING
            AlertDialog(onDismissRequest={confirmDelete=null}, title={Text(if(isPending)"Cancel download?" else "Remove download?")},
                text={Text("Your listening progress will be kept.")},
                confirmButton={TextButton(onClick={store.removeDownload(ep.id);confirmDelete=null}){Text(if(isPending)"Cancel download" else "Remove")}},
                dismissButton={TextButton(onClick={confirmDelete=null}){Text("Keep it")}})
        }
    }

    @Composable private fun MiniPlayerBar(ep:Feed.Episode,progress:Float?,modifier:Modifier,
        onOpen:(()->Unit)?,onToggle:(()->Unit)?,onDismiss:(()->Unit)?=null){
        Surface(tonalElevation=4.dp,modifier=modifier){
            Column(Modifier.fillMaxWidth().navigationBarsPadding(),horizontalAlignment=Alignment.CenterHorizontally){
                Spacer(Modifier.padding(top=6.dp).size(28.dp,3.dp)
                    .clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha=.45f)))
                Row(Modifier.fillMaxWidth().padding(start=10.dp,end=10.dp,top=3.dp,bottom=8.dp),
                    verticalAlignment=Alignment.CenterVertically){
                    val label=if(onOpen!=null)Modifier.clickable(onClickLabel="Open player",onClick=onOpen) else Modifier
                    Art(ep.artwork,Modifier.size(42.dp).then(label),ep.artworkUrls)
                    Column(Modifier.weight(1f).then(label).padding(horizontal=12.dp,vertical=4.dp)){
                        Text(ep.title,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleSmall)
                    }
                    PlayerRingButton(playing(),progress,{onToggle?.invoke()})
                    IconButton(onClick={onDismiss?.invoke()},enabled=onDismiss!=null||onOpen==null){
                        Icon(painterResource(R.drawable.ic_close_mini_player),contentDescription="Stop playback and close player")
                    }
                }
            }
        }
    }

    @Composable private fun PlayerRingButton(isPlaying:Boolean,progress:Float?,onToggle:()->Unit){
        Box(Modifier.size(48.dp),contentAlignment=Alignment.Center){
            if(progress!=null) CircularProgressIndicator(progress={progress},
                modifier=Modifier.fillMaxSize().clearAndSetSemantics{},strokeWidth=3.dp,
                trackColor=MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha=.20f))
            FilledTonalIconButton(onClick=onToggle,modifier=Modifier.size(40.dp).semantics{
                if(progress!=null)stateDescription="${(progress*100).toInt()}% listened"
            }){
                Icon(painterResource(if(isPlaying)R.drawable.ic_episode_pause else R.drawable.ic_episode_play),
                    contentDescription=if(isPlaying)"Pause" else "Play")
            }
        }
    }

    @Composable private fun miniPlayerProgress(ep:Feed.Episode?,tick:Int):Float? {
        if(ep==null)return null
        val playbackNow=playback
        val duration=metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.takeIf{it>0}
            ?:remember(ep.id,tick){store.duration(ep.id)}.takeIf{it>0}?:ep.durationMs
        if(duration<=0)return null
        val stored=remember(ep.id,tick){store.position(ep.id)}
        fun calculate():Float {
            val tracked=playbackNow?.takeIf{it.position>=0}
            return ListeningProgress.fraction(tracked?.position?:stored,duration,
                if(tracked?.state==PlaybackState.STATE_PLAYING)SystemClock.elapsedRealtime()-tracked.lastPositionUpdateTime else 0,
                tracked?.playbackSpeed?:0f)
        }
        val moving=playbackNow?.state==PlaybackState.STATE_PLAYING
        var live by remember(ep.id,playbackNow,duration,stored){mutableFloatStateOf(calculate())}
        LaunchedEffect(ep.id,playbackNow,duration,moving,stored){
            while(moving){
                delay(750)
                live=calculate()
            }
        }
        return if(moving)live else calculate()
    }

    private fun playerDetailAlpha(fraction:Float):Float=((fraction-.025f)/.205f).coerceIn(0f,1f)

    @Composable private fun SpeedControl(current:Float,onDismiss:()->Unit,save:(Float)->Unit){
        var value by remember { mutableFloatStateOf(current.coerceIn(.75f,2.5f)) }
        val presets=listOf(.75f,1f,1.25f,1.5f,1.75f,2f,2.5f)
        AlertDialog(onDismissRequest=onDismiss,title={Text("Playback speed")},text={
            Column(verticalArrangement=Arrangement.spacedBy(3.dp)) {
                Text(speedLabel(value)+"×",style=MaterialTheme.typography.headlineSmall)
                Slider(value=value,onValueChange={value=it},valueRange=.75f..2.5f,steps=34)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                    Text("0.75×",style=MaterialTheme.typography.labelSmall)
                    Text("2.50×",style=MaterialTheme.typography.labelSmall)
                }
                presets.chunked(3).forEach { group ->
                    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        group.forEach { step->
                            FilterChip(selected=kotlin.math.abs(value-step)<.02f,onClick={value=step},label={Text(speedLabel(step)+"×")})
                        }
                    }
                }
            }
        },confirmButton={TextButton(onClick={save(value)}){Text("Apply")}},
        dismissButton={TextButton(onClick=onDismiss){Text("Cancel")}})
    }

    @Composable private fun EpisodeListFilters(
        status:Int,downloaded:Boolean,onDismiss:()->Unit,
        apply:(Int,Boolean)->Unit
    ){
        var played by rememberSaveable {mutableIntStateOf(status)}
        var saved by rememberSaveable {mutableStateOf(downloaded)}
        ModalBottomSheet(onDismissRequest=onDismiss,sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)){
            Column(Modifier.fillMaxWidth().padding(horizontal=22.dp).padding(bottom=12.dp)){
                Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState())){
                    Text("Filter",style=MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        listOf("All episodes","Unplayed","Played").forEachIndexed { index,title ->
                            FilterChip(EpisodeFilter.normalize(played)==index,{played=index},{Text(title)})
                        }
                    }
                    Row(Modifier.fillMaxWidth().toggleable(value=saved,role=Role.Switch,onValueChange={saved=it})
                        .heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically){
                        Text("Downloaded only",Modifier.weight(1f))
                        Switch(checked=saved,onCheckedChange=null)
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top=8.dp),horizontalArrangement=Arrangement.SpaceBetween){
                    TextButton(onClick={played=0;saved=false}){Text("Reset")}
                    Button(onClick={apply(EpisodeFilter.normalize(played),saved)}){Text("Apply")}
                }
            }
        }
    }

    @Composable private fun Welcome(modifier:Modifier,busy:Boolean,add:()->Unit){
        val operation=rememberBackupOperation()
        val imports=rememberSubscriptionImport(store,operation)
        val enabled=!busy && operation.progress==null
        BackHandler(enabled=operation.progress!=null){}
        Box(modifier.padding(24.dp),contentAlignment=Alignment.Center){
            Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(16.dp),
                modifier=Modifier.widthIn(max=420.dp).verticalScroll(rememberScrollState())){
                Image(painterResource(R.drawable.ic_show),null,Modifier.size(76.dp).clip(RoundedCornerShape(24.dp)))
                Text("Set up Ramble",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.SemiBold)
                Button(onClick=add,enabled=enabled){Text("Add RSS feed")}
                FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp,Alignment.CenterHorizontally)){
                    OutlinedButton(onClick=imports.restore,enabled=enabled){Text("Restore backup")}
                    OutlinedButton(onClick=imports.opml,enabled=enabled){Text("Import OPML")}
                }
                BackupOperationFeedback(operation)
            }
        }
    }

    @Composable private fun FeedDialog(busy:Boolean,error:String,close:()->Unit,loadFeed:(String)->Unit) {
        var url by remember {mutableStateOf("")}
        val clipboard=LocalContext.current.getSystemService(ClipboardManager::class.java)
        AlertDialog(onDismissRequest={if(!busy)close()},title={Text("Add a podcast")},
            text={
                Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
                    OutlinedTextField(value=url,onValueChange={url=it},label={Text("RSS URL")},singleLine=true,
                        keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Uri),
                        enabled=!busy,modifier=Modifier.fillMaxWidth(),
                        trailingIcon={
                            IconButton(enabled=!busy,onClick={
                                val item=clipboard?.primaryClip?.takeIf{it.itemCount>0}?.getItemAt(0)
                                val pasted=item?.text?.toString()?.takeIf{it.isNotBlank()}
                                    ?:item?.uri?.takeIf{it.scheme=="https"||it.scheme=="http"}?.toString()
                                if(!pasted.isNullOrBlank())url=pasted.trim()
                            }){
                                Icon(painterResource(R.drawable.ic_paste_feed),contentDescription="Paste RSS URL")
                            }
                        })
                    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
                    if(error.isNotEmpty())Text(error,color=MaterialTheme.colorScheme.error)
                }
            },confirmButton={TextButton(onClick={loadFeed(url)},enabled=url.isNotBlank()&&!busy){Text("Add")}},
            dismissButton={TextButton(onClick=close,enabled=!busy){Text("Cancel")}}
        )
    }

    @Composable private fun PodcastSelectorArt(artwork:String?,size:androidx.compose.ui.unit.Dp) {
        if(artwork.isNullOrBlank()) {
            Image(painterResource(R.drawable.ic_show),null,Modifier.size(size).clip(RoundedCornerShape(7.dp)))
        } else Art(artwork,Modifier.size(size))
    }

    @Composable private fun Settings(modifier:Modifier,onFeed:()->Unit,onStorage:()->Unit,onDownloads:()->Unit,onBackup:()->Unit,
                                     tick:Int,subscriptions:List<Store.Subscription>) {
        var renameKey by rememberSaveable { mutableStateOf<String?>(null) }
        LazyColumn(modifier,contentPadding=PaddingValues(20.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
            item {
                Section("Podcasts")
                Text("Only active podcasts appear in your episode list and get automatic updates.",
                    style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(subscriptions,key={"subscription:"+it.key}) { subscription ->
                var checked by remember(subscription.key,subscription.active){mutableStateOf(subscription.active)}
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    ListItem(headlineContent={Text(subscription.displayName,maxLines=2,overflow=TextOverflow.Ellipsis)},
                        supportingContent={Text(if(checked)"Active" else "Inactive")},
                        modifier=Modifier.weight(1f).toggleable(value=checked,role=Role.Switch,onValueChange={
                            checked=it
                            store.setSubscriptionActive(subscription.key,it)
                        }),
                        trailingContent={Switch(checked=checked,onCheckedChange=null)})
                    TextButton(onClick={renameKey=subscription.key},
                        modifier=Modifier.semantics { contentDescription="Rename "+subscription.displayName }){Text("Rename")}
                }
            }
            item {
                TextButton(onClick=onFeed){Text("Add RSS feed")}
            }
            item{
                Section("Downloads")
                ListItem(headlineContent={Text("Download manager")},
                    modifier=Modifier.clickable(role=Role.Button,onClick=onDownloads))
                ListItem(headlineContent={Text("Download location")},
                    supportingContent={Text(remember(tick){store.downloadFolderLabel()})},
                    trailingContent={TextButton(onClick=onStorage){Text("Change")}})
                if(folderError.isNotBlank())Text(folderError,color=MaterialTheme.colorScheme.error)
                Setting("Check for new episodes",remember(tick){store.autoScan()},store::setAutoScan)
                Setting("Download new episodes",remember(tick){store.autoDownload()},store::setAutoDownload)
                Setting("Download when I play",remember(tick){store.downloadOnPlay()},store::setDownloadOnPlay)
                Setting("Wi-Fi only",remember(tick){store.wifiOnly()},store::setWifiOnly)
                Setting("Remove finished downloads",remember(tick){store.autoDelete()},store::setAutoDelete)
                Section("Playback")
                Setting("Play next episode",remember(tick){store.autoPlayNext()},store::setAutoPlayNext,
                    description="Only if the next episode is from the same podcast")
                Section("Appearance")
                Setting("Episode artwork colors",remember(tick){store.episodeArtworkColors()},store::setEpisodeArtworkColors)
                Setting("Swap unfolded player sides",remember(tick){store.swapUnfoldedPlayer()},store::setSwapUnfoldedPlayer)
                Setting("Open player on launch",remember(tick){store.openPlayerOnLaunch()},store::setOpenPlayerOnLaunch,
                    description="Fresh launches only, including paused episodes")
                Section("Data")
                ListItem(headlineContent={Text("Backup and import")},
                    modifier=Modifier.clickable(role=Role.Button,onClick=onBackup))
                Text("${stringResource(R.string.app_name)} ${BuildConfig.VERSION_NAME}",Modifier.padding(top=20.dp),style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        subscriptions.firstOrNull { it.key==renameKey }?.let { subscription ->
            var name by remember(subscription.key,subscription.displayName){mutableStateOf(subscription.displayName)}
            AlertDialog(onDismissRequest={renameKey=null},title={Text("Rename podcast")},text={
                OutlinedTextField(name,{name=it.take(100)},label={Text("Display name")},singleLine=true)
            },confirmButton={TextButton(onClick={
                store.renameSubscription(subscription.key,name.trim());renameKey=null
            },enabled=name.isNotBlank()){Text("Save")}},
                dismissButton={TextButton(onClick={
                    store.renameSubscription(subscription.key,"");renameKey=null
                }){Text("Use original name")}})
        }
    }

    @Composable private fun Setting(title:String,checked:Boolean,toggle:(Boolean)->Unit,description:String?=null) {
        var value by remember(checked){mutableStateOf(checked)}
        ListItem(headlineContent={Text(title)},
            supportingContent=if(description==null)null else { { Text(description) } },
            modifier=Modifier.toggleable(value=value,role=Role.Switch,onValueChange={value=it;toggle(it)}),
            trailingContent={ Switch(checked=value,onCheckedChange=null) })
    }

    @Composable private fun Section(label:String){Text(label,Modifier.padding(top=16.dp,bottom=4.dp),
        color=MaterialTheme.colorScheme.primary,fontWeight=FontWeight.SemiBold)}

    @Composable private fun EpisodeRow(ep:Feed.Episode,status:Int,selecting:Boolean,selected:Boolean,source:String,open:()->Unit,hold:()->Unit){
        val progress=store.position(ep.id)
        val played=store.listened(ep.id)
        val duration=store.duration(ep.id).takeIf{it>0}?:ep.durationMs
        Card(modifier=Modifier.combinedClickable(onClick=open,onLongClick=hold,onLongClickLabel="Select episode"),
            colors=CardDefaults.cardColors(containerColor=if(selected)MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)) {
            Column {
                Row(Modifier.fillMaxWidth().padding(10.dp),verticalAlignment=Alignment.CenterVertically){
                    Art(ep.artwork,Modifier.size(52.dp),ep.artworkUrls)
                    Column(Modifier.weight(1f).padding(horizontal=11.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){
                        Text(ep.title,maxLines=2,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.SemiBold,
                            style=MaterialTheme.typography.titleSmall)
                        if(source.isNotBlank())Text(source,style=MaterialTheme.typography.bodySmall,
                            color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
                        EpisodeMeta(ep,status,played,progress,duration)
                    }
                    if(selecting)Checkbox(checked=selected,onCheckedChange={open()})
                }
                if(progress>0&&duration>0&&!played)LinearProgressIndicator(progress={(progress.toFloat()/duration).coerceIn(0f,1f)},
                    modifier=Modifier.fillMaxWidth().height(2.dp))
            }
        }
    }

    @Composable private fun EpisodeMeta(ep:Feed.Episode,status:Int,played:Boolean,progress:Long,length:Long,showStatus:Boolean=true){
        val context=LocalContext.current
        val bytes=if(status==Store.DOWNLOADED)store.localBytes(ep.id).takeIf{it>=0}?:ep.lengthBytes else ep.lengthBytes
        val labels=buildList {
            if(length>0)add(if(progress>0&&!played) "${clock(progress)} / ${clock(length)}" else clock(length))
            else if(progress>0&&!played)add(clock(progress))
            if(bytes>=0)add(Formatter.formatShortFileSize(context,bytes))
            if(showStatus){
                if(played)add("Played")
                when(status){Store.DOWNLOADED->add("Downloaded");Store.PENDING->add("Downloading");Store.FAILED->add("Download failed")}
            }
        }
        if(labels.isNotEmpty())Text(labels.joinToString(" · "),style=MaterialTheme.typography.bodySmall,
            color=MaterialTheme.colorScheme.onSurfaceVariant)
    }

    @Composable private fun Detail(
        modifier:Modifier,ep:Feed.Episode,status:Int,isCurrent:Boolean,onRemove:()->Unit,onSpeed:()->Unit,tick:Int,
        playerSwipe:Modifier,scrollSwipe:Modifier,miniProgress:Float?,swapUnfoldedPlayer:Boolean,onCollapsePlayer:()->Unit,
        commentConverterOpen:Boolean,onCommentConverter:(Boolean)->Unit
    ){
        val playingNow=isCurrent&&playing()
        val selectedSpeed=remember(tick,ep.id){store.episodeSpeed(ep.id)}
        val knownProgress=remember(tick,ep.id){store.position(ep.id)}
        val duration=(if(isCurrent)metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) else null)?.takeIf{it>0}
            ?:store.duration(ep.id).takeIf{it>0}?:ep.durationMs
        var position by remember(ep.id){mutableLongStateOf(knownProgress)}
        var dragging by remember(ep.id){mutableStateOf(false)}
        var drag by remember(ep.id){mutableFloatStateOf(0f)}
        val state=playback
        LaunchedEffect(ep.id,state,knownProgress,isCurrent){
            do {
                position=if(isCurrent && state!=null && state.position>=0) state.position +
                    (if(state.state==PlaybackState.STATE_PLAYING) ((SystemClock.elapsedRealtime()-state.lastPositionUpdateTime)*state.playbackSpeed).toLong() else 0)
                    else knownProgress
                if(!playingNow)break
                delay(500)
            } while(true)
        }
        var chapterError by remember(ep.id){mutableStateOf(false)}
        var chapterLoading by remember(ep.id){mutableStateOf(true)}
        var usingImportedChapters by remember(ep.id){mutableStateOf(false)}
        var savedImportUnavailable by remember(ep.id){mutableStateOf(false)}
        var chapters by remember(ep.id){mutableStateOf(emptyList<Feed.Chapter>())}
        LaunchedEffect(ep.id,ep.chapters,chapterImportRevision){
            chapterError=false
            savedImportUnavailable=false
            val local=try {
                withContext(Dispatchers.IO){store.importedChapters(ep.id)}
            } catch(e:CancellationException) {
                throw e
            } catch(_:Exception) {
                savedImportUnavailable=true
                null
            }
            usingImportedChapters=local!=null
            if(local!=null){
                chapters=local
                chapterLoading=false
            }else{
                chapters=ep.embeddedChapters
                chapterLoading=ep.chapters.isNotEmpty()||chapters.isEmpty()
                if(chapterLoading)try {
                    chapters=withContext(Dispatchers.IO){store.chapters(ep)}
                } catch(e:CancellationException) {
                    throw e
                } catch(_:Exception) {
                    chapterError=ep.chapters.isNotEmpty() && chapters.isEmpty()
                } finally {
                    chapterLoading=false
                }
            }
        }
        val showCurrentChapter=isCurrent&&when(state?.state){
            PlaybackState.STATE_PLAYING,PlaybackState.STATE_PAUSED,PlaybackState.STATE_BUFFERING->true
            else->false
        }
        val currentChapter by remember(ep.id,showCurrentChapter,duration){
            derivedStateOf(structuralEqualityPolicy()){
                if(showCurrentChapter&&(duration<=0||position<duration))
                    ChapterTimeline.currentIndex(chapters,position) else -1
            }
        }
        val chapterMarkers=remember(chapters,duration){ChapterTimeline.markerFractions(chapters,duration)}
        val currentChapterTitle=remember(chapters,currentChapter){ChapterTimeline.playerTitle(chapters,currentChapter)}
        var artworkOpen by rememberSaveable(ep.id){mutableStateOf(false)}
        val artClick=Modifier.clickable(role=Role.Button,onClickLabel="Open artwork"){artworkOpen=true}
        val color=MaterialTheme.colorScheme.primary
        val description=remember(ep.description,color){notesWithLinks(ep.description,color)}
        if(artworkOpen) ArtworkViewer(ep.artwork,ep.artworkUrls){artworkOpen=false}
        val pub=remember(ep.date){Store.timestamp(ep.date).takeIf{it!=Long.MIN_VALUE}?.let{DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it))}}
        val detailsPager=rememberPagerState{2}
        val detailsState=rememberSaveable(saver=AnchoredDraggableState.Saver<DetailsAnchor>()){
            AnchoredDraggableState(DetailsAnchor.PEEK)
        }
        val detailScope=rememberCoroutineScope()
        val warning=remember(tick,status){
            if(status==Store.FAILED)store.downloadIssue(ep.id) else store.downloadWarning(ep.id)
        }
        val panelOpen=detailsState.currentValue==DetailsAnchor.OPEN||detailsState.targetValue==DetailsAnchor.OPEN
        fun openTab(index:Int){
            detailScope.launch{detailsState.animateTo(DetailsAnchor.OPEN)}
            detailScope.launch{detailsPager.animateScrollToPage(index)}
        }
        fun closePanel(){
            detailScope.launch{detailsState.animateTo(DetailsAnchor.PEEK)}
        }
        val notesScroll=listOf(rememberLazyListState(),rememberLazyListState())
        if(commentConverterOpen){
            CommentChaptersScreen(
                modifier=modifier,
                episodeTitle=ep.title,
                onImport={json->
                    withContext(Dispatchers.IO){store.importCommentChapters(ep.id,json)}
                    notesScroll[1].requestScrollToItem(0)
                },
                close={onCommentConverter(false)}
            )
            return
        }
        val notesDensity=LocalDensity.current.density
        val notesBody:@Composable ColumnScope.(Boolean,Boolean,(Int)->Unit)->Unit={enabled,sliding,selectTab->
            SecondaryTabRow(selectedTabIndex=detailsPager.currentPage,containerColor=Color.Transparent){
                Tab(selected=detailsPager.currentPage==0,onClick={selectTab(0)},text={Text("Description")})
                Tab(selected=detailsPager.currentPage==1,onClick={selectTab(1)},text={Text("Chapters")})
            }
            HorizontalPager(state=detailsPager,userScrollEnabled=enabled,
                modifier=Modifier.fillMaxWidth().weight(1f)
                    .then(if(enabled)Modifier else Modifier.clearAndSetSemantics{})){page->
                val scroll=notesScroll[page]
                LazyColumn(state=scroll,modifier=Modifier.fillMaxSize().then(if(sliding) Modifier
                    .pullDownFromNotesTop(detailsState,scroll,notesDensity){close->
                        detailScope.launch{detailsState.animateTo(if(close)DetailsAnchor.PEEK else DetailsAnchor.OPEN)}
                    } else Modifier),
                    contentPadding=PaddingValues(start=20.dp,end=20.dp,top=16.dp,bottom=24.dp)){
                    if(page==0){
                        item {
                            Text(ep.title,style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.SemiBold)
                            if(pub!=null){
                                Text(pub,Modifier.padding(top=4.dp),style=MaterialTheme.typography.bodyMedium,
                                    color=MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Spacer(Modifier.height(16.dp))
                            Text(if(description.isBlank())AnnotatedString("No show notes.") else description,
                                style=MaterialTheme.typography.bodyLarge.copy(lineHeight=25.sp))
                        }
                    }else{
                        if(chapterLoading||chapterError||chapters.isEmpty())item{
                            Text(if(chapterLoading)"Loading chapters…" else if(chapterError)"Couldn’t load chapters." else "No chapters.",
                                color=if(chapterError)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        itemsIndexed(chapters){index,chapter ->
                            val current=index==currentChapter
                            val chapterColors=MaterialTheme.colorScheme
                            ListItem(
                                headlineContent={Text(chapter.title,fontWeight=if(current)FontWeight.SemiBold else FontWeight.Normal)},
                                leadingContent={Text(clock(chapter.startMs),color=if(current)chapterColors.onSecondaryContainer else chapterColors.primary)},
                                trailingContent=if(current) { {
                                    Icon(painterResource(R.drawable.ic_episode_play),null,Modifier.size(18.dp),
                                        tint=chapterColors.onSecondaryContainer)
                                } } else null,
                                colors=ListItemDefaults.colors(
                                    containerColor=if(current)chapterColors.secondaryContainer else Color.Transparent,
                                    headlineColor=if(current)chapterColors.onSecondaryContainer else chapterColors.onSurface
                                ),
                                modifier=Modifier.clip(RoundedCornerShape(12.dp))
                                    .clickable(enabled=controller!=null){jump(ep,chapter.startMs,isCurrent)}
                                    .then(if(current)Modifier.semantics{stateDescription="Current chapter"} else Modifier)
                            )
                        }
                        item {
                            Column(Modifier.fillMaxWidth().padding(top=12.dp),
                                verticalArrangement=Arrangement.spacedBy(4.dp)){
                                if(usingImportedChapters||savedImportUnavailable)
                                    Text(if(savedImportUnavailable)"Couldn’t read imported chapters." else "Imported chapters",
                                        style=MaterialTheme.typography.labelMedium,
                                        color=if(savedImportUnavailable)MaterialTheme.colorScheme.error
                                            else MaterialTheme.colorScheme.onSurfaceVariant)
                                OutlinedButton(onClick={chooseChapters(ep.id)},
                                    enabled=enabled&&!chapterEditRunning){
                                    Text("Import JSON file")
                                }
                                OutlinedButton(onClick={onCommentConverter(true)},
                                    enabled=enabled&&!chapterEditRunning){
                                    Text("Import from YouTube")
                                }
                                if(usingImportedChapters||savedImportUnavailable)
                                    TextButton(enabled=enabled&&!chapterEditRunning,onClick={
                                        editChapterImport("Couldn’t remove the imported chapters."){
                                            store.removeChapterImport(ep.id)
                                        }
                                    }){Text("Use episode chapters")}
                            }
                        }
                    }
                }
            }
        }
        val controls:@Composable (Boolean)->Unit={compact->
            PlayerPanel(Modifier.fillMaxWidth(),ep,isCurrent,position,duration,dragging,drag,playingNow,selectedSpeed,chapterMarkers,
                onDrag={dragging=true;drag=it},
                onSeek={jump(ep,(drag*duration).toLong(),isCurrent);dragging=false},compact=compact)
        }
        var compactNotesOpen by rememberSaveable(ep.id){mutableStateOf(false)}
        BoxWithConstraints(modifier.clipToBounds()){
            if(PlayerWindowLayout.useCompactPlayer(maxWidth.value,maxHeight.value)){
                BackHandler(compactNotesOpen){compactNotesOpen=false}
                if(compactNotesOpen){
                    Column(Modifier.fillMaxSize().semantics{paneTitle="Episode details"}){
                        Row(Modifier.fillMaxWidth().padding(horizontal=6.dp),
                            verticalAlignment=Alignment.CenterVertically){
                            SettingsBackButton(onClick={compactNotesOpen=false})
                            Text(ep.title,Modifier.weight(1f).padding(horizontal=6.dp),
                                style=MaterialTheme.typography.titleSmall,maxLines=2,overflow=TextOverflow.Ellipsis)
                            PlayerRingButton(playingNow,if(isCurrent)miniProgress else null,
                                {if(isCurrent)toggle() else play(ep)})
                        }
                        notesBody(true,false){page->detailScope.launch{detailsPager.animateScrollToPage(page)}}
                    }
                }else{
                    Column(Modifier.fillMaxSize()){
                        Row(Modifier.fillMaxWidth().padding(horizontal=6.dp),
                            horizontalArrangement=Arrangement.SpaceBetween){
                            CollapsePlayerButton(onCollapsePlayer,Modifier.then(playerSwipe))
                            PlayerTopActions(ep,status,selectedSpeed,onSpeed,onRemove)
                        }
                        Column(Modifier.weight(1f).fillMaxWidth().then(scrollSwipe)
                            .verticalScroll(rememberScrollState()).padding(horizontal=14.dp,vertical=4.dp),
                            verticalArrangement=Arrangement.Center){
                            Row(Modifier.fillMaxWidth(),
                                horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically){
                                Art(ep.artwork,Modifier.size(50.dp).then(artClick),ep.artworkUrls)
                                Column(Modifier.weight(1f)){
                                    if(currentChapterTitle.isNotBlank()){
                                        Text(currentChapterTitle,color=MaterialTheme.colorScheme.primary,
                                            style=MaterialTheme.typography.labelMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
                                    }
                                    Text(ep.title,style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.SemiBold,
                                        maxLines=2,overflow=TextOverflow.Ellipsis)
                                }
                            }
                            controls(true)
                            if(warning.isNotBlank())Text(warning,style=MaterialTheme.typography.bodySmall,
                                color=MaterialTheme.colorScheme.error,maxLines=2,overflow=TextOverflow.Ellipsis)
                        }
                        HorizontalDivider()
                        Row(Modifier.fillMaxWidth().padding(horizontal=10.dp)){
                            listOf("Description","Chapters").forEachIndexed{page,label->
                                TextButton(modifier=Modifier.weight(1f).heightIn(min=48.dp),onClick={
                                    detailsPager.requestScrollToPage(page)
                                    compactNotesOpen=true
                                }){Text(label,maxLines=1,overflow=TextOverflow.Ellipsis)}
                            }
                        }
                    }
                }
                return@BoxWithConstraints
            }
            if(PlayerWindowLayout.useDualPane(maxWidth.value,maxHeight.value)){
                val playerPane:@Composable RowScope.()->Unit={
                    Box(Modifier.weight(1f).fillMaxHeight()){
                        FullEpisodePlayer(Modifier.fillMaxSize().padding(top=48.dp),playerSwipe,scrollSwipe,
                            ep,status,duration,warning,currentChapterTitle,artClick,forceStacked=true,controls={controls(false)})
                        CollapsePlayerButton(onCollapsePlayer,Modifier.align(Alignment.TopStart)
                            .padding(start=6.dp).then(playerSwipe))
                        PlayerTopActions(ep,status,selectedSpeed,onSpeed,onRemove,
                            Modifier.align(Alignment.TopEnd).padding(end=6.dp))
                    }
                }
                val notesPane:@Composable RowScope.()->Unit={
                    Surface(Modifier.weight(1f).fillMaxHeight().padding(top=8.dp,bottom=8.dp,
                        start=if(swapUnfoldedPlayer)12.dp else 0.dp,end=if(swapUnfoldedPlayer)0.dp else 12.dp)
                        .semantics{paneTitle="Episode details"},
                        shape=RoundedCornerShape(24.dp),color=MaterialTheme.colorScheme.surfaceContainer){
                        Column(Modifier.fillMaxSize()){
                            notesBody(true,false){page->detailScope.launch{detailsPager.animateScrollToPage(page)}}
                        }
                    }
                }
                Row(Modifier.fillMaxSize(),horizontalArrangement=Arrangement.spacedBy(12.dp)){
                    if(swapUnfoldedPlayer){
                        notesPane()
                        playerPane()
                    }else{
                        playerPane()
                        notesPane()
                    }
                }
                return@BoxWithConstraints
            }
            BackHandler(panelOpen){closePanel()}
            val screenHeight=maxHeight
            val peek=minOf(78.dp,screenHeight*.5f)
            val handleHeight=30.dp
            val compactPlayerHeight=minOf(62.dp,(screenHeight-peek-1.dp).coerceAtLeast(0.dp))
            val density=LocalDensity.current
            val openPx=with(density){compactPlayerHeight.toPx()}
            val peekPx=with(density){(screenHeight-peek).toPx()}
            val compactEdge=with(density){(compactPlayerHeight+34.dp).toPx()}
            val anchors=remember(openPx,peekPx){
                DraggableAnchors{
                    DetailsAnchor.OPEN at openPx
                    DetailsAnchor.PEEK at peekPx
                }
            }
            SideEffect{detailsState.updateAnchors(anchors,detailsState.targetValue)}
            val showCompact by remember(detailsState,compactEdge){derivedStateOf{
                detailsState.offset.isFinite()&&detailsState.offset<=compactEdge
            }}
            Box(Modifier.fillMaxSize().padding(bottom=peek)){
                val mainModifier=Modifier.fillMaxSize()
                    .padding(top=48.dp)
                    .then(if(showCompact)Modifier.clearAndSetSemantics{} else Modifier)
                FullEpisodePlayer(mainModifier,if(panelOpen)Modifier else playerSwipe,
                    if(panelOpen)Modifier else scrollSwipe,ep,status,duration,warning,currentChapterTitle,artClick,controls={controls(false)})
                if(showCompact){
                    CompactEpisodeHeader(ep,playingNow,if(isCurrent)miniProgress else null,
                        onToggle={if(isCurrent)toggle() else play(ep)},onCollapse={closePanel()},onCollapsePlayer=onCollapsePlayer)
                }else{
                    CollapsePlayerButton(onCollapsePlayer,Modifier.align(Alignment.TopStart)
                        .padding(start=6.dp).then(if(panelOpen)Modifier else playerSwipe))
                    PlayerTopActions(ep,status,selectedSpeed,onSpeed,onRemove,Modifier.align(Alignment.TopEnd).padding(end=6.dp))
                }
            }
            Surface(
                modifier=Modifier.fillMaxWidth().height(screenHeight-compactPlayerHeight).offset{
                    val initial=if(detailsState.currentValue==DetailsAnchor.OPEN)openPx else peekPx
                    IntOffset(0,(detailsState.offset.takeIf{it.isFinite()}?:initial).coerceIn(openPx,peekPx).roundToInt())
                },
                shape=RoundedCornerShape(topStart=24.dp,topEnd=24.dp),
                color=MaterialTheme.colorScheme.surfaceContainer,shadowElevation=6.dp
            ){
                Column(Modifier.fillMaxSize()){
                    Box(Modifier.fillMaxWidth().height(handleHeight)
                        .anchoredDraggable(detailsState,Orientation.Vertical)
                        .clickable(role=Role.Button,onClickLabel=if(panelOpen)"Collapse details" else "Expand details"){
                            if(panelOpen)closePanel() else openTab(detailsPager.currentPage)
                        }.semantics{contentDescription=if(panelOpen)"Collapse details" else "Expand details"},
                        contentAlignment=Alignment.Center){
                        Spacer(Modifier.size(34.dp,4.dp).clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha=.65f)))
                    }
                    notesBody(panelOpen,true,::openTab)
                }
            }
        }
    }

    private enum class DetailsAnchor { PEEK, OPEN }

    private fun Modifier.pullDownFromNotesTop(
        panel:AnchoredDraggableState<DetailsAnchor>,scroll:androidx.compose.foundation.lazy.LazyListState,
        density:Float,onFinish:(Boolean)->Unit
    ):Modifier=pointerInput(panel,scroll,density){
        awaitEachGesture {
            val down=awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial)
            // Snapshot at touch-down. Hitting the top during an existing scroll never transfers it.
            val open=panel.currentValue==DetailsAnchor.OPEN&&panel.targetValue==DetailsAnchor.OPEN
            if(!NotesPullRule.canStart(scroll.firstVisibleItemIndex,scroll.firstVisibleItemScrollOffset,open))return@awaitEachGesture
            val slop=viewConfiguration.touchSlop
            var total=Offset.Zero
            var claimed=false
            var released=false
            try {
                while(true){
                    val event=awaitPointerEvent(PointerEventPass.Initial)
                    val change=event.changes.firstOrNull{it.id==down.id}?:break
                    if(event.changes.count{it.pressed}>1)break
                    if(!change.pressed){
                        if(claimed){change.consume();released=true}
                        break
                    }
                    val movement=change.positionChangeIgnoreConsumed()
                    total+=movement
                    if(!claimed){
                        when(NotesPullRule.classify(total.x,total.y,slop)){
                            NotesPullRule.WAIT->continue
                            NotesPullRule.SCROLL->break
                            else->{
                                claimed=true
                                panel.dispatchRawDelta((total.y-slop).coerceAtLeast(0f))
                            }
                        }
                    }else{
                        panel.dispatchRawDelta(movement.y)
                    }
                    change.consume()
                }
            }finally{
                if(claimed)onFinish(released&&NotesPullRule.shouldClose(total.y,density))
            }
        }
    }

    @Composable private fun FullEpisodePlayer(
        modifier:Modifier,swipe:Modifier,scrollSwipe:Modifier,ep:Feed.Episode,status:Int,duration:Long,warning:String,
        chapterTitle:String,artClick:Modifier,forceStacked:Boolean=false,controls:@Composable ()->Unit
    ){
        BoxWithConstraints(modifier){
            val sideBySide=!forceStacked&&maxWidth>maxHeight&&maxWidth>=480.dp
            val compact=maxHeight<355.dp
            val details:@Composable ()->Unit={
                Column(Modifier.fillMaxWidth().widthIn(max=530.dp),
                    horizontalAlignment=Alignment.CenterHorizontally){
                    if(chapterTitle.isNotBlank()){
                        Surface(
                            modifier=Modifier.widthIn(max=320.dp).clearAndSetSemantics{
                                contentDescription="Current chapter: $chapterTitle"
                            },
                            shape=RoundedCornerShape(8.dp),
                            color=MaterialTheme.colorScheme.secondaryContainer,
                            contentColor=MaterialTheme.colorScheme.onSecondaryContainer
                        ){
                            Text(chapterTitle,Modifier.padding(horizontal=12.dp,vertical=4.dp),
                                style=MaterialTheme.typography.labelMedium,fontWeight=FontWeight.Medium,
                                textAlign=TextAlign.Center,maxLines=2,overflow=TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.height(if(compact)7.dp else 12.dp))
                    }
                    Text(ep.title,style=if(compact)MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                        fontWeight=FontWeight.SemiBold,textAlign=TextAlign.Center,maxLines=2,overflow=TextOverflow.Ellipsis)
                    if(!compact&&status!=Store.NONE){
                        Spacer(Modifier.height(5.dp))
                        EpisodeMeta(ep,status,played=false,progress=0,length=duration,showStatus=false)
                    }
                    controls()
                    if(warning.isNotBlank())Text(warning,style=MaterialTheme.typography.bodySmall,
                        color=MaterialTheme.colorScheme.error,maxLines=2,overflow=TextOverflow.Ellipsis)
                }
            }
            if(sideBySide){
                Row(Modifier.fillMaxSize().padding(horizontal=20.dp,vertical=8.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(24.dp)){
                    PlayerCover(ep,Modifier.weight(1f).fillMaxHeight().then(swipe),artClick)
                    Box(Modifier.weight(1.12f).fillMaxHeight().verticalScroll(rememberScrollState()),
                        contentAlignment=Alignment.Center){details()}
                }
            }else if(compact){
                Column(Modifier.fillMaxSize().then(scrollSwipe).verticalScroll(rememberScrollState()).padding(horizontal=18.dp,vertical=6.dp),
                    horizontalAlignment=Alignment.CenterHorizontally){
                    PlayerCover(ep,Modifier.fillMaxWidth().height(104.dp),artClick)
                    Spacer(Modifier.height(6.dp))
                    details()
                }
            }else{
                Column(Modifier.fillMaxSize().then(swipe).padding(horizontal=18.dp,vertical=8.dp),
                    horizontalAlignment=Alignment.CenterHorizontally){
                    PlayerCover(ep,Modifier.fillMaxWidth().weight(1f),artClick)
                    Spacer(Modifier.height(14.dp))
                    details()
                }
            }
        }
    }

    @Composable private fun PlayerCover(ep:Feed.Episode,modifier:Modifier,artClick:Modifier){
        BoxWithConstraints(modifier,contentAlignment=Alignment.Center){
            val size=minOf(maxWidth,maxHeight,480.dp)
            if(size>0.dp) Art(ep.artwork,Modifier.size(size).then(artClick),ep.artworkUrls)
        }
    }

    @Composable private fun CompactEpisodeHeader(
        ep:Feed.Episode,playingNow:Boolean,progress:Float?,onToggle:()->Unit,
        onCollapse:()->Unit,onCollapsePlayer:()->Unit
    ){
        Surface(Modifier.fillMaxWidth().height(62.dp),color=MaterialTheme.colorScheme.background){
            Row(Modifier.fillMaxSize().padding(start=6.dp,end=12.dp),
                horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically){
                CollapsePlayerButton(onCollapsePlayer)
                Row(Modifier.weight(1f).clickable(onClickLabel="Collapse details",onClick=onCollapse),
                    horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically){
                    Art(ep.artwork,Modifier.size(42.dp),ep.artworkUrls)
                    Text(ep.title,Modifier.weight(1f),style=MaterialTheme.typography.titleSmall,
                        maxLines=2,overflow=TextOverflow.Ellipsis)
                }
                PlayerRingButton(playingNow,progress,onToggle)
            }
        }
    }

    @Composable private fun CollapsePlayerButton(onCollapse:()->Unit,modifier:Modifier=Modifier){
        IconButton(onClick=onCollapse,modifier=modifier.size(48.dp)){
            Icon(painterResource(R.drawable.ic_player_collapse),contentDescription="Collapse player")
        }
    }

    @Composable private fun EpisodeArtworkTheme(ep:Feed.Episode,enabled:Boolean,content:@Composable ()->Unit){
        val showScheme=MaterialTheme.colorScheme
        val dark=isSystemInDarkTheme()
        val candidates=remember(ep.artwork,ep.artworkUrls,enabled){
            if(enabled)(listOf(ep.artwork)+ep.artworkUrls).filter{it.isNotBlank()}.distinct() else emptyList()
        }
        val hue by produceState<Float?>(null,candidates){
            value=null
            if(candidates.isNotEmpty())value=withContext(Dispatchers.IO){
                // Stop at the first drawable cover, as the artwork viewer does. A grayscale
                // cover intentionally leaves the existing show palette in place.
                for(url in candidates){
                    val file=store.artFile(url)?:continue
                    val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
                    BitmapFactory.decodeFile(file.path,bounds)
                    if(bounds.outWidth<=0||bounds.outHeight<=0)continue
                    var sample=1
                    val largest=maxOf(bounds.outWidth,bounds.outHeight)
                    while(largest/sample>160)sample*=2
                    val source=BitmapFactory.decodeFile(file.path,BitmapFactory.Options().apply{inSampleSize=sample})?:continue
                    val scaled=Bitmap.createScaledBitmap(source,32,32,true)
                    try {
                        val pixels=IntArray(32*32)
                        scaled.getPixels(pixels,0,32,0,0,32,32)
                        return@withContext ArtworkHue.choose(pixels)
                    }finally{
                        if(scaled!==source)scaled.recycle()
                        source.recycle()
                    }
                }
                null
            }
        }
        val targetPrimary=hue?.let{Color.hsv(it,if(dark).39f else .78f,if(dark).98f else .45f)}
            ?:showScheme.primary
        val targetBackground=hue?.let{Color.hsv(it,if(dark).42f else .065f,if(dark).13f else .985f)}
            ?:showScheme.background
        val primary by animateColorAsState(targetPrimary,tween(220),label="episode accent")
        val background by animateColorAsState(targetBackground,tween(220),label="episode background")
        val tint by animateColorAsState(hue?.let{Color.hsv(it,if(dark).49f else .18f,if(dark).32f else .94f)}
            ?:showScheme.secondaryContainer,tween(220),label="episode control tint")
        val sheet by animateColorAsState(
            if(hue==null)showScheme.surfaceContainer else lerp(targetBackground,targetPrimary,if(dark).10f else .075f),
            tween(220),label="episode details background")
        val scheme=if(!enabled||hue==null)showScheme else showScheme.copy(
            primary=primary,background=background,surface=background,
            secondaryContainer=tint,surfaceVariant=tint,
            surfaceContainer=sheet,surfaceTint=primary
        )
        MaterialTheme(colorScheme=scheme,typography=MaterialTheme.typography,shapes=MaterialTheme.shapes,content=content)
    }

    @Composable private fun PlayerPanel(modifier:Modifier,ep:Feed.Episode,isCurrent:Boolean,position:Long,duration:Long,
        dragging:Boolean,drag:Float,playingNow:Boolean,selectedSpeed:Float,chapterMarkers:List<Float>,
        onDrag:(Float)->Unit,onSeek:()->Unit,compact:Boolean) {
        val actualSpeed=playback?.takeIf{isCurrent&&it.state==PlaybackState.STATE_PLAYING}
            ?.playbackSpeed?.takeIf{it.isFinite()&&it>0f}?:selectedSpeed
        Column(modifier,horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(if(compact)0.dp else 4.dp)) {
            if(duration>0){
                val enabled=controller!=null
                Slider(value=if(dragging)drag else (position.toFloat()/duration).coerceIn(0f,1f),
                    onValueChange=onDrag,onValueChangeFinished=onSeek,enabled=enabled,modifier=Modifier.fillMaxWidth(),
                    track={sliderState->ChapterSeekTrack(sliderState,chapterMarkers,enabled)})
                Row(Modifier.fillMaxWidth().padding(horizontal=5.dp),horizontalArrangement=Arrangement.SpaceBetween){
                    val here=if(dragging)(drag*duration).toLong() else position.coerceIn(0,duration)
                    Text(clock(here),style=MaterialTheme.typography.labelMedium)
                    Text("−"+clock(ListeningProgress.remainingAtSpeed(duration,here,actualSpeed)),
                        style=MaterialTheme.typography.labelMedium)
                }
            }
            Row(Modifier.fillMaxWidth().padding(top=if(compact)2.dp else 5.dp),horizontalArrangement=Arrangement.SpaceEvenly,
                verticalAlignment=Alignment.CenterVertically){
                TextButton(onClick={controller?.transportControls?.rewind()},enabled=isCurrent){
                    Icon(painterResource(android.R.drawable.ic_media_rew),null,Modifier.size(20.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("−15s")
                }
                FilledIconButton(onClick={if(isCurrent)toggle() else play(ep)},enabled=controller!=null,modifier=Modifier.size(if(compact)54.dp else 68.dp)){
                    Icon(painterResource(if(playingNow)R.drawable.ic_episode_pause else R.drawable.ic_episode_play),
                        contentDescription=if(playingNow)"Pause" else "Play",modifier=Modifier.size(30.dp))
                }
                TextButton(onClick={controller?.transportControls?.fastForward()},enabled=isCurrent){
                    Text("+30s")
                    Spacer(Modifier.width(5.dp))
                    Icon(painterResource(android.R.drawable.ic_media_ff),null,Modifier.size(20.dp))
                }
            }
        }
    }

    @Composable private fun ChapterSeekTrack(state:SliderState,chapters:List<Float>,enabled:Boolean){
        val colors=MaterialTheme.colorScheme
        val pastMark=if(enabled)colors.onPrimary.copy(alpha=.78f) else colors.onSurface.copy(alpha=.34f)
        val upcomingMark=if(enabled)colors.onSurfaceVariant.copy(alpha=.82f) else pastMark
        val markerLayer=if(chapters.isEmpty())Modifier else Modifier.drawWithCache {
            val stroke=1.4.dp.toPx()
            val spacing=4.dp.toPx()
            val endpointMargin=2.dp.toPx()
            val y=size.height/2
            val halfTick=size.height*.25f
            val rtl=layoutDirection==LayoutDirection.Rtl
            var previous=-spacing
            val marks=chapters.mapNotNull{fraction->
                val offset=fraction*size.width
                if(offset<endpointMargin||offset>size.width-endpointMargin||offset-previous<spacing)null
                else {
                    previous=offset
                    fraction to if(rtl)size.width-offset else offset
                }
            }
            onDrawWithContent {
                drawContent()
                val position=state.value
                for((fraction,x) in marks){
                    drawLine(if(fraction<=position)pastMark else upcomingMark,
                        Offset(x,y-halfTick),Offset(x,y+halfTick),stroke,StrokeCap.Round)
                }
            }
        }
        SliderDefaults.Track(sliderState=state,modifier=markerLayer,enabled=enabled)
    }

    @Composable private fun PlayerTopActions(
        ep:Feed.Episode,status:Int,selectedSpeed:Float,onSpeed:()->Unit,onRemove:()->Unit,modifier:Modifier=Modifier
    ){
        Row(
            modifier=modifier.height(48.dp),
            horizontalArrangement=Arrangement.spacedBy(4.dp),
            verticalAlignment=Alignment.CenterVertically
        ){
            val rate=speedLabel(selectedSpeed)+"×"
            TextButton(onClick=onSpeed,modifier=Modifier.heightIn(min=48.dp).semantics{
                contentDescription="Playback speed: $rate"
            },contentPadding=PaddingValues(horizontal=10.dp,vertical=6.dp)){
                Icon(painterResource(R.drawable.ic_player_speed),contentDescription=null,modifier=Modifier.size(21.dp))
                Spacer(Modifier.width(6.dp))
                Text(rate,Modifier.clearAndSetSemantics{},style=MaterialTheme.typography.labelSmall,
                    fontWeight=FontWeight.SemiBold)
            }
            PlayerAction(
                when(status){Store.DOWNLOADED->R.drawable.ic_player_downloaded;Store.PENDING->R.drawable.ic_player_cancel;
                    Store.FAILED->R.drawable.ic_player_retry;else->R.drawable.ic_player_download},
                when(status){Store.DOWNLOADED->"Remove download";Store.PENDING->"Cancel download";
                    Store.FAILED->"Retry download";else->"Download episode"},
                status==Store.DOWNLOADED,
                {
                    if(status==Store.DOWNLOADED||status==Store.PENDING)onRemove()
                    else lifecycleScope.launch {
                        if(!withContext(Dispatchers.IO){store.download(ep)})
                            android.widget.Toast.makeText(this@MainActivity,"Couldn’t queue download",android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            )
        }
    }

    @Composable private fun PlayerAction(icon:Int,label:String,active:Boolean,action:()->Unit,enabled:Boolean=true) {
        TooltipBox(
            positionProvider=TooltipDefaults.rememberPlainTooltipPositionProvider(),
            tooltip={PlainTooltip{Text(label)}},state=rememberTooltipState()
        ){
            if(active)FilledTonalIconButton(onClick=action,enabled=enabled){
                Icon(painterResource(icon),contentDescription=label)
            } else IconButton(onClick=action,enabled=enabled){
                Icon(painterResource(icon),contentDescription=label,tint=if(enabled)MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.onSurface.copy(alpha=.38f))
            }
        }
    }

    private fun notesWithLinks(raw:String,color:Color):AnnotatedString {
        val cleaned=raw.replace("\r\n","\n").trim()
        val htmlSource=if(cleaned.contains('<'))cleaned else android.text.TextUtils.htmlEncode(cleaned)
            .replace(Regex("\n{2,}"),"<br><br>").replace("\n","<br>")
        val html=Html.fromHtml(htmlSource,Html.FROM_HTML_MODE_LEGACY)
        val plain=SpannableString(html.toString())
        Linkify.addLinks(plain,Linkify.WEB_URLS)
        val links=ArrayList<Triple<Int,Int,String>>()
        fun safeWeb(value:String):Boolean {
            return try{
                val url=java.net.URI(value)
                val scheme=url.scheme
                (scheme.equals("https",ignoreCase=true)||scheme.equals("http",ignoreCase=true))&&
                    url.host!=null&&url.rawUserInfo==null
            }catch(_:Exception){false}
        }
        fun collect(text:android.text.Spanned){
            text.getSpans(0,text.length,URLSpan::class.java).forEach { span->
                val from=text.getSpanStart(span);val to=text.getSpanEnd(span)
                if(from>=0&&to>from&&safeWeb(span.url)&&links.none{from<it.second&&to>it.first})
                    links.add(Triple(from,to,span.url))
            }
        }
        collect(html);collect(plain)
        val content=html.toString().trimEnd()
        val builder=AnnotatedString.Builder(content)
        html.getSpans(0,html.length,android.text.style.StyleSpan::class.java).forEach { span->
            val from=html.getSpanStart(span).coerceIn(0,content.length)
            val to=html.getSpanEnd(span).coerceIn(from,content.length)
            val style=span.style
            if(to>from)builder.addStyle(SpanStyle(
                fontWeight=if(style and android.graphics.Typeface.BOLD!=0)FontWeight.SemiBold else null,
                fontStyle=if(style and android.graphics.Typeface.ITALIC!=0)androidx.compose.ui.text.font.FontStyle.Italic else null
            ),from,to)
        }
        val styles=TextLinkStyles(style=SpanStyle(color=color,textDecoration=TextDecoration.Underline))
        links.forEach { (from,to,url)->
            if(to<=builder.length) builder.addLink(LinkAnnotation.Url(url,styles) {
                try{startActivity(Intent(Intent.ACTION_VIEW,android.net.Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))}
                catch(_:ActivityNotFoundException){
                    android.widget.Toast.makeText(this,"No browser available",android.widget.Toast.LENGTH_SHORT).show()
                }
            },from,to)
        }
        return builder.toAnnotatedString()
    }

    private fun jump(ep:Feed.Episode,position:Long,isCurrent:Boolean){
        val controls=controller?.transportControls?:return
        if(isCurrent)controls.seekTo(position) else controls.playFromMediaId(ep.id, Bundle().apply{putLong("startMs",position)})
    }

    @Composable private fun ArtworkViewer(url:String,alternates:List<String>,onDismiss:()->Unit){
        Dialog(onDismissRequest=onDismiss,properties=DialogProperties(usePlatformDefaultWidth=false)){
            Surface(modifier=Modifier.fillMaxSize(),color=Color(0xFF080B0A)){
                Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)){
                    ArtworkZoom(url,alternates,Modifier.fillMaxSize().padding(top=48.dp,bottom=12.dp))
                    TextButton(onClick=onDismiss,modifier=Modifier.align(Alignment.TopEnd),
                        colors=ButtonDefaults.textButtonColors(contentColor=Color.White)){Text("Close")}
                }
            }
        }
    }

    @Composable private fun ArtworkZoom(url:String,alternates:List<String>,modifier:Modifier){
        val cached=loadArtwork(url,alternates)
        val candidates=remember(url,alternates){(listOf(url)+alternates).filter{it.isNotBlank()}.distinct()}
        val sharper by produceState<ImageBitmap?>(null,candidates){
            value=null
            value=withContext(Dispatchers.IO){
                candidates.firstNotNullOfOrNull{store.openArtworkPreview(it)?.asImageBitmap()}
            }
        }
        val bitmap=sharper?:cached
        val gestureBitmap=rememberUpdatedState(bitmap)
        var zoom by remember(candidates){mutableFloatStateOf(1f)}
        var pan by remember(candidates){mutableStateOf(Offset.Zero)}
        Box(modifier.clipToBounds().pointerInput(candidates){
            detectTransformGestures { centroid,movement,scale,_->
                val next=(zoom*scale).coerceIn(1f,6f)
                val center=Offset(size.width/2f,size.height/2f)
                val ratio=next/zoom
                val proposed=centroid-center+(pan-(centroid-center))*ratio+movement
                val w=gestureBitmap.value?.width?.toFloat()?:1f
                val h=gestureBitmap.value?.height?.toFloat()?:1f
                val fit=minOf(size.width/w,size.height/h)
                val maxX=((w*fit*next-size.width)/2f).coerceAtLeast(0f)
                val maxY=((h*fit*next-size.height)/2f).coerceAtLeast(0f)
                pan=Offset(proposed.x.coerceIn(-maxX,maxX),proposed.y.coerceIn(-maxY,maxY))
                zoom=next
            }
        }){
            val image=Modifier.fillMaxSize().graphicsLayer{
                scaleX=zoom;scaleY=zoom;translationX=pan.x;translationY=pan.y
            }
            if(bitmap!=null)Image(bitmap,"Artwork",image,contentScale=ContentScale.Fit)
            else Image(painterResource(R.drawable.ic_show),"Artwork",image,contentScale=ContentScale.Fit)
        }
    }

    @Composable private fun loadArtwork(url:String,alternates:List<String>):ImageBitmap?{
        val candidates=remember(url,alternates){(listOf(url)+alternates).filter{it.isNotBlank()}.distinct()}
        val bitmap by produceState<ImageBitmap?>(null,candidates){
            value=null
            if(candidates.isNotEmpty())value=withContext(Dispatchers.IO){
                candidates.firstNotNullOfOrNull{ candidate->
                    store.artFile(candidate)?.let{BitmapFactory.decodeFile(it.path)?.asImageBitmap()}
                }
            }
        }
        return bitmap
    }

    @Composable private fun Art(url:String,modifier:Modifier,alternates:List<String> = emptyList(),scale:ContentScale = ContentScale.Crop) {
        val bitmap=loadArtwork(url,alternates)
        Box(modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.secondaryContainer),contentAlignment=Alignment.Center){
            val image=bitmap
            val artworkAlpha by animateFloatAsState(if(image==null)0f else 1f,tween(180),label="artwork fade")
            if(artworkAlpha<1f)Image(painterResource(R.drawable.ic_show),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
            if(image!=null)Image(image,null,Modifier.fillMaxSize().alpha(artworkAlpha),contentScale=scale)
        }
    }
}

private fun speedLabel(speed:Float):String=String.format(java.util.Locale.ROOT,"%.2f",speed).trimEnd('0').trimEnd('.')

private fun clock(ms:Long):String {
    val s=(ms/1000).coerceAtLeast(0)
    return if(s>=3600)String.format(java.util.Locale.ROOT,"%d:%02d:%02d",s/3600,(s/60)%60,s%60)
    else String.format(java.util.Locale.ROOT,"%d:%02d",s/60,s%60)
}
