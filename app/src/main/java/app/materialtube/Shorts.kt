package app.materialtube

import android.content.Intent
import android.content.SharedPreferences
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.launch
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.stream.StreamInfo

fun friendly(m: String?): String = when {
    m == null -> str(R.string.error)
    "LOGIN_REQUIRED" in m || "not a bot" in m -> str(R.string.ip_blocked)
    else -> m
}

@OptIn(UnstableApi::class)
fun source(info: StreamInfo, maxH: Int): MediaSource? {
    val f = mediaFactory()
    val m = info.videoStreams.filter { it.content != null && it.height <= maxH }.maxByOrNull { it.height }
    if (m != null) return f.createMediaSource(MediaItem.fromUri(m.content))
    val v = info.videoOnlyStreams.filter { it.content != null && it.height <= maxH }.maxByOrNull { it.height } ?: return null
    val a = pickTrack(tracksOf(info.audioStreams), Cfg.audioLang)?.stream ?: return f.createMediaSource(MediaItem.fromUri(v.content))
    return MergingMediaSource(f.createMediaSource(MediaItem.fromUri(v.content)), f.createMediaSource(MediaItem.fromUri(a.content)))
}

val CommentIcon: ImageVector by lazy {
    ImageVector.Builder("comment", 24.dp, 24.dp, 24f, 24f).path(fill = SolidColor(Color.Black)) {
        moveTo(20f, 2f); horizontalLineTo(4f)
        curveTo(2.9f, 2f, 2f, 2.9f, 2f, 4f); verticalLineTo(22f); lineToRelative(4f, -4f)
        horizontalLineToRelative(14f); curveTo(21.1f, 18f, 22f, 17.1f, 22f, 16f); verticalLineTo(4f)
        curveTo(22f, 2.9f, 21.1f, 2f, 20f, 2f); close()
    }.build()
}

