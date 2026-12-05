package app.materialtube

import android.app.DownloadManager
import android.app.PictureInPictureParams
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.util.Rational
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.DefaultLoadControl
import android.os.Build
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalConfiguration
import java.util.Locale
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.annotation.OptIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.sp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import kotlinx.coroutines.*
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList.YouTube
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.VideoStream

const val UA = "Mozilla/5.0 (Windows NT 10.0; rv:128.0) Gecko/20100101 Firefox/128.0"

object Dl : Downloader() {
    private val client = okhttp3.OkHttpClient.Builder()
        .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS).build()
    override fun execute(request: Request): Response {
        val method = request.httpMethod()
        val body = request.dataToSend()?.toRequestBody()
            ?: if (method == "POST") ByteArray(0).toRequestBody() else null
        val b = okhttp3.Request.Builder().url(request.url()).method(method, body).header("User-Agent", UA)
        request.headers().forEach { (k, v) -> b.removeHeader(k); v.forEach { b.addHeader(k, it) } }
        client.newCall(b.build()).execute().use { r ->
            return Response(r.code, r.message, r.headers.toMultimap(), r.body?.string(), r.request.url.toString())
        }
    }
}

fun SharedPreferences.list(k: String) = getString(k, "")!!.split("\n").filter { it.isNotBlank() }
fun SharedPreferences.save(k: String, l: List<String>) = edit().putString(k, l.joinToString("\n")).apply()
fun fmt(s: Long) = when { s <= 0 -> "LIVE"; s >= 3600 -> "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60); else -> "%d:%02d".format(s / 60, s % 60) }

fun enqueue(ctx: Context, prefs: SharedPreferences, url: String, title: String, ext: String, dir: String) {
    val name = title.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().ifBlank { "video" } + "." + ext
    val id = ctx.getSystemService(DownloadManager::class.java).enqueue(
        DownloadManager.Request(Uri.parse(url)).setTitle(name).addRequestHeader("User-Agent", UA)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(dir, name)
    )
    prefs.save("d", listOf(id.toString()) + prefs.list("d"))
}

class MainActivity : ComponentActivity() {
    var playing = false
        set(v) { field = v; updatePip() }
    private fun pipParams(): PictureInPictureParams? {
        if (Build.VERSION.SDK_INT < 26) return null
        val b = PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9))
        if (Build.VERSION.SDK_INT >= 31) b.setAutoEnterEnabled(playing)
        return b.build()
    }
    private fun updatePip() {
        if (Build.VERSION.SDK_INT >= 31) pipParams()?.let { try { setPictureInPictureParams(it) } catch (_: Exception) {} }
    }
    fun enterPip() {
        if (Build.VERSION.SDK_INT >= 26) pipParams()?.let { try { enterPictureInPictureMode(it) } catch (_: Exception) {} }
    }
    private var link by mutableStateOf<String?>(null)
    override fun attachBaseContext(base: Context) {
        val lang = base.getSharedPreferences("cfg", Context.MODE_PRIVATE).getString("lang", "") ?: ""
        if (lang.isEmpty()) {
            appContext = base.applicationContext
            super.attachBaseContext(base)
        } else {
            val cfg = Configuration(base.resources.configuration)
            cfg.setLocale(Locale(lang))
            appContext = base.applicationContext.createConfigurationContext(cfg)
            super.attachBaseContext(base.createConfigurationContext(cfg))
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NewPipe.init(Dl)
        coil.Coil.setImageLoader(
            coil.ImageLoader.Builder(this).crossfade(true)
                .memoryCache { coil.memory.MemoryCache.Builder(this).maxSizePercent(0.25).build() }
                .diskCache { coil.disk.DiskCache.Builder().directory(cacheDir.resolve("img")).maxSizeBytes(120L * 1024 * 1024).build() }
                .build()
        )
        Local.init(this)
        Avatars.init(this)
        Cfg.init(this)
        if (Cfg.notify) Notifier.schedule(this)
        enableEdgeToEdge()
        addOnPictureInPictureModeChangedListener { Pip.active = it.isInPictureInPictureMode }
        link = intent?.dataString ?: intent?.getStringExtra(Intent.EXTRA_TEXT)
        setContent {
            val ctx = LocalContext.current
            val dark = when (Cfg.theme) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
            MaterialTheme(
                colorScheme = when {
                    Cfg.dynamic && Build.VERSION.SDK_INT >= 31 && dark -> dynamicDarkColorScheme(ctx)
                    Cfg.dynamic && Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(ctx)
                    dark -> darkColorScheme()
                    else -> lightColorScheme()
                },
                shapes = Shapes(small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(20.dp), large = RoundedCornerShape(28.dp))
            ) { Surface(Modifier.fillMaxSize()) { App(link, { link = null }) { playing = it } } }
        }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        link = intent.dataString ?: intent.getStringExtra(Intent.EXTRA_TEXT)
    }
    override fun onUserLeaveHint() {
        if (playing) enterPip()
    }
}

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun App(link: String?, onLinkConsumed: () -> Unit, onPlaying: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val prefs = remember { ctx.getSharedPreferences("p", 0) }
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var searching by remember { mutableStateOf(false) }
    val online = rememberOnline()
    val vs = remember { VideoState(PlayerHolder.video(ctx)) }
    val ms = remember { VideoState(PlayerHolder.music(ctx)) }
    var musicFront by remember { mutableStateOf(false) }
    val front = if (musicFront) ms else vs
    DisposableEffect(vs) { onDispose { PlayerHolder.release() } }
    var busy by remember { mutableStateOf(false) }
    var shortStart by remember { mutableStateOf<String?>(null) }
    var chanView by remember { mutableStateOf<Chan?>(null) }
    var shortsList by remember { mutableStateOf<List<Item>?>(null) }
    val chanOpen = chanView != null
    var page by rememberSaveable { mutableIntStateOf(0) }
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    val full = front.info != null && !front.minimized
    val vfull = full && !musicFront
    val shortsOn = tab == 1 && !searching && page == 0 && !chanOpen
    val navItems = listOf(
        NavItem(str(R.string.nav_home), Icons.Default.Home, Icons.Outlined.Home),
        NavItem("Shorts", Icons.Default.PlayArrow, Icons.Outlined.PlayArrow),
        NavItem(str(R.string.nav_music), MusicNoteIcon, MusicNoteIcon),
        NavItem(str(R.string.nav_subs), Icons.Default.Person, Icons.Outlined.Person),
        NavItem(str(R.string.nav_library), Icons.Default.Favorite, Icons.Outlined.FavoriteBorder)
    )
    val onNav: (Int) -> Unit = { i -> tab = i; searching = false; page = 0; chanView = null; if (i == 1) { shortStart = null; shortsList = null } }
    val toast: (String) -> Unit = { m ->
        scope.launch {
            snack.currentSnackbarData?.dismiss()
            snack.showSnackbar(m, withDismissAction = true, duration = SnackbarDuration.Short)
        }
    }
    fun open(url: String, music: Boolean = false) { scope.launch {
        busy = true
        try {
            val v = Feed.info(url)
            val keepOpen = music && musicFront && ms.info != null && !ms.minimized
            if (tab == 1) tab = 0
            if (music) {
                vs.close()
                ms.start(v, Cfg.quality, true)
                musicFront = true
                if (!keepOpen) ms.minimized = true
            } else {
                Local.addHistory(itemOf(v))
                ms.player.pause()
                vs.start(v, Cfg.quality, false)
                musicFront = false
            }
        } catch (e: Exception) {
            toast(friendly(e.message))
        }
        busy = false
    } }
    val openChannel: (Chan) -> Unit = { c ->
        if (c.url.isNotBlank()) {
            if (front.info != null && !front.minimized) front.minimized = true
            searching = false; page = 0
            chanView = c
        }
    }
    val openLink: (String) -> Unit = { raw ->
        when (val t = classifyLink(raw)) {
            is LinkTarget.Video -> open(t.url)
            is LinkTarget.Channel -> openChannel(t.chan)
            is LinkTarget.Web -> try {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(t.url)))
            } catch (_: Exception) { toast(str(R.string.open_link_failed)) }
        }
    }
    SideEffect {
        MusicControl.next = { ms.nextUrl()?.let { open(it, true) } }
        MusicControl.prev = {
            val u = ms.prevUrl()
            if (ms.player.currentPosition > 3000 || u == null) ms.player.seekTo(0) else open(u, true)
        }
    }
    var askedNotif by rememberSaveable { mutableStateOf(false) }
    val notifLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { }
    LaunchedEffect(ms.info) {
        if (ms.info != null) {
            PlayerHolder.connect(ctx)
            if (Build.VERSION.SDK_INT >= 33 && !askedNotif &&
                ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) { askedNotif = true; notifLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS) }
        }
    }
    LaunchedEffect(link) { if (link != null) { open(link); onLinkConsumed() } }
    LaunchedEffect(vs.playing, vs.info, musicFront) { onPlaying(!musicFront && vs.playing && vs.info != null) }
    LaunchedEffect(ms.endedTick) { if (ms.endedTick > 0) ms.nextUrl()?.let { open(it, true) } }

    val act = ctx.findActivity()
    DisposableEffect(vs.fullscreen && vfull) {
        val on = vs.fullscreen && vfull
        val c = act?.window?.let { WindowCompat.getInsetsController(it, view) }
        if (on) {
            act?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            c?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c?.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (on) {
                act?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                c?.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
    LaunchedEffect(shortsOn) { if (shortsOn) { vs.player.pause(); ms.player.pause() } }

    DisposableEffect(act) {
        val owner = act as? androidx.lifecycle.LifecycleOwner
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP && !Pip.active) vs.player.pause()
        }
        owner?.lifecycle?.addObserver(obs)
        onDispose { owner?.lifecycle?.removeObserver(obs) }
    }

    DisposableEffect(Unit) {
        val dm = ctx.getSystemService(DownloadManager::class.java)
        val rec = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val id = i.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
                if (id < 0 || id.toString() !in prefs.list("d")) return
                dm.query(DownloadManager.Query().setFilterById(id)).use { cur ->
                    if (!cur.moveToFirst()) return
                    val title = cur.getString(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)) ?: ""
                    val ok = cur.getInt(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) == DownloadManager.STATUS_SUCCESSFUL
                    toast(if (ok) str(R.string.download_finished, title) else str(R.string.download_failed, title))
                }
            }
        }
        androidx.core.content.ContextCompat.registerReceiver(ctx, rec, android.content.IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
            androidx.core.content.ContextCompat.RECEIVER_EXPORTED)
        onDispose { ctx.unregisterReceiver(rec) }
    }

    DisposableEffect(shortsOn) {
        val w = view.context.findActivity()?.window
        val c = w?.let { WindowCompat.getInsetsController(it, view) }
        val prev = c?.isAppearanceLightStatusBars
        if (shortsOn && c != null) c.isAppearanceLightStatusBars = false
        onDispose { if (shortsOn && c != null && prev != null) c.isAppearanceLightStatusBars = prev }
    }

    BackHandler(searching) { searching = false }
    BackHandler(page != 0) { page = if (page == 2) 1 else 0 }
    BackHandler(full) { front.minimized = true }
    BackHandler(vfull && vs.fullscreen) { vs.fullscreen = false }

    val openShorts: (List<Item>, String) -> Unit = { l, u ->
        shortsList = l; shortStart = u; chanView = null; searching = false; page = 0; tab = 1
    }
    CompositionLocalProvider(LocalOpenChannel provides openChannel, LocalOpenLink provides openLink, LocalOpenShorts provides openShorts) {
    Box(Modifier.fillMaxSize()) {
        if (Pip.active && vs.info != null && !musicFront) {
            PlayerSurface(vs.player, Modifier.fillMaxSize().background(Color.Black))
        } else {
        Scaffold(
            snackbarHost = { SnackbarHost(snack) { SnackItem(it) } },
            topBar = { if (!searching && tab != 1 && tab != 2 && page == 0 && !chanOpen) Header(tab, { searching = true }) { page = 1 } },
            bottomBar = {
                if (!wide) NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 0.dp) {
                    navItems.forEachIndexed { i, n ->
                        NavigationBarItem(
                            tab == i, { onNav(i) }, { Icon(if (tab == i) n.on else n.off, n.label) },
                            label = { Text(n.label, maxLines = 1, softWrap = false, fontSize = 10.5.sp, fontWeight = if (tab == i) FontWeight.SemiBold else FontWeight.Medium) },
                            colors = NavigationBarItemDefaults.colors(indicatorColor = MaterialTheme.colorScheme.secondaryContainer)
                        )
                    }
                }
            }
        ) { pad ->
            val hasBar = !searching && tab != 1 && tab != 2 && page == 0 && !chanOpen
            Row(
                Modifier.padding(pad).fillMaxSize()
                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                    .then(if (!hasBar && !shortsOn) Modifier.statusBarsPadding() else Modifier)
                    .then(if (wide) Modifier.navigationBarsPadding() else Modifier)
            ) {
                if (wide) NavigationRail(windowInsets = WindowInsets(0, 0, 0, 0)) {
                    Spacer(Modifier.weight(1f))
                    navItems.forEachIndexed { i, n ->
                        NavigationRailItem(tab == i, { onNav(i) }, { Icon(if (tab == i) n.on else n.off, n.label) }, label = { Text(n.label) })
                    }
                    Spacer(Modifier.weight(1f))
                }
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    StatusBar(online)
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        when {
                            page == 2 -> Centered { AboutScreen { page = 1 } }
                            page == 1 -> Centered { SettingsScreen(prefs, { page = 0 }, { page = 2 }, toast) }
                            searching -> Search(prefs, { open(it) }, toast) { searching = false }
                            tab == 0 -> Home({ open(it) }) { shortsList = null; shortStart = it; tab = 1 }
                            tab == 1 -> Shorts(prefs, shortStart, toast, paused = chanOpen, custom = shortsList)
                            tab == 2 -> MusicScreen(ms, { s, l -> ms.queue = l; open(s.url, true) }, toast)
                            tab == 3 -> Subs { open(it) }
                            else -> Library(prefs) { open(it) }
                        }
                        chanView?.let { c ->
                            Surface(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }) {
                                ChannelScreen(c, { open(it) }, backEnabled = !full) { chanView = null }
                            }
                        }
                        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
                    }
                    if (front.info != null && front.minimized && !shortsOn) MiniPlayer(front, { front.minimized = false }, onNext = { open(it, true) })
                }
            }
        }
        if (full) Surface(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }) {
            Box(Modifier.fillMaxSize().then(if (vs.fullscreen && !musicFront) Modifier else Modifier.windowInsetsPadding(WindowInsets.safeDrawing))) {
                if (musicFront) MusicPlayerScreen(ms, { ms.minimized = true }) { open(it, true) }
                else VideoScreen(vs, prefs, { open(it) }, toast, onPip = { (act as? MainActivity)?.enterPip() }, playMusic = { open(it, true) }) { vs.minimized = true }
            }
        }
        }
    }
    }
}

