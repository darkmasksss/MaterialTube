package app.materialtube

import android.content.Intent
import android.content.SharedPreferences
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import org.schabi.newpipe.extractor.MediaFormat
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MergingMediaSource
import coil.compose.AsyncImage
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.VideoStream

object Pip { var active by mutableStateOf(false) }

val PauseIcon: ImageVector by lazy {
    ImageVector.Builder("pause", 24.dp, 24.dp, 24f, 24f).path(fill = SolidColor(Color.Black)) {
        moveTo(6f, 19f); horizontalLineToRelative(4f); verticalLineTo(5f); horizontalLineTo(6f); close()
        moveTo(14f, 5f); verticalLineToRelative(14f); horizontalLineToRelative(4f); verticalLineTo(5f); close()
    }.build()
}

private val VID_RE = Regex("[?&]v=([\\w-]{11})")
fun vid(u: String): String = VID_RE.find(u)?.groupValues?.get(1) ?: u

@OptIn(UnstableApi::class)
@Stable
class VideoState(val player: ExoPlayer) {
    var info by mutableStateOf<StreamInfo?>(null); private set
    var minimized by mutableStateOf(false)
    var fullscreen by mutableStateOf(false)
    var sel by mutableStateOf<VideoStream?>(null); private set
    var opts by mutableStateOf<List<VideoStream>>(emptyList()); private set
    var tracks by mutableStateOf<List<ATrack>>(emptyList()); private set
    var track by mutableStateOf<ATrack?>(null); private set
    var audioOnly by mutableStateOf(false); private set
    var queue by mutableStateOf<List<Item>>(emptyList())
    var related by mutableStateOf<List<Item>>(emptyList()); private set
    var comments by mutableStateOf<Comments?>(null); private set
    var playing by mutableStateOf(false); private set
    var buffering by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var endedTick by mutableIntStateOf(0); private set
    var speed by mutableFloatStateOf(1f); private set
    var repeatOne by mutableStateOf(false); private set
    private val factory = mediaFactory()

    init {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_ENDED) endedTick++
                if (state == Player.STATE_READY) error = null
            }
            override fun onPlayerError(e: PlaybackException) { error = e.message ?: e.errorCodeName }
        })
    }

    fun start(i: StreamInfo, maxQuality: Int, music: Boolean = false) {
        audioOnly = music
        tracks = tracksOf(i.audioStreams)
        track = pickTrack(tracks, Cfg.audioLang)
        val all = if (music) emptyList() else (i.videoStreams + i.videoOnlyStreams).filter { it.content != null }
        val split = tracks.isNotEmpty()
        opts = all.sortedWith(
            compareByDescending<VideoStream> { it.height }
                .thenByDescending { it.isVideoOnly && split }
                .thenByDescending { it.format == MediaFormat.MPEG_4 }
        ).distinctBy { it.height }
        if (!music) queue = emptyList()
        related = if (music) queue else Feed.items(i.relatedItems)
        comments = if (music) null else Comments(i.url)
        speed = 1f; player.setPlaybackSpeed(1f)
        player.repeatMode = if (music && repeatOne) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        error = null
        minimized = false; fullscreen = false
        info = i
        if (music) { sel = null; prepare(0L) }
        else select(opts.firstOrNull { it.height <= maxQuality } ?: opts.firstOrNull(), keepPosition = false)
    }

    fun select(s: VideoStream?, keepPosition: Boolean = true) {
        val pos = if (keepPosition) player.currentPosition else 0L
        sel = s
        prepare(pos)
    }

    fun selectTrack(t: ATrack) {
        track = t
        Cfg.putAudioLang(if (t.original) "" else t.stream.audioLocale?.language ?: "")
        if (info != null) prepare(player.currentPosition)
    }

    @JvmName("applySpeed") fun setSpeed(v: Float) { speed = v; player.setPlaybackSpeed(v) }

    fun retry() { error = null; prepare(player.currentPosition) }

    private fun prepare(pos: Long) {
        val a = track?.stream
        val v = sel
        val meta = info?.let { i ->
            MediaMetadata.Builder().setTitle(i.name).setArtist((i.uploaderName ?: "").removeSuffix(" - Topic"))
                .setArtworkUri(i.thumbnails.maxByOrNull { it.height }?.url?.let(Uri::parse)).build()
        }
        fun item(u: String) = MediaItem.Builder().setUri(u).apply { meta?.let { setMediaMetadata(it) } }.build()
        val src = when {
            audioOnly -> a?.let { factory.createMediaSource(item(it.content)) }
            v == null -> null
            v.isVideoOnly && a != null -> MergingMediaSource(
                factory.createMediaSource(item(v.content)),
                factory.createMediaSource(MediaItem.fromUri(a.content))
            )
            else -> factory.createMediaSource(item(v.content))
        }
        if (src == null) { player.stop(); player.clearMediaItems(); return }
        player.setMediaSource(src); player.prepare(); player.seekTo(pos); player.playWhenReady = true
    }

    fun toggleRepeat() {
        repeatOne = !repeatOne
        player.repeatMode = if (repeatOne) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    }

    fun prevUrl(): String? {
        val cur = info?.url?.let(::vid) ?: return null
        val i = queue.indexOfFirst { vid(it.url) == cur }
        return if (i > 0) queue[i - 1].url else null
    }

    fun nextUrl(): String? {
        val cur = info?.url?.let(::vid) ?: return null
        val i = queue.indexOfFirst { vid(it.url) == cur }
        return if (i >= 0) queue.getOrNull(i + 1)?.url else null
    }

    fun close() {
        player.stop(); player.clearMediaItems()
        info = null; sel = null; opts = emptyList(); related = emptyList(); comments = null; minimized = false
        tracks = emptyList(); track = null; audioOnly = false; fullscreen = false; queue = emptyList(); error = null
    }
}