@Composable
fun SideButton(label: String, onClick: () -> Unit, icon: @Composable () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        icon()
        Text(label, color = Color.White, style = MaterialTheme.typography.labelSmall)
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun Shorts(prefs: SharedPreferences, start: String?, toast: (String) -> Unit, paused: Boolean = false, custom: List<Item>? = null) {
    val ctx = LocalContext.current
    var items by remember { mutableStateOf<List<Item>?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload, custom) {
        err = null; items = null
        try { items = custom ?: Feed.shorts() } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; err = friendly(e.message) }
    }
    val l = items
    if (l == null || l.isEmpty()) {
        Box(Modifier.fillMaxSize().background(Color.Black), Alignment.Center) {
            when {
                err != null -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(err ?: "", Modifier.padding(horizontal = 24.dp), color = Color.White)
                    TextButton({ reload++ }) { Text(str(R.string.retry)) }
                }
                l == null -> CircularProgressIndicator()
                else -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(str(R.string.no_shorts), color = Color.White)
                    TextButton({ reload++ }) { Text(str(R.string.retry)) }
                }
            }
        }
        return
    }
    val state = rememberPagerState(initialPage = l.indexOfFirst { it.url == start }.coerceAtLeast(0)) { l.size }
    val player = remember { ExoPlayer.Builder(ctx).build().apply { repeatMode = Player.REPEAT_MODE_ONE } }
    DisposableEffect(player) { onDispose { player.release() } }
    val act = ctx.findActivity()
    DisposableEffect(act) {
        val owner = act as? androidx.lifecycle.LifecycleOwner
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) player.pause() }
        owner?.lifecycle?.addObserver(obs)
        onDispose { owner?.lifecycle?.removeObserver(obs) }
    }
    val infos = remember { mutableStateMapOf<String, StreamInfo>() }
    var failMsg by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var renderedPage by remember { mutableIntStateOf(-1) }
    var wantsPlay by remember { mutableStateOf(true) }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onRenderedFirstFrame() { renderedPage = state.settledPage }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) { wantsPlay = playWhenReady }
        }
        player.addListener(l)
        onDispose { player.removeListener(l) }
    }

    var resume by remember { mutableStateOf(false) }
    LaunchedEffect(paused) {
        if (paused) { resume = player.playWhenReady; player.pause() } else if (resume) { player.play(); resume = false }
    }

    suspend fun infoOf(u: String): StreamInfo = infos[u] ?: Feed.info(u).also { infos[u] = it }

    LaunchedEffect(state.settledPage, retry) {
        val cur = l[state.settledPage]
        failMsg = null
        player.stop()
        player.clearMediaItems()
        try {
            val info = infoOf(cur.url)
            Local.addHistory(itemOf(info))
            val src = source(info, 720)
            if (src == null) failMsg = str(R.string.streams_unavailable) else { player.setMediaSource(src); player.prepare(); player.playWhenReady = true }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            failMsg = friendly(e.message)
            return@LaunchedEffect
        }
        listOf(1, 2, -1).mapNotNull { l.getOrNull(state.settledPage + it) }.forEach { n -> launch { try { infoOf(n.url) } catch (_: Exception) {} } }
    }
    VerticalPager(state, Modifier.fillMaxSize().background(Color.Black), key = { l[it].url }) { page ->
        val cur = l[page]
        val info = infos[cur.url]
        val fav = Local.favs.any { it.url == cur.url }
        var dMenu by remember { mutableStateOf(false) }
        var descSheet by remember { mutableStateOf(false) }
        var commSheet by remember { mutableStateOf(false) }
        val comments = remember(cur.url) { Comments(cur.url) }
        val views = info?.viewCount ?: cur.views
        val chan = Chan(info?.uploaderUrl ?: cur.channelUrl.orEmpty(), info?.uploaderName ?: cur.channel, info?.uploaderAvatars?.firstOrNull()?.url)
        val canOpen = chan.url.isNotBlank()
        val subbed = Local.subs.any { it.url == chan.url }
        val openChan = LocalOpenChannel.current
        val active = page == state.settledPage
        Box(Modifier.fillMaxSize().clickable { player.playWhenReady = !player.playWhenReady }) {
            if (!(active && renderedPage == page && failMsg == null)) AsyncImage(cur.thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (active && failMsg == null) PlayerSurface(player, Modifier.fillMaxSize(), controller = false, cover = true)
            AnimatedVisibility(
                active && !wantsPlay && renderedPage == page && failMsg == null,
                Modifier.align(Alignment.Center), enter = fadeIn() + scaleIn(initialScale = 0.7f), exit = fadeOut()
            ) {
                Box(Modifier.size(80.dp).clip(CircleShape).background(Color(0x80000000)), Alignment.Center) {
                    Icon(Icons.Default.PlayArrow, str(R.string.play), Modifier.size(52.dp), tint = Color.White)
                }
            }
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.42f)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xB3000000)))))
            if (active && failMsg != null) Column(
                Modifier.align(Alignment.Center).padding(24.dp).clip(RoundedCornerShape(16.dp)).background(Color(0x99000000)).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(failMsg ?: "", color = Color.White)
                TextButton({ Feed.forget(cur.url); infos.remove(cur.url); retry++ }) { Text(str(R.string.retry)) }
            }
            Column(
                Modifier.align(Alignment.BottomStart).padding(16.dp).fillMaxWidth(0.75f)
                    .padding(4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.weight(1f, fill = false).clip(RoundedCornerShape(12.dp)).clickable(enabled = canOpen) { openChan(chan) },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Avatar(chan, 32)
                        Text(chan.name, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (canOpen) {
                        val pad = PaddingValues(horizontal = 12.dp)
                        if (subbed) FilledTonalButton({ Local.toggleSub(chan) }, Modifier.height(30.dp), contentPadding = pad) { Text(str(R.string.subscribed), style = MaterialTheme.typography.labelMedium, maxLines = 1) }
                        else Button({ Local.toggleSub(chan) }, Modifier.height(30.dp), contentPadding = pad) { Text(str(R.string.subscribe), style = MaterialTheme.typography.labelMedium, maxLines = 1) }
                    }
                }
                Column(Modifier.clip(RoundedCornerShape(8.dp)).clickable { descSheet = true }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(cur.name, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val m = listOf(
                        viewsText(views),
                        ago(info?.uploadDate?.offsetDateTime()?.toEpochSecond() ?: 0)
                    ).filter { it.isNotBlank() }.joinToString(" · ")
                    if (m.isNotEmpty()) Text(m, color = Color(0xFFE0E0E0), style = MaterialTheme.typography.labelMedium)
                }
            }
            Column(Modifier.align(Alignment.BottomEnd).padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.padding(8.dp).size(48.dp).clip(CircleShape).clickable(enabled = canOpen) { openChan(chan) }) { Avatar(chan, 48) }
                SideButton(str(R.string.favorites), { Local.toggleFav(cur) }) {
                    Icon(if (fav) Icons.Default.Favorite else Icons.Default.FavoriteBorder, str(R.string.favorites), tint = Color.White)
                }
                SideButton(str(R.string.comments), { commSheet = true }) {
                    Icon(CommentIcon, str(R.string.comments), tint = Color.White)
                }
                Box {
                    SideButton(str(R.string.download), { dMenu = true }) {
                        Icon(Icons.Default.KeyboardArrowDown, str(R.string.download), tint = Color.White)
                    }
                    DownloadMenu(info, prefs, dMenu, { dMenu = false }, toast)
                }
                SideButton(str(R.string.share), {
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, cur.url), null))
                }) { Icon(Icons.Default.Share, str(R.string.share), tint = Color.White) }
            }
        }
        if (descSheet) ModalBottomSheet({ descSheet = false }) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(info?.name ?: cur.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(chan.name, Modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = canOpen) { descSheet = false; openChan(chan) },
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                if (info != null) StatsRow(info) else LinearProgressIndicator(Modifier.fillMaxWidth())
                val hasDesc = remember(info) { descText(info?.description).isNotBlank() }
                if (hasDesc) Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    LinkText(info?.description, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (commSheet) CommentsSheet(comments) { commSheet = false }
    }
}