class NavItem(val label: String, val on: ImageVector, val off: ImageVector)

@Composable
fun SnackItem(d: SnackbarData) = Snackbar(d, shape = RoundedCornerShape(16.dp))

@Composable
fun Search(prefs: SharedPreferences, open: (String) -> Unit, toast: (String) -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("") }
    var res by remember { mutableStateOf(listOf<Item>()) }
    var chans by remember { mutableStateOf(listOf<Chan>()) }
    var chan by remember { mutableStateOf<Chan?>(null) }
    var sugg by remember { mutableStateOf(listOf<String>()) }
    var hist by remember { mutableStateOf(prefs.list("h")) }
    var showS by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }

    fun go(s: String) {
        q = s; showS = false; sugg = emptyList()
        if (s.isBlank()) return
        hist = (listOf(s) + hist.filter { it != s }).take(15); prefs.save("h", hist)
        scope.launch {
            loading = true
            try {
                chans = emptyList()
                coroutineScope {
                    val c = async { try { Feed.searchChannels(s) } catch (_: Exception) { emptyList() } }
                    res = Feed.search(s)
                    chans = c.await()
                }
            } catch (e: Exception) { toast(e.message ?: str(R.string.error)) }
            loading = false
        }
    }
    LaunchedEffect(q) {
        if (showS && q.length > 1) {
            delay(250)
            sugg = try { withContext(Dispatchers.IO) { YouTube.suggestionExtractor.suggestionList(q) } } catch (_: Exception) { emptyList() }
        } else sugg = emptyList()
    }

    val ch = chan
    if (ch != null) {
        ChannelScreen(ch, open) { chan = null }
        return
    }
    Column {
        TextField(
            value = q, onValueChange = { q = it; showS = true },
            placeholder = { Text(str(R.string.search)) }, singleLine = true, shape = CircleShape,
            leadingIcon = { IconButton(onClose) { Icon(Icons.Default.ArrowBack, str(R.string.back)) } },
            trailingIcon = { if (q.isNotEmpty()) IconButton({ q = ""; res = emptyList(); chans = emptyList() }) { Icon(Icons.Default.Clear, str(R.string.clear)) } },
            colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { go(q) }),
            modifier = Modifier.fillMaxWidth().padding(16.dp)
        )
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        when {
            sugg.isNotEmpty() -> LazyColumn { items(sugg) { s ->
                ListItem({ Text(s) }, Modifier.clickable { go(s) }, leadingContent = { Icon(Icons.Default.Search, null) })
            } }
            q.isEmpty() && res.isEmpty() -> LazyColumn { items(hist) { s ->
                ListItem({ Text(s) }, Modifier.clickable { go(s) },
                    leadingContent = { Icon(Icons.Default.Refresh, null) },
                    trailingContent = { IconButton({ hist = hist - s; prefs.save("h", hist) }) { Icon(Icons.Default.Close, str(R.string.delete)) } })
            } }
            else -> VideoList(res, { if (chans.isNotEmpty()) ChannelRow(chans) { chan = it } }, open)
        }
    }
}

