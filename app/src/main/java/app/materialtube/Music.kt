package app.materialtube

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.media3.common.Player
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import android.content.Intent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.delay
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

@Composable
fun MusicRow(s: Item, current: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(Modifier.size(56.dp).clip(RoundedCornerShape(12.dp))) {
            AsyncImage(s.thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                s.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge,
                color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
            Text(s.channel, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(fmt(s.duration), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun MusicScreen(vs: VideoState, play: (Item, List<Item>) -> Unit, toast: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var q by rememberSaveable { mutableStateOf("") }
    var list by remember { mutableStateOf(Feed.musicCache) }
    var loading by remember { mutableStateOf(false) }

    fun load(query: String) {
        scope.launch {
            loading = true
            try { list = Feed.music(query) } catch (e: Exception) { toast(friendly(e.message)) }
            loading = false
        }
    }
    LaunchedEffect(Unit) { if (list.isEmpty()) load("") }

    val cur = if (vs.audioOnly) vs.info?.url?.let(::vid) else null
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).height(48.dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(start = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(MusicNoteIcon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Box(Modifier.weight(1f), Alignment.CenterStart) {
                if (q.isEmpty()) Text(str(R.string.search_music), color = MaterialTheme.colorScheme.onSurfaceVariant)
                BasicTextField(
                    q, { q = it }, Modifier.fillMaxWidth(), singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { load(q) })
                )
            }
            if (q.isNotEmpty()) IconButton({ q = ""; load("") }) { Icon(Icons.Default.Clear, str(R.string.clear)) }
            else IconButton({ load(q) }) { Icon(Icons.Default.Search, str(R.string.search)) }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
            items(list, key = { it.url }) { s -> MusicRow(s, cur != null && vid(s.url) == cur) { play(s, list) } }
        }
    }
}

@Composable
fun MusicPlayerScreen(vs: VideoState, onMinimize: () -> Unit, playMusic: (String) -> Unit) {
    val info = vs.info ?: return
    val p = vs.player
    val ctx = LocalContext.current
    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(0L) }
    var scrub by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(p) {
        while (true) {
            pos = p.currentPosition; dur = p.duration.coerceAtLeast(0L)
            delay(250)
        }
    }
    val cur = remember(info) { itemOf(info) }
    val fav = Local.favs.any { it.url == cur.url }
    val art = remember(info) { info.thumbnails.maxByOrNull { it.height }?.url ?: info.thumbnails.firstOrNull()?.url }
    val artist = (info.uploaderName ?: "").removeSuffix(" - Topic")
    val prev = vs.prevUrl()
    val next = vs.nextUrl()
    val frac = scrub ?: if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f
    val now = vid(info.url)
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f), MaterialTheme.colorScheme.surface))
        )
    ) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onMinimize) { Icon(Icons.Default.KeyboardArrowDown, str(R.string.minimize), Modifier.size(32.dp)) }
                    Text(
                        str(R.string.now_playing), Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.size(48.dp))
                }
            }
            item {
                Box(Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 12.dp), Alignment.Center) {
                    Box(
                        Modifier.widthIn(max = 380.dp).fillMaxWidth().aspectRatio(1f)
                            .shadow(18.dp, RoundedCornerShape(28.dp)).clip(RoundedCornerShape(28.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    ) {
                        AsyncImage(art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(info.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton({ Local.toggleFav(cur) }) {
                        Icon(if (fav) Icons.Default.Favorite else Icons.Default.FavoriteBorder, str(R.string.favorites),
                            tint = if (fav) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton({
                        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, info.url), null))
                    }) { Icon(Icons.Default.Share, str(R.string.share), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                    Slider(
                        frac, { scrub = it },
                        Modifier.fillMaxWidth(),
                        onValueChangeFinished = { scrub?.let { f -> if (dur > 0) { val t = (f * dur).toLong(); p.seekTo(t); pos = t } }; scrub = null }
                    )
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(clock(scrub?.let { (it * dur).toLong() } ?: pos), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(clock(dur), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton({ vs.toggleRepeat() }, Modifier.size(52.dp)) {
                        Icon(if (vs.repeatOne) RepeatOneIcon else RepeatIcon, str(R.string.repeat), Modifier.size(26.dp),
                            tint = if (vs.repeatOne) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton({ if (pos > 3000 || prev == null) { p.seekTo(0); pos = 0 } else playMusic(prev) }, Modifier.size(60.dp)) {
                        Icon(SkipPreviousIcon, str(R.string.prev_track), Modifier.size(36.dp))
                    }
                    FilledIconButton({
                        if (p.playbackState == Player.STATE_ENDED) { p.seekTo(0); p.playWhenReady = true } else p.playWhenReady = !p.playWhenReady
                    }, Modifier.size(76.dp)) {
                        if (vs.buffering && vs.error == null) CircularProgressIndicator(Modifier.size(34.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 3.dp)
                        else Icon(if (vs.playing) PauseIcon else Icons.Default.PlayArrow, null, Modifier.size(42.dp))
                    }
                    IconButton({ next?.let(playMusic) }, Modifier.size(60.dp), enabled = next != null) {
                        Icon(SkipNextIcon, str(R.string.next_track), Modifier.size(36.dp))
                    }
                    Spacer(Modifier.size(52.dp))
                }
            }
            vs.error?.let { e ->
                item {
                    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(str(R.string.playback_error, e), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        TextButton({ vs.retry() }) { Text(str(R.string.retry)) }
                    }
                }
            }
            if (vs.queue.size > 1) {
                item {
                    Text(str(R.string.up_next), Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                items(vs.queue, key = { it.url }) { s -> MusicRow(s, vid(s.url) == now) { playMusic(s.url) } }
            }
        }
    }
}
