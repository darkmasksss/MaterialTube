package app.materialtube

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.ui.res.painterResource
import android.content.SharedPreferences
import android.os.Environment
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.time.format.DateTimeFormatter
import java.util.Locale

private fun trimNum(d: Double) = (if (d >= 100) "%.0f" else "%.1f").format(Locale.US, d).replace(".0", "").replace('.', ',')

fun cnt(n: Long): String = when {
    n < 0 -> "—"
    n < 1000 -> n.toString()
    n < 1_000_000 -> str(R.string.num_k, trimNum(n / 1000.0))
    n < 1_000_000_000 -> str(R.string.num_m, trimNum(n / 1e6))
    else -> str(R.string.num_b, trimNum(n / 1e9))
}

fun viewsText(n: Long) = if (n < 0) "" else str(R.string.views_n, cnt(n))

fun ago(t: Long): String {
    if (t <= 0) return ""
    val d = (System.currentTimeMillis() / 1000 - t) / 86400
    return when { d < 1 -> str(R.string.today); d < 30 -> str(R.string.days_ago, d); d < 365 -> str(R.string.months_ago, d / 30); else -> str(R.string.years_ago, d / 365) }
}

fun meta(i: Item) = listOf(viewsText(i.views), ago(i.time)).filter { it.isNotBlank() }.joinToString(" · ")

fun dateText(info: StreamInfo): String =
    info.uploadDate?.offsetDateTime()?.format(DateTimeFormatter.ofPattern("dd.MM.yy")) ?: "—"

@Composable
fun Header(tab: Int, onSearch: () -> Unit, onSettings: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Row(
            Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Image(painterResource(R.drawable.ic_avatar), null, Modifier.size(40.dp).clip(CircleShape))
            if (tab == 0) {
                Row(
                    Modifier.weight(1f).height(44.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable { onSearch() }.padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Default.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(str(R.string.search_videos), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onSettings) { Icon(Icons.Default.Settings, str(R.string.settings)) }
            } else {
                Text(if (tab == 3) str(R.string.nav_subs) else str(R.string.nav_library), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                IconButton(onSearch) { Icon(Icons.Default.Search, str(R.string.search)) }
                IconButton(onSettings) { Icon(Icons.Default.Settings, str(R.string.settings)) }
            }
        }
    }
}

@Composable
fun DurationBadge(s: Long, modifier: Modifier) {
    val live = s <= 0
    Text(
        fmt(s), modifier.clip(RoundedCornerShape(8.dp))
            .background(if (live) Color(0xFFD32F2F) else Color(0xCC000000)).padding(horizontal = 6.dp, vertical = 2.dp),
        color = Color.White, style = MaterialTheme.typography.labelMedium
    )
}

@Composable
fun VideoRow(it: Item, onClick: (String) -> Unit) {
    val openChan = LocalOpenChannel.current
    val cu = it.channelUrl.orEmpty()
    val chan = Chan(cu, it.channel, it.avatar)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable { onClick(it.url) },
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box {
            AsyncImage(it.thumb, null,
                Modifier.fillMaxWidth().aspectRatio(16f / 9).clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentScale = ContentScale.Crop)
            DurationBadge(it.duration, Modifier.align(Alignment.BottomEnd).padding(8.dp))
        }
        Row(Modifier.padding(horizontal = 4.dp).padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.clip(CircleShape).clickable(enabled = cu.isNotBlank()) { openChan(chan) }) { Avatar(chan, 40) }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(it.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                val m = listOf(it.channel, meta(it)).filter { s -> s.isNotBlank() }.joinToString(" · ")
                Text(m, Modifier.clip(RoundedCornerShape(6.dp)).clickable(enabled = cu.isNotBlank()) { openChan(chan) },
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun ShortTile(s: Item, modifier: Modifier = Modifier, onClick: (String) -> Unit) {
    Box(modifier.aspectRatio(9f / 16).clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable { onClick(s.url) }) {
        AsyncImage(s.thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000)), startY = 250f)))
        Column(Modifier.align(Alignment.BottomStart).padding(10.dp)) {
            Text(s.name, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
            val v = viewsText(s.views)
            if (v.isNotEmpty()) Text(v, color = Color(0xFFE0E0E0), style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
fun VideoList(items: List<Item>, header: (@Composable () -> Unit)? = null, onClick: (String) -> Unit, modifier: Modifier = Modifier) {
    LazyVerticalGrid(
        GridCells.Adaptive(300.dp), modifier, contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (header != null) item(span = { GridItemSpan(maxLineSpan) }) { header() }
        items(items, key = { it.url }) { VideoRow(it, onClick) }
    }
}

@Composable
fun HeroCard(it: Item, onClick: (String) -> Unit) {
    Box(Modifier.widthIn(max = 760.dp).fillMaxWidth().aspectRatio(16f / 10).clip(RoundedCornerShape(32.dp)).clickable { onClick(it.url) }) {
        AsyncImage(it.thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000)), startY = 150f)))
        DurationBadge(it.duration, Modifier.align(Alignment.TopEnd).padding(14.dp))
        Column(Modifier.align(Alignment.BottomStart).padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(it.name, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
            Text(listOf(it.channel, meta(it)).filter { s -> s.isNotBlank() }.joinToString(" · "), color = Color(0xFFE0E0E0),
                maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun ShortsShelf(l: List<Item>, onClick: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(MaterialTheme.colorScheme.tertiaryContainer), Alignment.Center) {
                Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onTertiaryContainer)
            }
            Text("Shorts", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(l.take(12), key = { it.url }) { s -> ShortTile(s, Modifier.width(132.dp), onClick) }
        }
    }
}

@Composable
fun Home(open: (String) -> Unit, openShort: (String) -> Unit) {
    val topics = listOf(R.string.topic_for_you, R.string.topic_music, R.string.topic_games, R.string.topic_movies, R.string.topic_news, R.string.topic_sports, R.string.topic_cooking, R.string.topic_science).map { str(it) }
    var t by remember { mutableIntStateOf(0) }
    var items by remember { mutableStateOf(Feed.cachedHome(0)) }
    var shorts by remember { mutableStateOf<List<Item>>(emptyList()) }
    var err by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(t) {
        err = null
        items = Feed.cachedHome(t)
        if (items == null) try { items = Feed.home(t, topics[t]) } catch (e: Exception) { err = friendly(e.message) }
    }
    LaunchedEffect(Unit) { shorts = try { Feed.shorts() } catch (_: Exception) { emptyList() } }
    val l = items
    val e = err
    val full: (LazyGridItemSpanScope.() -> GridItemSpan) = { GridItemSpan(maxLineSpan) }
    LazyVerticalGrid(
        GridCells.Adaptive(300.dp), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(span = full) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(topics) { i, s -> FilterChip(t == i, { t = i }, { Text(s) }, shape = CircleShape) }
            }
        }
        when {
            e != null -> item(span = full) { Text(e) }
            l == null -> item(span = full) { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            else -> {
                l.firstOrNull()?.let { h -> item(span = full) { HeroCard(h, open) } }
                if (shorts.isNotEmpty()) item(span = full) { ShortsShelf(shorts, openShort) }
                items(l.drop(1), key = { it.url }) { VideoRow(it, open) }
            }
        }
    }
}

@Composable
fun StatTile(label: String, value: String, modifier: Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

@Composable
fun StatsRow(info: StreamInfo) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatTile(str(R.string.stat_views), cnt(info.viewCount), Modifier.weight(1f))
        StatTile(str(R.string.stat_likes), cnt(info.likeCount), Modifier.weight(1f))
        StatTile(str(R.string.stat_date), dateText(info), Modifier.weight(1f))
        StatTile(str(R.string.stat_duration), fmt(info.duration), Modifier.weight(1f))
    }
}

@Composable
fun Centered(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), Alignment.TopCenter) { Box(Modifier.widthIn(max = 640.dp).fillMaxSize()) { content() } }
}