data class Dlr(val id: Long, val title: String, val status: Int, val pct: Float)

@Composable
fun Downloads(prefs: SharedPreferences) {
    val dm = LocalContext.current.getSystemService(DownloadManager::class.java)
    var rows by remember { mutableStateOf(listOf<Dlr>()) }
    LaunchedEffect(Unit) {
        while (true) {
            val ids = prefs.list("d").mapNotNull { it.toLongOrNull() }
            rows = if (ids.isEmpty()) emptyList() else dm.query(DownloadManager.Query().setFilterById(*ids.toLongArray())).use { c ->
                buildList {
                    while (c.moveToNext()) {
                        val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                        val got = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                        add(Dlr(c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)),
                            c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)) ?: "",
                            c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                            if (total > 0) got.toFloat() / total else 0f))
                    }
                }
            }
            delay(1000)
        }
    }
    if (rows.isEmpty()) Text(str(R.string.empty), Modifier.padding(16.dp))
    LazyColumn { items(rows) { r ->
        ListItem(
            { Text(r.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            supportingContent = {
                when (r.status) {
                    DownloadManager.STATUS_SUCCESSFUL -> Text(str(R.string.done))
                    DownloadManager.STATUS_FAILED -> Text(str(R.string.error))
                    else -> LinearProgressIndicator(progress = { r.pct }, modifier = Modifier.fillMaxWidth())
                }
            },
            trailingContent = { IconButton({
                dm.remove(r.id); prefs.save("d", prefs.list("d").filter { it != r.id.toString() })
            }) { Icon(Icons.Default.Delete, str(R.string.delete)) } }
        )
    } }
}
