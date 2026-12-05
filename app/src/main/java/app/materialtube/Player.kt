package app.materialtube

import android.net.Uri
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import java.util.Locale

private fun glyph(name: String, d: String): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(addPathNodes(d), fill = SolidColor(Color.Black)).build()

val FullscreenIcon: ImageVector by lazy { glyph("fullscreen", "M7,14H5v5h5v-2H7v-3zM5,10h2V7h3V5H5v5zM17,17h-3v2h5v-5h-2v3zM14,5v2h3v3h2V5h-5z") }
val FullscreenExitIcon: ImageVector by lazy { glyph("fullscreen_exit", "M5,16h3v3h2v-5H5v2zM8,8H5v2h5V5H8v3zM14,19h2v-3h3v-2h-5v5zM16,8V5h-2v5h5V8h-3z") }
val PipIcon: ImageVector by lazy { glyph("pip", "M19,7h-8v6h8V7zM21,3H3C1.9,3 1,3.9 1,5v14c0,1.1 0.9,1.98 2,1.98h18c1.1,0 2,-0.88 2,-1.98V5C23,3.9 22.1,3 21,3zM21,19.01H3V4.98h18V19.01z") }
val MusicNoteIcon: ImageVector by lazy { glyph("music_note", "M12,3v10.55c-0.59,-0.34 -1.27,-0.55 -2,-0.55 -2.21,0 -4,1.79 -4,4s1.79,4 4,4 4,-1.79 4,-4V7h4V3h-6z") }
val SkipPreviousIcon: ImageVector by lazy { glyph("skip_previous", "M6,6h2v12H6zM9.5,12l8.5,6V6z") }
val RepeatIcon: ImageVector by lazy { glyph("repeat", "M7,7h10v3l4,-4 -4,-4v3H5v6h2V7zM17,17H7v-3l-4,4 4,4v-3h12v-6h-2v4z") }
val RepeatOneIcon: ImageVector by lazy { glyph("repeat_one", "M7,7h10v3l4,-4 -4,-4v3H5v6h2V7zM17,17H7v-3l-4,4 4,4v-3h12v-6h-2v4zM13,15V9h-1l-2,1v1h1.5v4H13z") }
val SkipNextIcon: ImageVector by lazy { glyph("skip_next", "M6,18l8.5,-6L6,6v12zM16,6v12h2V6h-2z") }

@OptIn(UnstableApi::class)
class ChunkedDataSource(private val inner: DataSource) : DataSource {
    private var direct = true
    private var spec: DataSpec? = null
    private var base: Uri? = null
    private var pos = 0L
    private var limit = Long.MAX_VALUE
    private var chunkStart = 0L
    private var chunkEnd = 0L
    private var chunkOpen = false
    override fun addTransferListener(transferListener: TransferListener) = inner.addTransferListener(transferListener)
    override fun open(dataSpec: DataSpec): Long {
        val u = dataSpec.uri
        direct = !(u.host ?: "").endsWith("googlevideo.com") || u.getQueryParameter("range") != null
        if (direct) return inner.open(dataSpec)
        spec = dataSpec
        base = u
        pos = dataSpec.position
        val clen = u.getQueryParameter("clen")?.toLongOrNull() ?: -1L
        limit = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() -> pos + dataSpec.length
            clen > 0 -> clen
            else -> Long.MAX_VALUE
        }
        chunkOpen = false
        openChunk()
        return if (limit == Long.MAX_VALUE) C.LENGTH_UNSET.toLong() else (limit - pos).coerceAtLeast(0L)
    }
    private fun openChunk() {
        val s = spec ?: return
        chunkStart = pos
        chunkEnd = minOf(limit, pos + CHUNK)
        val url = base!!.buildUpon().appendQueryParameter("range", "$pos-${chunkEnd - 1}").build()
        inner.open(s.buildUpon().setUri(url).setPosition(0).setLength(C.LENGTH_UNSET.toLong()).build())
        chunkOpen = true
    }
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (direct) return inner.read(buffer, offset, length)
        if (length == 0) return 0
        while (true) {
            if (pos >= limit) return C.RESULT_END_OF_INPUT
            if (!chunkOpen) openChunk()
            val n = inner.read(buffer, offset, length)
            if (n == C.RESULT_END_OF_INPUT) {
                inner.close()
                chunkOpen = false
                if (pos == chunkStart) return C.RESULT_END_OF_INPUT
                continue
            }
            pos += n
            return n
        }
    }
    override fun getUri(): Uri? = if (direct) inner.uri else base
    override fun getResponseHeaders(): Map<String, List<String>> = inner.responseHeaders
    override fun close() {
        try { if (direct || chunkOpen) inner.close() } finally { chunkOpen = false; spec = null; base = null }
    }
    companion object { const val CHUNK = 1_048_576L }
}

