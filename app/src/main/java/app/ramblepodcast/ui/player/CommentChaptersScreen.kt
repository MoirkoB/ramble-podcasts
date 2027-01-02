@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.ramblepodcast.ui.player

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.edit
import androidx.core.net.toUri
import app.ramblepodcast.R
import app.ramblepodcast.data.Feed
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.json.JSONTokener

@Composable
internal fun CommentChaptersScreen(
    modifier: Modifier,
    episodeTitle: String,
    podcastKey: String,
    onImport: suspend (String) -> Unit,
    close: () -> Unit,
) {
    val context = LocalContext.current
    val authorPreferences =
        remember(context) {
            context.getSharedPreferences("chapter_author", android.content.Context.MODE_PRIVATE)
        }
    var preferredAuthorInput by
        rememberSaveable(podcastKey) {
            mutableStateOf(
                if (podcastKey.isBlank()) ""
                else authorPreferences.getString(podcastKey, "").orEmpty()
            )
        }
    var activeAuthor by rememberSaveable { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    var input by rememberSaveable { mutableStateOf("") }
    var pastedText by rememberSaveable { mutableStateOf("") }
    var source by rememberSaveable { mutableStateOf("") }
    var author by rememberSaveable { mutableStateOf("") }
    var targetUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable(episodeTitle) { mutableStateOf(episodeTitle.take(512)) }
    var showPaste by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf("") }
    var importing by remember { mutableStateOf(false) }
    val snack = remember { SnackbarHostState() }
    val chapters =
        remember(source) {
            if (source.isBlank()) emptyList()
            else runCatching { CommentChapters.parse(source) }.getOrDefault(emptyList())
        }

    fun convert(text: String, by: String) {
        try {
            CommentChapters.parse(text)
            source = text
            author = by
            error = ""
        } catch (e: IllegalArgumentException) {
            source = ""
            author = ""
            error = e.message ?: "Can’t convert this comment."
        }
    }

    fun selectAuthor(): Boolean {
        val handle = CommentChapters.normalizeHandle(preferredAuthorInput)
        if (handle == null) {
            error = "Enter a YouTube @handle, or leave it blank."
            return false
        }
        if (podcastKey.isNotBlank()) {
            authorPreferences.edit {
                if (handle.isEmpty()) remove(podcastKey) else putString(podcastKey, handle)
            }
        }
        activeAuthor = handle
        error = ""
        return true
    }

    val target =
        targetUrl?.let {
            if (searching) CommentChapters.parseVideo(it) else CommentChapters.parseLink(it)
        }
    BackHandler {
        if (!importing) {
            if (target != null) targetUrl = null else if (searching) searching = false else close()
        }
    }
    if (target != null) {
        CommentBrowser(
            target,
            activeAuthor,
            modifier,
            back = { targetUrl = null },
            paste = {
                targetUrl = null
                searching = false
                showPaste = true
            },
            converted = { text, by ->
                targetUrl = null
                searching = false
                convert(text, by)
                if (error.isNotEmpty()) {
                    pastedText = text
                    showPaste = true
                }
            },
        )
        return
    }
    if (searching) {
        VideoSearchBrowser(
            query = searchQuery,
            onQuery = { searchQuery = it },
            modifier = modifier,
            back = { searching = false },
            selected = { targetUrl = it.url() },
        )
        return
    }

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = { CommentToolBar("Import from YouTube", close, enabled = !importing) },
        snackbarHost = { SnackbarHost(snack) },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).imePadding(),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    episodeTitle,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                FilledTonalButton(
                    enabled = !importing,
                    onClick = {
                        if (selectAuthor()) {
                            if (searchQuery.isBlank()) searchQuery = episodeTitle.take(512)
                            searching = true
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                ) {
                    Text("Search YouTube by title")
                }
                Text("Or paste a timestamp comment link.", Modifier.padding(top = 4.dp))
                OutlinedTextField(
                    input,
                    {
                        input = it.take(2048)
                        error = ""
                    },
                    label = { Text("YouTube comment link") },
                    singleLine = true,
                    enabled = !importing,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    trailingIcon = {
                        IconButton(
                            enabled = !importing,
                            onClick = {
                                val clipboard =
                                    context.getSystemService(
                                        android.content.ClipboardManager::class.java
                                    )
                                val item =
                                    clipboard
                                        ?.primaryClip
                                        ?.takeIf { it.itemCount > 0 }
                                        ?.getItemAt(0)
                                val value = item?.text?.toString() ?: item?.uri?.toString()
                                if (value != null) {
                                    input = value.trim().take(2048)
                                    error = ""
                                }
                            },
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_paste_feed),
                                contentDescription = "Paste comment link",
                            )
                        }
                    },
                )
                OutlinedTextField(
                    value = preferredAuthorInput,
                    onValueChange = {
                        preferredAuthorInput = it.take(102)
                        error = ""
                    },
                    label = { Text("Preferred YouTube author (optional)") },
                    supportingText = {
                        if (podcastKey.isNotBlank()) Text("Saved on this device for this podcast.")
                    },
                    singleLine = true,
                    enabled = !importing,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                RowActions {
                    Button(
                        enabled = input.isNotBlank() && !importing,
                        onClick = {
                            val link = CommentChapters.parseLink(input)
                            if (link == null)
                                error = "Use a link to the comment, not just the video."
                            else if (selectAuthor()) targetUrl = link.url()
                        },
                    ) {
                        Text("Get chapters")
                    }
                    TextButton(
                        enabled = !importing,
                        onClick = {
                            showPaste = !showPaste
                            error = ""
                        },
                    ) {
                        Text(if (showPaste) "Hide text input" else "Paste instead")
                    }
                }
            }
            if (showPaste)
                item {
                    OutlinedTextField(
                        pastedText,
                        {
                            pastedText = it.take(CommentChapters.MAX_TEXT + 1)
                            error = ""
                        },
                        label = { Text("Comment text") },
                        minLines = 4,
                        maxLines = 8,
                        enabled = !importing,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        enabled = pastedText.isNotBlank() && !importing,
                        onClick = { convert(pastedText, "") },
                        modifier = Modifier.padding(top = 8.dp),
                    ) {
                        Text("Convert text")
                    }
                }
            if (error.isNotEmpty()) item { Text(error, color = MaterialTheme.colorScheme.error) }
            if (chapters.isNotEmpty()) {
                item {
                    HorizontalDivider()
                    RowActions {
                        Text(
                            "${chapters.size} chapters",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                        FilledTonalButton(
                            enabled = !importing,
                            onClick = {
                                importing = true
                                scope.launch {
                                    val failure =
                                        try {
                                            onImport(CommentChapters.json(chapters, author))
                                            null
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            (e as? java.io.IOException)?.message
                                                ?: "Couldn’t import the chapters."
                                        } finally {
                                            importing = false
                                        }
                                    if (failure == null) close() else snack.showSnackbar(failure)
                                }
                            },
                        ) {
                            Text("Import chapters")
                        }
                    }
                    if (author.isNotBlank())
                        Text(
                            author,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                }
                items(chapters) { chapter ->
                    ListItem(
                        headlineContent = { Text(chapter.title) },
                        leadingContent = {
                            Text(
                                chapterTime(chapter.startMs / 1000),
                                color = MaterialTheme.colorScheme.primary,
                            )
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun RowActions(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        content = content,
    )
}

@Composable
private fun CommentToolBar(title: String, back: () -> Unit, enabled: Boolean = true) {
    TopAppBar(
        title = { Text(title) },
        windowInsets = WindowInsets(0, 0, 0, 0),
        navigationIcon = {
            IconButton(onClick = back, enabled = enabled) {
                Icon(painterResource(R.drawable.ic_navigate_back), contentDescription = "Back")
            }
        },
    )
}

private fun chapterTime(seconds: Long): String {
    val mm = (seconds / 60) % 60
    val ss = (seconds % 60).toString().padStart(2, '0')
    return if (seconds >= 3600) "${seconds / 3600}:${mm.toString().padStart(2, '0')}:$ss"
    else "$mm:$ss"
}

private data class CommentChoice(
    val text: String,
    val author: String,
    val chapters: List<Feed.Chapter>,
)

@SuppressLint("SetJavaScriptEnabled")
private fun youtubeWebView(context: android.content.Context): WebView =
    WebView(context).apply {
        // Public site only; no native JavaScript bridge or local file access.
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
    }

@Composable
private fun VideoSearchBrowser(
    query: String,
    onQuery: (String) -> Unit,
    modifier: Modifier,
    back: () -> Unit,
    selected: (CommentChapters.Link) -> Unit,
) {
    val latestSelected by rememberUpdatedState(selected)
    val focus = LocalFocusManager.current
    var browser by remember { mutableStateOf<WebView?>(null) }
    var candidate by remember { mutableStateOf<CommentChapters.Link?>(null) }
    var failed by remember { mutableStateOf(false) }

    fun search() {
        val url = CommentChapters.searchUrl(query) ?: return
        focus.clearFocus()
        failed = false
        candidate = null
        browser?.loadUrl(url)
    }

    fun currentPage(view: WebView?, url: String?) {
        candidate = url?.let(CommentChapters::parseVideo)
        if (candidate != null)
            view?.evaluateJavascript(
                "document.querySelectorAll('video').forEach(v=>{v.muted=true;v.pause()})",
                null,
            )
    }

    LaunchedEffect(browser, candidate?.video) {
        val view = browser ?: return@LaunchedEffect
        val video = candidate?.video ?: return@LaunchedEffect
        // The mobile site's single-page navigation can create its video
        // element after history updates. Keep that preview silent while waiting
        // for explicit selection.
        while (view.url?.let(CommentChapters::parseVideo)?.video == video) {
            view.evaluateJavascript(
                "document.querySelectorAll('video').forEach(v=>{v.muted=true;v.pause()})",
                null,
            )
            delay(350)
        }
    }

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = { CommentToolBar("Find video", back) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                OutlinedTextField(
                    query,
                    { onQuery(it.take(512)) },
                    label = { Text("Search YouTube") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { search() }),
                )
                TextButton(
                    onClick = { search() },
                    enabled = query.isNotBlank() && browser != null,
                ) {
                    Text("Search")
                }
            }
            if (failed) {
                Text(
                    "YouTube didn’t load. Search again or go back to paste a link.",
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            candidate?.let { video ->
                // YouTube sometimes changes the watch route inside its SPA
                // instead of issuing a WebView navigation callback.
                FilledTonalButton(
                    onClick = { latestSelected(video) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                ) {
                    Text("Use this video")
                }
            }
            AndroidView(
                factory = { context ->
                    youtubeWebView(context).apply {
                        webViewClient =
                            object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest,
                                ): Boolean {
                                    if (!request.isForMainFrame) return false
                                    val url = request.url.toString()
                                    if (!CommentChapters.maySearchNavigate(url)) return true
                                    // A deliberate tap on a search result selects its exact
                                    // validated video ID without starting the video.
                                    val video = CommentChapters.parseVideo(url)
                                    if (video != null && request.hasGesture()) {
                                        latestSelected(video)
                                        return true
                                    }
                                    return false
                                }

                                override fun doUpdateVisitedHistory(
                                    view: WebView?,
                                    url: String?,
                                    isReload: Boolean,
                                ) {
                                    currentPage(view, url)
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    currentPage(view, url)
                                }

                                override fun onReceivedError(
                                    view: WebView?,
                                    request: WebResourceRequest,
                                    error: android.webkit.WebResourceError?,
                                ) {
                                    if (request.isForMainFrame) failed = true
                                }

                                override fun onReceivedHttpError(
                                    view: WebView?,
                                    request: WebResourceRequest,
                                    response: android.webkit.WebResourceResponse?,
                                ) {
                                    if (request.isForMainFrame) failed = true
                                }
                            }
                        browser = this
                        CommentChapters.searchUrl(query)?.let(::loadUrl)
                    }
                },
                onRelease = { view ->
                    browser = null
                    view.stopLoading()
                    view.destroy()
                },
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        }
    }
}

@Composable
private fun CommentBrowser(
    link: CommentChapters.Link,
    preferredAuthor: String,
    modifier: Modifier,
    back: () -> Unit,
    paste: () -> Unit,
    converted: (String, String) -> Unit,
) {
    val context = LocalContext.current
    val latestConverted by rememberUpdatedState(converted)
    val scope = rememberCoroutineScope()
    val script = remember {
        context.assets.open("linked-comment.js").bufferedReader().use { it.readText().trim() }
    }
    val arguments =
        remember(link.video, link.comment) {
            "${JSONObject.quote(link.video)},${JSONObject.quote(link.comment)}"
        }
    var browser by remember { mutableStateOf<WebView?>(null) }
    var generation by remember { mutableIntStateOf(0) }
    var autoLooking by remember {
        mutableStateOf(link.comment.isNotEmpty() || preferredAuthor.isNotEmpty())
    }
    var timedOut by remember { mutableStateOf(false) }
    var tooLong by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    var choices by remember { mutableStateOf(emptyList<CommentChoice>()) }
    var chooseError by remember { mutableStateOf("") }
    val usePreferredAuthor = preferredAuthor.isNotEmpty()
    var ambiguousAuthor by remember { mutableStateOf(false) }
    LaunchedEffect(browser, generation, script, arguments, autoLooking, preferredAuthor) {
        val view = browser ?: return@LaunchedEffect
        if (!autoLooking) return@LaunchedEffect
        val started = android.os.SystemClock.elapsedRealtime()
        while (android.os.SystemClock.elapsedRealtime() - started < 65_000) {
            if (!failed && android.os.SystemClock.elapsedRealtime() - started >= 12_000)
                timedOut = true
            val current = view.url
            if (current != null && CommentChapters.youtubeHost(current.toUri().host)) {
                val result =
                    withTimeoutOrNull(1800) {
                        evaluateComment(
                            view,
                            "($script)($arguments,false,${JSONObject.quote(preferredAuthor)})",
                        )
                    }
                if (usePreferredAuthor && result != null) {
                    ambiguousAuthor = result.optBoolean("ambiguous")
                }
                if (result?.optBoolean("tooLong") == true) {
                    tooLong = true
                    return@LaunchedEffect
                }
                val text = result?.optString("text").orEmpty()
                if (autoLooking && text.isNotBlank()) {
                    latestConverted(text, result?.optString("author").orEmpty())
                    return@LaunchedEffect
                }
            }
            delay(650)
        }
        timedOut = !failed
    }

    fun chooseComment() {
        val view = browser ?: return
        if (!CommentChapters.youtubeHost(view.url?.toUri()?.host)) {
            chooseError = "Open the comments on the video first."
            return
        }
        choosing = true
        autoLooking = false
        chooseError = ""
        scope.launch {
            try {
                val result =
                    withTimeoutOrNull(3000) {
                        evaluateComment(
                            view,
                            "($script)($arguments,true,${JSONObject.quote(preferredAuthor)})",
                        )
                    }
                val rows = result?.optJSONArray("choices")
                choices = buildList {
                    if (rows != null)
                        for (i in 0 until rows.length()) {
                            val row = rows.optJSONObject(i) ?: continue
                            val text = row.optString("text")
                            val parsed =
                                runCatching { CommentChapters.parse(text) }.getOrNull() ?: continue
                            add(CommentChoice(text, row.optString("author"), parsed))
                        }
                }
                if (choices.isEmpty())
                    chooseError =
                        if (result?.optBoolean("tooLong") == true)
                            "The timestamp comment is too long to convert."
                        else
                            "No timestamp lists found. Open Comments and scroll to the comment, then try again."
            } finally {
                choosing = false
            }
        }
    }

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = { CommentToolBar("YouTube comment", back) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                Text(
                    when {
                        tooLong -> "The comment is too long to convert."
                        failed ->
                            if (usePreferredAuthor) "YouTube didn’t load. Try reloading."
                            else "YouTube didn’t load. You can paste the comment instead."
                        chooseError.isNotEmpty() -> chooseError
                        choosing -> "Reading the comments on this page…"
                        usePreferredAuthor && ambiguousAuthor ->
                            "Found more than one list by $preferredAuthor. Open the link to the exact comment."
                        usePreferredAuthor && (timedOut || !autoLooking) ->
                            "No timestamps by $preferredAuthor yet. Open Comments if they’re closed."
                        usePreferredAuthor ->
                            "Open Comments if needed. Ramble will look for timestamps by $preferredAuthor."
                        timedOut || !autoLooking ->
                            "When the comment is on screen, tap Choose comment."
                        else ->
                            "Open Comments if needed. If the comment is on screen, tap Choose comment."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                RowActions {
                    if (failed)
                        TextButton(
                            onClick = {
                                failed = false
                                timedOut = false
                                chooseError = ""
                                autoLooking = true
                                browser?.reload()
                                generation++
                            }
                        ) {
                            Text("Reload")
                        }
                    else
                        FilledTonalButton(
                            onClick = {
                                if (usePreferredAuthor) {
                                    chooseError = ""
                                    tooLong = false
                                    timedOut = false
                                    ambiguousAuthor = false
                                    autoLooking = true
                                    generation++
                                } else chooseComment()
                            },
                            enabled = !choosing && browser != null,
                        ) {
                            Text(if (usePreferredAuthor) "Check again" else "Choose comment")
                        }
                    if (!usePreferredAuthor) TextButton(onClick = paste) { Text("Paste instead") }
                }
            }
            AndroidView(
                factory = { ctx ->
                    youtubeWebView(ctx).apply {
                        webViewClient =
                            object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest,
                                ): Boolean =
                                    request.isForMainFrame &&
                                        !CommentChapters.mayNavigate(request.url.toString())

                                override fun onReceivedError(
                                    view: WebView?,
                                    request: WebResourceRequest,
                                    error: android.webkit.WebResourceError?,
                                ) {
                                    if (request.isForMainFrame) failed = true
                                }

                                override fun onReceivedHttpError(
                                    view: WebView?,
                                    request: WebResourceRequest,
                                    response: android.webkit.WebResourceResponse?,
                                ) {
                                    if (request.isForMainFrame) failed = true
                                }
                            }
                        browser = this
                        loadUrl(link.url())
                    }
                },
                onRelease = { view ->
                    browser = null
                    view.stopLoading()
                    view.destroy()
                },
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        }
    }
    if (choices.isNotEmpty())
        AlertDialog(
            onDismissRequest = { choices = emptyList() },
            title = { Text("Choose the comment") },
            text = {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 300.dp)) {
                    items(choices) { choice ->
                        ListItem(
                            headlineContent = {
                                Text(choice.author.ifBlank { "Timestamp comment" })
                            },
                            supportingContent = {
                                val sample =
                                    choice.chapters.take(2).joinToString(" · ") { it.title }
                                Text(
                                    "${choice.chapters.size} chapters · $sample",
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            modifier =
                                Modifier.clickable { latestConverted(choice.text, choice.author) },
                        )
                        HorizontalDivider()
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choices = emptyList() }) { Text("Cancel") } },
        )
}

private suspend fun evaluateComment(view: WebView, script: String): JSONObject? =
    suspendCancellableCoroutine { continuation ->
        view.evaluateJavascript(script) { result ->
            if (continuation.isActive) {
                val data =
                    result?.let {
                        runCatching { JSONTokener(it).nextValue() as? JSONObject }.getOrNull()
                    }
                continuation.resume(data)
            }
        }
    }
