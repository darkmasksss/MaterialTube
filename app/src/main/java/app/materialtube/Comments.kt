package app.materialtube

import android.text.Html
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.comments.CommentsInfo
import org.schabi.newpipe.extractor.comments.CommentsInfoItem
import org.schabi.newpipe.extractor.stream.Description

fun descText(d: Any?): String {
    val (raw, html) = when (d) {
        null -> return ""
        is Description -> d.content.orEmpty() to (d.type == Description.HTML)
        is String -> d to ("<" in d && ">" in d)
        else -> d.toString() to false
    }
    if (!html) return raw.trim()
    return Html.fromHtml(raw.replace("\n", "<br>"), Html.FROM_HTML_MODE_LEGACY).toString().trim()
}

@Stable
class Comments(private val url: String) {
    val items = mutableStateListOf<CommentsInfoItem>()
    var loading by mutableStateOf(false); private set
    var disabled by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var started by mutableStateOf(false); private set
    private var info: CommentsInfo? = null
    private var next: Page? = null
    val hasMore get() = next != null

    private suspend fun fetch(): CommentsInfo = withContext(Dispatchers.IO) { CommentsInfo.getInfo(canon(url)) }

    fun reset() {
        info = null; next = null; items.clear()
        started = false; disabled = false; error = null
    }

    suspend fun load() {
        if (loading) return
        loading = true; error = null
        try {
            if (info == null) {
                var ci = fetch()
                if (!ci.isCommentsDisabled && ci.relatedItems.isEmpty() && ci.nextPage == null) {
                    kotlinx.coroutines.delay(700)
                    ci = fetch()
                }
                info = ci
                disabled = ci.isCommentsDisabled
                next = ci.nextPage
                items.addAll(ci.relatedItems)
                var guard = 0
                while (!disabled && items.isEmpty() && guard++ < 3) {
                    val pg = next ?: break
                    val r = withContext(Dispatchers.IO) { CommentsInfo.getMoreItems(ci, pg) }
                    next = r.nextPage
                    items.addAll(r.items)
                }
                if (!disabled && items.isEmpty() && ci.errors.isNotEmpty()) {
                    info = null
                    error = friendly(ci.errors.first().message)
                } else started = true
            } else {
                val ci = info ?: return
                val pg = next ?: return
                val r = withContext(Dispatchers.IO) { CommentsInfo.getMoreItems(ci, pg) }
                next = r.nextPage
                items.addAll(r.items)
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            error = friendly(e.message)
        } finally {
            loading = false
        }
    }
}

private val CID_RE = Regex("(?:[?&]v=|/shorts/|youtu\\.be/)([\\w-]{11})")
private fun canon(u: String): String = CID_RE.find(u)?.groupValues?.get(1)?.let { "https://www.youtube.com/watch?v=$it" } ?: u

@Composable
fun CommentRow(c: CommentsInfoItem) {
    var more by remember { mutableStateOf(false) }
    val author = Chan(c.uploaderUrl.orEmpty(), c.uploaderName ?: "?", bestAvatar(c.uploaderAvatars))
    val openChan = LocalOpenChannel.current
    val canOpen = author.url.isNotBlank()
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.clip(CircleShape).clickable(enabled = canOpen) { openChan(author) }) { Avatar(author, 32) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val head = listOfNotNull(
                c.uploaderName,
                c.textualUploadDate?.takeIf { it.isNotBlank() },
                if (c.isPinned) str(R.string.pinned) else null
            ).joinToString(" · ")
            Text(head, Modifier.clip(RoundedCornerShape(6.dp)).clickable(enabled = canOpen) { openChan(author) },
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            LinkText(c.commentText, Modifier.clickable { more = !more },
                maxLines = if (more) 100 else 5, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            if (c.likeCount > 0) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Default.ThumbUp, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(cnt(c.likeCount.toLong()), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun CommentsList(c: Comments, modifier: Modifier = Modifier) {
    LaunchedEffect(c) { if (!c.started && c.items.isEmpty()) c.load() }
    LazyColumn(modifier, contentPadding = PaddingValues(bottom = 24.dp)) {
        itemsIndexed(c.items) { _, it -> CommentRow(it) }
        item {
            Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) {
                val scope = rememberCoroutineScope()
                when {
                    c.loading -> CircularProgressIndicator(Modifier.size(28.dp))
                    c.error != null -> TextButton({ scope.launch { c.load() } }) { Text(c.error ?: "") }
                    c.disabled -> Text(str(R.string.comments_disabled), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    c.items.isEmpty() && c.started -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(str(R.string.no_comments), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton({ c.reset(); scope.launch { c.load() } }) { Text(str(R.string.retry)) }
                    }
                    c.hasMore -> TextButton({ scope.launch { c.load() } }) { Text(str(R.string.load_more)) }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommentsSheet(c: Comments, onDismiss: () -> Unit) {
    val openChan = LocalOpenChannel.current
    val openLink = LocalOpenLink.current
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        CompositionLocalProvider(
            LocalOpenChannel provides { ch -> onDismiss(); openChan(ch) },
            LocalOpenLink provides { u -> onDismiss(); openLink(u) }
        ) {
            Text(str(R.string.comments), Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            HorizontalDivider()
            CommentsList(c, Modifier.fillMaxWidth().heightIn(max = 560.dp))
        }
    }
}