@OptIn(UnstableApi::class)
fun mediaFactory(): ProgressiveMediaSource.Factory = ProgressiveMediaSource.Factory(DataSource.Factory {
    ChunkedDataSource(
        DefaultHttpDataSource.Factory().setUserAgent(UA).setConnectTimeoutMs(10_000)
            .setReadTimeoutMs(15_000).setAllowCrossProtocolRedirects(true).createDataSource()
    )
})
data class ATrack(val id: String, val label: String, val stream: AudioStream, val original: Boolean, val name: String = label)
fun tracksOf(l: List<AudioStream>): List<ATrack> =
    l.filter { it.content != null }.groupBy { it.audioTrackId ?: "" }.values.map { g ->
        val s = g.maxByOrNull { it.averageBitrate }!!
        val orig = s.audioTrackType == AudioTrackType.ORIGINAL
        val lang = s.audioLocale?.getDisplayLanguage(Locale.getDefault())?.replaceFirstChar { it.uppercase() }?.takeIf { it.isNotBlank() }
        val name = s.audioTrackName?.takeIf { it.isNotBlank() } ?: lang ?: str(R.string.audio_track)
        val clean = if (orig) name.replace(Regex("(?i)\\s*[·(\\-]?\\s*original\\s*\\)?\\s*$"), "").trim().ifBlank { name } else name
        ATrack(s.audioTrackId ?: "", if (orig) "$clean · ${str(R.string.audio_original)}" else clean, s, orig, clean)
    }.sortedByDescending { it.original }
fun pickTrack(l: List<ATrack>, lang: String): ATrack? =
    (if (lang.isNotEmpty()) l.firstOrNull { !it.original && it.stream.audioLocale?.language == lang } else null)
        ?: l.firstOrNull { it.original } ?: l.firstOrNull()
private fun ratioOf(v: VideoSize): Float =
    if (v.width > 0 && v.height > 0) v.width * v.pixelWidthHeightRatio / v.height else 16f / 9f

@OptIn(UnstableApi::class)
@Composable
fun PlayerSurface(
    player: ExoPlayer, modifier: Modifier = Modifier, @Suppress("UNUSED_PARAMETER") controller: Boolean = false,
    cover: Boolean = false
) {
    var ratio by remember(player) { mutableFloatStateOf(ratioOf(player.videoSize)) }
    DisposableEffect(player) {
        val l = object : Player.Listener { override fun onVideoSizeChanged(videoSize: VideoSize) { ratio = ratioOf(videoSize) } }
        player.addListener(l)
        onDispose { player.removeListener(l) }
    }
    LaunchedEffect(player) {
        kotlinx.coroutines.delay(150)
        if (!player.isPlaying && player.playbackState == Player.STATE_READY) player.seekTo(player.currentPosition)
    }
    val factory: (android.content.Context) -> TextureView = { c -> TextureView(c).also { player.setVideoTextureView(it) } }
    val release: (TextureView) -> Unit = { player.clearVideoTextureView(it) }
    if (!cover) {
        Box(modifier, Alignment.Center) {
            AndroidView(factory = factory, modifier = Modifier.aspectRatio(ratio), onRelease = release)
        }
    } else {
        BoxWithConstraints(modifier.clipToBounds(), Alignment.Center) {
            val boxRatio = maxWidth / maxHeight
            val m = when {
                ratio >= 1f -> Modifier.aspectRatio(ratio)
                ratio > boxRatio -> Modifier.requiredHeight(maxHeight).requiredWidth(maxHeight * ratio)
                else -> Modifier.requiredWidth(maxWidth).requiredHeight(maxWidth / ratio)
            }
            AndroidView(factory = factory, modifier = m, onRelease = release)
        }
    }
}
fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
@Composable
private fun CtlButton(icon: ImageVector, desc: String, size: Dp = 44.dp, iconSize: Dp = 26.dp, onClick: () -> Unit) {
    Box(Modifier.size(size).clip(CircleShape).clickable(onClick = onClick), Alignment.Center) {
        Icon(icon, desc, Modifier.size(iconSize), tint = Color.White)
    }
}
fun speedLabel(v: Float): String = if (v % 1f == 0f) "${v.toInt()}×" else "$v×"

fun qualityTag(h: Int): String? = when {
    h >= 2160 -> "4K"
    h >= 1440 -> "2K"
    h >= 1080 -> "Full HD"
    h >= 720 -> "HD"
    else -> null
}