@Composable
fun CompactRow(v: Item, onClick: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onClick(v.url) }.padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(Modifier.width(150.dp).aspectRatio(16f / 9).clip(RoundedCornerShape(12.dp))) {
            AsyncImage(v.thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            DurationBadge(v.duration, Modifier.align(Alignment.BottomEnd).padding(4.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(v.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            val openChan = LocalOpenChannel.current
            val cu = v.channelUrl.orEmpty()
            Text(v.channel, Modifier.clip(RoundedCornerShape(6.dp)).clickable(enabled = cu.isNotBlank()) { openChan(Chan(cu, v.channel, null)) },
                maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            val m = meta(v)
            if (m.isNotEmpty()) Text(m, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun VideoScreen(
    vs: VideoState, prefs: SharedPreferences, open: (String) -> Unit, toast: (String) -> Unit,
    onPip: () -> Unit, playMusic: (String) -> Unit, onMinimize: () -> Unit
) {
    val info = vs.info ?: return
    val nextUrl = if (vs.audioOnly) vs.nextUrl() else null
    val onNext: (() -> Unit)? = nextUrl?.let { u -> { playMusic(u) } }
    if (vs.fullscreen && !vs.audioOnly) {
        VideoPlayer(vs, Modifier.fillMaxSize(), onMinimize, onPip, null)
        return
    }
    val pick: (String) -> Unit = if (vs.audioOnly) playMusic else open
    val ctx = LocalContext.current
    var settings by remember { mutableStateOf(false) }
    var dMenu by remember { mutableStateOf(false) }
    var more by remember(info) { mutableStateOf(false) }
    var sheet by remember(info) { mutableStateOf(false) }
    val desc = remember(info) { descText(info.description) }
    val chan = remember(info) { Chan(info.uploaderUrl ?: "", info.uploaderName ?: "", info.uploaderAvatars.firstOrNull()?.url) }
    val cur = remember(info) { itemOf(info) }
    val subbed = Local.subs.any { it.url == chan.url }
    val fav = Local.favs.any { it.url == cur.url }
    val comments = vs.comments

    val player: @Composable () -> Unit = {
        VideoPlayer(vs, Modifier.fillMaxWidth().aspectRatio(16f / 9), onMinimize, onPip, onNext)
    }

    val head: @Composable () -> Unit = {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { more = !more }) {
                Text(info.name, maxLines = if (more) 8 else 2, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                val line = listOf(
                    viewsText(info.viewCount),
                    ago(info.uploadDate?.offsetDateTime()?.toEpochSecond() ?: 0),
                    if (info.likeCount >= 0) str(R.string.likes_n, cnt(info.likeCount)) else ""
                ).filter { it.isNotBlank() }.joinToString(" · ")
                Text(line, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            AnimatedVisibility(more) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatsRow(info)
                    if (desc.isNotBlank()) LinkText(
                        info.description, Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow).padding(12.dp),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            val openChan = LocalOpenChannel.current
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(enabled = chan.url.isNotBlank()) { openChan(chan) },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                Avatar(chan, 36)
                Column(Modifier.weight(1f)) {
                    Text(chan.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                    if (info.uploaderSubscriberCount >= 0) Text(str(R.string.subs_short, cnt(info.uploaderSubscriberCount)),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                }
                if (chan.url.isNotBlank()) {
                    val pad = PaddingValues(horizontal = 16.dp)
                    if (subbed) FilledTonalButton({ Local.toggleSub(chan) }, Modifier.height(36.dp), contentPadding = pad) { Text(str(R.string.subscribed)) }
                    else Button({ Local.toggleSub(chan) }, Modifier.height(36.dp), contentPadding = pad) { Text(str(R.string.subscribe)) }
                }
            }
            if (vs.opts.isEmpty() && !vs.audioOnly) Text(str(R.string.stream_unavailable), style = MaterialTheme.typography.bodySmall)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!vs.audioOnly || vs.tracks.size > 1 || vs.speed != 1f) item {
                    AssistChip(onClick = { settings = true }, label = {
                        Text(listOfNotNull(
                            if (vs.audioOnly) null else vs.sel?.height?.let { "${it}p" },
                            if (vs.speed != 1f) speedLabel(vs.speed) else null
                        ).joinToString(" · ").ifEmpty { str(R.string.player_settings) }, maxLines = 1)
                    }, leadingIcon = { Icon(Icons.Default.Settings, null, Modifier.size(18.dp)) })
                }
                if (vs.tracks.size > 1) item {
                    AssistChip(onClick = { settings = true }, label = {
                        Text(vs.track?.name ?: str(R.string.audio_track), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 140.dp))
                    }, leadingIcon = { Icon(MusicNoteIcon, null, Modifier.size(18.dp)) })
                }
                item {
                    Box {
                        AssistChip(onClick = { dMenu = true }, label = { Text(str(R.string.download)) },
                            leadingIcon = { Icon(Icons.Default.KeyboardArrowDown, null, Modifier.size(18.dp)) })
                        DownloadMenu(info, prefs, dMenu, { dMenu = false }, toast)
                    }
                }
                item {
                    FilterChip(fav, { Local.toggleFav(cur) }, { Text(str(R.string.favorites)) },
                        leadingIcon = { Icon(if (fav) Icons.Default.Favorite else Icons.Default.FavoriteBorder, null, Modifier.size(18.dp)) })
                }
                item {
                    AssistChip(onClick = {
                        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_TEXT, info.url), null))
                    }, label = { Text(str(R.string.share)) }, leadingIcon = { Icon(Icons.Default.Share, null, Modifier.size(18.dp)) })
                }
            }
            if (settings) PlayerSettingsSheet(vs) { settings = false }
            if (comments != null) {
                LaunchedEffect(comments) { if (!comments.started) comments.load() }
                val first = comments.items.firstOrNull()
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .clickable { sheet = true }.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(str(R.string.comments), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    when {
                        first != null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Avatar(Chan(first.uploaderUrl.orEmpty(), first.uploaderName ?: "?", bestAvatar(first.uploaderAvatars)), 24)
                            Text(descText(first.commentText), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                        }
                        comments.disabled -> Text(str(R.string.comments_disabled), style = MaterialTheme.typography.bodySmall)
                        comments.started -> Text(str(R.string.no_comments), style = MaterialTheme.typography.bodySmall)
                        else -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
                if (sheet) CommentsSheet(comments) { sheet = false }
            }
        }
    }

    if (LocalConfiguration.current.screenWidthDp >= 720) {
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1.6f).fillMaxHeight().verticalScroll(rememberScrollState())) { player(); head() }
            LazyColumn(Modifier.weight(1f).fillMaxHeight()) { items(vs.related, key = { it.url }) { CompactRow(it, pick) } }
        }
    } else {
        Column(Modifier.fillMaxSize()) {
            player()
            LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(bottom = 16.dp)) {
                item { head() }
                items(vs.related, key = { it.url }) { CompactRow(it, pick) }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
fun MiniPlayer(vs: VideoState, onExpand: () -> Unit, modifier: Modifier = Modifier, onNext: ((String) -> Unit)? = null) {
    val info = vs.info ?: return
    val next = if (vs.audioOnly) vs.nextUrl() else null
    Surface(modifier.fillMaxWidth().clickable { onExpand() }, color = MaterialTheme.colorScheme.surfaceContainerHigh, tonalElevation = 3.dp) {
        Row(Modifier.height(60.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(106.dp).fillMaxHeight().background(Color.Black)) {
                if (vs.audioOnly) AsyncImage(info.thumbnails.firstOrNull()?.url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else PlayerSurface(vs.player, Modifier.fillMaxSize())
            }
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(info.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Text(info.uploaderName ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton({ vs.player.playWhenReady = !vs.player.playWhenReady }) {
                Icon(if (vs.playing) PauseIcon else Icons.Default.PlayArrow, null)
            }
            if (next != null && onNext != null) IconButton({ onNext(next) }) { Icon(SkipNextIcon, str(R.string.next_track)) }
            IconButton({ vs.close() }) { Icon(Icons.Default.Close, str(R.string.close)) }
        }
    }
}