@Composable
fun DownloadMenu(info: StreamInfo?, prefs: SharedPreferences, expanded: Boolean, onDismiss: () -> Unit, toast: (String) -> Unit) {
    val ctx = LocalContext.current
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) pending?.invoke() else toast(str(R.string.storage_denied))
        pending = null
    }
    fun run(action: () -> Unit) {
        if (Build.VERSION.SDK_INT <= 28 && ctx.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            pending = action
            launcher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else action()
    }
    DropdownMenu(expanded, onDismiss) {
        if (info == null) {
            DropdownMenuItem({ Text(str(R.string.loading_data)) }, {}, enabled = false)
        } else {
            val all = (info.videoStreams + info.videoOnlyStreams).filter { it.content != null }
            val audio = info.audioStreams.maxByOrNull { it.averageBitrate }
            all.distinctBy { it.height to it.isVideoOnly }.sortedByDescending { it.height }.forEach {
                DropdownMenuItem({ Text(if (it.isVideoOnly) str(R.string.stream_no_audio, it.height) else "${it.height}p") }, {
                    onDismiss()
                    run {
                        enqueue(ctx, prefs, it.content, info.name, it.format?.suffix ?: "mp4", Environment.DIRECTORY_MOVIES)
                        toast(str(R.string.download_started))
                    }
                })
            }
            if (audio != null) DropdownMenuItem({ Text(str(R.string.audio_only)) }, {
                onDismiss()
                run {
                    enqueue(ctx, prefs, audio.content, info.name, audio.format?.suffix ?: "m4a", Environment.DIRECTORY_MUSIC)
                    toast(str(R.string.download_started))
                }
            })
            if (all.isEmpty() && audio == null) DropdownMenuItem({ Text(str(R.string.streams_unavailable)) }, {}, enabled = false)
        }
    }
}