@Composable
private fun SheetSection(title: String, icon: ImageVector, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
        }
        content()
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlayerSettingsSheet(vs: VideoState, onDismiss: () -> Unit) {
    val check: @Composable () -> Unit = { Icon(Icons.Default.Check, null, Modifier.size(18.dp)) }
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), sheetMaxWidth = 560.dp) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp)
        ) {
            Text(str(R.string.player_settings), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            if (!vs.audioOnly && vs.opts.isNotEmpty()) SheetSection(str(R.string.quality), Icons.Default.PlayArrow) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    vs.opts.forEach { o ->
                        val sel = vs.sel?.height == o.height
                        FilterChip(sel, { vs.select(o); onDismiss() },
                            { Text("${o.height}p" + (qualityTag(o.height)?.let { " · $it" } ?: "")) },
                            leadingIcon = if (sel) check else null, shape = CircleShape)
                    }
                }
            }
            if (vs.tracks.size > 1) SheetSection(str(R.string.audio_track), MusicNoteIcon) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    vs.tracks.forEach { t ->
                        val sel = vs.track?.id == t.id
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                                .background(if (sel) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                                .clickable { vs.selectTrack(t); onDismiss() }.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(t.name, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyLarge, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
                            if (t.original) Text(str(R.string.audio_original), style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.weight(1f))
                            if (sel) Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                        }
                    }
                }
            }
            SheetSection(str(R.string.speed), Icons.Default.Refresh) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).forEach { s ->
                        val sel = vs.speed == s
                        FilterChip(sel, { vs.setSpeed(s); onDismiss() }, { Text(speedLabel(s)) },
                            leadingIcon = if (sel) check else null, shape = CircleShape)
                    }
                }
            }
        }
    }
}
@Composable
fun SeekBar(pos: Long, dur: Long, buffered: Long, scrub: Float?, onScrub: (Float?) -> Unit, onSeek: (Long) -> Unit, modifier: Modifier = Modifier) {
    val primary = MaterialTheme.colorScheme.primary
    val d by rememberUpdatedState(dur)
    val seek by rememberUpdatedState(onSeek)
    val scrubCb by rememberUpdatedState(onScrub)
    var w by remember { mutableIntStateOf(1) }
    val inset = with(LocalDensity.current) { 10.dp.toPx() }
    fun frac(x: Float) = ((x - inset) / (w - 2 * inset).coerceAtLeast(1f)).coerceIn(0f, 1f)
    val f = scrub ?: if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f
    Canvas(
        modifier.fillMaxWidth().height(32.dp).onSizeChanged { w = it.width }
            .pointerInput(Unit) { detectTapGestures { o -> seek((frac(o.x) * d).toLong()) } }
            .pointerInput(Unit) {
                var last = 0f
                detectHorizontalDragGestures(
                    onDragStart = { o -> last = frac(o.x); scrubCb(last) },
                    onDragEnd = { seek((last * d).toLong()); scrubCb(null) },
                    onDragCancel = { scrubCb(null) },
                    onHorizontalDrag = { change, _ -> change.consume(); last = frac(change.position.x); scrubCb(last) }
                )
            }
    ) {
        val cy = size.height / 2
        val x0 = inset
        val x1 = size.width - inset
        val tw = 3.dp.toPx()
        drawLine(Color(0x55FFFFFF), Offset(x0, cy), Offset(x1, cy), tw, StrokeCap.Round)
        val bf = if (dur > 0) (buffered.toFloat() / dur).coerceIn(0f, 1f) else 0f
        drawLine(Color(0x88FFFFFF), Offset(x0, cy), Offset(x0 + (x1 - x0) * bf, cy), tw, StrokeCap.Round)
        val xp = x0 + (x1 - x0) * f
        drawLine(primary, Offset(x0, cy), Offset(xp, cy), tw, StrokeCap.Round)
        drawCircle(primary, if (scrub != null) 9.dp.toPx() else 6.dp.toPx(), Offset(xp, cy))
    }
}
@OptIn(UnstableApi::class)
@Composable
fun VideoPlayer(vs: VideoState, modifier: Modifier, onMinimize: () -> Unit, onPip: () -> Unit, onNext: (() -> Unit)?) {
    val p = vs.player
    val view = LocalView.current
    var show by remember { mutableStateOf(true) }
    var scrub by remember { mutableStateOf<Float?>(null) }
    var menu by remember { mutableStateOf(false) }
    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(0L) }
    var buf by remember { mutableLongStateOf(0L) }
    var hint by remember { mutableStateOf("") }
    var hintFwd by remember { mutableStateOf(false) }
    var hintN by remember { mutableIntStateOf(0) }
    LaunchedEffect(p) {
        while (true) {
            pos = p.currentPosition; dur = p.duration.coerceAtLeast(0L); buf = p.bufferedPosition
            delay(250)
        }
    }
    LaunchedEffect(show, vs.playing, scrub, menu) { if (show && vs.playing && scrub == null && !menu) { delay(3000); show = false } }
    LaunchedEffect(hintN) { if (hintN > 0) { delay(700); hint = "" } }
    DisposableEffect(vs.playing, vs.audioOnly) {
        view.keepScreenOn = vs.playing && !vs.audioOnly
        onDispose { view.keepScreenOn = false }
    }
    Box(
        modifier.background(Color.Black).pointerInput(Unit) {
            detectTapGestures(
                onTap = { show = !show },
                onDoubleTap = { o ->
                    val fwd = o.x > size.width / 2
                    val max = if (p.duration > 0) p.duration else Long.MAX_VALUE
                    p.seekTo((p.currentPosition + if (fwd) 10_000 else -10_000).coerceIn(0L, max))
                    hint = if (fwd) "+10" else "−10"; hintFwd = fwd; hintN++
                }
            )
        }
    ) {
        if (vs.audioOnly) {
            AsyncImage(vs.info?.thumbnails?.firstOrNull()?.url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = 0.6f)
        } else {
            PlayerSurface(p, Modifier.fillMaxSize())
        }
        if (hint.isNotEmpty()) Text(
            hint, Modifier.align(if (hintFwd) Alignment.CenterEnd else Alignment.CenterStart).padding(horizontal = 40.dp)
                .clip(CircleShape).background(Color(0x99000000)).padding(horizontal = 14.dp, vertical = 8.dp),
            color = Color.White, style = MaterialTheme.typography.titleMedium
        )

        val err = vs.error
        if (err != null) {
            Column(
                Modifier.align(Alignment.Center).padding(24.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xCC000000)).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(str(R.string.playback_error, err), color = Color.White, style = MaterialTheme.typography.bodySmall)
                TextButton({ vs.retry() }) { Text(str(R.string.retry)) }
            }
        } else if (vs.buffering && !show) {
            CircularProgressIndicator(Modifier.align(Alignment.Center).size(40.dp), color = Color.White, strokeWidth = 3.dp)
        }
        if (menu) PlayerSettingsSheet(vs) { menu = false }
        AnimatedVisibility(show, Modifier.fillMaxSize(), enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize().background(Color(0x73000000))) {
                Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    CtlButton(Icons.Default.KeyboardArrowDown, str(if (vs.fullscreen) R.string.exit_fullscreen else R.string.minimize), iconSize = 32.dp) {
                        if (vs.fullscreen) vs.fullscreen = false else onMinimize()
                    }
                    Spacer(Modifier.weight(1f))
                    if (!vs.audioOnly) CtlButton(PipIcon, str(R.string.pip)) { onPip() }
                    CtlButton(Icons.Default.Settings, str(R.string.player_settings)) { menu = true }
                    if (!vs.audioOnly) CtlButton(if (vs.fullscreen) FullscreenExitIcon else FullscreenIcon,
                        str(if (vs.fullscreen) R.string.exit_fullscreen else R.string.fullscreen)) { vs.fullscreen = !vs.fullscreen }
                }
                Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(64.dp).clip(CircleShape).background(Color(0x99000000)).clickable {
                            if (p.playbackState == Player.STATE_ENDED) { p.seekTo(0); p.playWhenReady = true } else p.playWhenReady = !p.playWhenReady
                        },
                        Alignment.Center
                    ) {
                        if (vs.buffering && err == null) CircularProgressIndicator(Modifier.size(32.dp), color = Color.White, strokeWidth = 3.dp)
                        else Icon(if (vs.playing) PauseIcon else Icons.Default.PlayArrow, null, Modifier.size(40.dp), tint = Color.White)
                    }
                    if (onNext != null) CtlButton(SkipNextIcon, str(R.string.next_track), size = 52.dp, iconSize = 32.dp) { onNext() }
                }
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 2.dp)) {
                    Text(
                        "${clock(scrub?.let { (it * dur).toLong() } ?: pos)} / ${clock(dur)}", Modifier.padding(start = 6.dp),
                        color = Color.White, style = MaterialTheme.typography.labelMedium
                    )
                    SeekBar(pos, dur, buf, scrub, { scrub = it }, { p.seekTo(it); pos = it })
                }
            }
        }
    }
}
