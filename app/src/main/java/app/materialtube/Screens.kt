package app.materialtube

import androidx.activity.compose.BackHandler
import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

@Composable
fun Avatar(c: Chan, size: Int = 56) {
    var failed by remember(c.avatar) { mutableStateOf(false) }
    val own = if (failed) null else fixUrl(c.avatar)
    val src = own ?: Avatars.get(c.url)
    LaunchedEffect(c.url, own) { if (own == null && c.url.isNotBlank()) Avatars.resolve(c.url) }
    Box(Modifier.size(size.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), Alignment.Center) {
        Text(c.name.trim().take(1).uppercase(), color = MaterialTheme.colorScheme.onPrimaryContainer,
            fontSize = (size * 0.4f).sp)
        if (src != null) AsyncImage(src, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
            onError = { if (own != null) failed = true })
    }
}

@Composable
fun ChannelRow(l: List<Chan>, onClick: (Chan) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(l) { c ->
            Column(Modifier.width(72.dp).clickable { onClick(c) }, horizontalAlignment = Alignment.CenterHorizontally) {
                Avatar(c, 64)
                Text(c.name, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
fun ChannelScreen(c: Chan, open: (String) -> Unit, backEnabled: Boolean = true, back: () -> Unit) {
    var page by remember(c.url) { mutableStateOf<ChanPage?>(null) }
    LaunchedEffect(c.url) {
        page = try { Feed.channelFull(c.url) } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            ChanPage("", -1, emptyList())
        }
    }
    BackHandler(backEnabled, onBack = back)
    val p = page
    Box(Modifier.fillMaxSize()) {
        if (p == null) CircularProgressIndicator(Modifier.align(Alignment.Center)) else ChannelContent(c, p, open)
        Box(
            Modifier.padding(8.dp).size(40.dp).clip(CircleShape).background(Color(0x66000000)).clickable(onClick = back),
            Alignment.Center
        ) { Icon(Icons.Default.ArrowBack, str(R.string.back), tint = Color.White) }
    }
}

@Composable
private fun ChannelContent(c: Chan, p: ChanPage, open: (String) -> Unit) {
    val ch = c.copy(name = p.name.ifBlank { c.name }, avatar = c.avatar ?: p.avatar)
    val openShorts = LocalOpenShorts.current
    val subbed = Local.subs.any { it.url == ch.url }
    var tab by remember(c.url) { mutableIntStateOf(0) }
    var more by remember(c.url) { mutableStateOf(false) }
    val full: (LazyGridItemSpanScope.() -> GridItemSpan) = { GridItemSpan(maxLineSpan) }
    val shortsTab = tab == 1 && p.shorts.isNotEmpty()
    LazyVerticalGrid(
        GridCells.Adaptive(if (shortsTab) 120.dp else 300.dp), Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(if (shortsTab) 8.dp else 20.dp),
        horizontalArrangement = Arrangement.spacedBy(if (shortsTab) 8.dp else 16.dp)
    ) {
        item(span = full) {
            Column {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 5.5f)) {
                    if (p.banner != null) AsyncImage(p.banner, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else Box(Modifier.fillMaxSize().background(Brush.linearGradient(
                        listOf(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.tertiaryContainer))))
                }
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.fillMaxWidth().height(48.dp).wrapContentHeight(Alignment.Top, unbounded = true)) {
                        Box(
                            Modifier.align(Alignment.TopStart).offset(y = (-44).dp).size(96.dp).clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surface), Alignment.Center
                        ) { Avatar(ch, 88) }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(ch.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        if (p.subs >= 0) Text(str(R.string.subscribers_n, cnt(p.subs)), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (subbed) FilledTonalButton({ Local.toggleSub(ch) }, Modifier.fillMaxWidth().height(44.dp)) { Text(str(R.string.unsubscribe)) }
                    else Button({ Local.toggleSub(ch) }, Modifier.fillMaxWidth().height(44.dp)) { Text(str(R.string.subscribe)) }
                    if (p.desc.isNotBlank()) LinkText(
                        p.desc, Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow).clickable { more = !more }.padding(14.dp),
                        maxLines = if (more) 60 else 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium
                    )
                    if (p.shorts.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(tab == 0, { tab = 0 }, { Text(str(R.string.tab_videos)) }, shape = CircleShape)
                        FilterChip(tab == 1, { tab = 1 }, { Text("Shorts") }, shape = CircleShape)
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }
        }
        when {
            shortsTab -> items(p.shorts, key = { "s" + it.url }) { s ->
                ShortTile(s, Modifier.padding(horizontal = 4.dp)) { openShorts(p.shorts, it) }
            }
            p.items.isEmpty() -> item(span = full) { Text(str(R.string.empty), Modifier.padding(16.dp)) }
            else -> items(p.items, key = { it.url }) { VideoRow(it, open) }
        }
    }
}

@Composable
fun Subs(open: (String) -> Unit) {
    var chan by remember { mutableStateOf<Chan?>(null) }
    var feed by remember { mutableStateOf<List<Item>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    val n = Local.subs.size
    LaunchedEffect(n) {
        feed = emptyList()
        if (n > 0) {
            loading = true
            Feed.subscriptions(Local.subs.toList()) { feed = it }
            loading = false
        }
    }
    val ch = chan
    if (ch != null) {
        ChannelScreen(ch, open) { chan = null }
    } else {
        VideoList(feed, {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(Local.subs.toList()) { c ->
                        Column(Modifier.width(64.dp).clickable { chan = c }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Avatar(c)
                            Text(c.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                else if (n == 0) Text(str(R.string.no_subs))
                else if (feed.isEmpty()) Text(str(R.string.no_new_videos))
            }
        }, open)
    }
}

@Composable
fun Library(prefs: SharedPreferences, open: (String) -> Unit) {
    var t by remember { mutableIntStateOf(0) }
    Column {
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { FilterChip(t == 0, { t = 0 }, { Text(str(R.string.history)) }) }
            item { FilterChip(t == 1, { t = 1 }, { Text(str(R.string.favorites)) }) }
            item { FilterChip(t == 2, { t = 2 }, { Text(str(R.string.downloads)) }) }
            if (t == 0 && Local.history.isNotEmpty()) item { TextButton({ Local.clearHistory() }) { Text(str(R.string.clear)) } }
        }
        if (t == 2) Downloads(prefs) else VideoList(if (t == 0) Local.history else Local.favs, null, open)
    }
}
