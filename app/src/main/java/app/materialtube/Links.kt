package app.materialtube

import android.net.Uri
import android.text.Html
import android.text.Spanned
import android.text.style.URLSpan
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import org.schabi.newpipe.extractor.stream.Description

val LocalOpenChannel = staticCompositionLocalOf<(Chan) -> Unit> { {} }

val LocalOpenShorts = staticCompositionLocalOf<(List<Item>, String) -> Unit> { { _, _ -> } }

val LocalOpenLink = staticCompositionLocalOf<(String) -> Unit> { {} }

private val URL_RE = Regex("""(?:https?://|www\.)[^\s<>"]+""")
private val TRAIL = ".,;:!?)]»\"'…"
private val VIDEO_RE = Regex("""(?:youtube\.com/(?:watch\?(?:[^#\s]*&)?v=|shorts/|live/|embed/)|youtu\.be/)([\w-]{11})""")
private val CHAN_RE = Regex("""youtube\.com/(@[^/?#\s]+|channel/[\w-]+|c/[^/?#\s]+|user/[^/?#\s]+)""")

sealed interface LinkTarget {
    data class Video(val url: String) : LinkTarget
    data class Channel(val chan: Chan) : LinkTarget
    data class Web(val url: String) : LinkTarget
}

private fun unwrap(u: String): String {
    if ("youtube.com/redirect" !in u) return u
    return try { Uri.parse(u).getQueryParameter("q") ?: u } catch (_: Exception) { u }
}

fun classifyLink(raw: String): LinkTarget {
    val u = unwrap(raw.trim())
    VIDEO_RE.find(u)?.let { return LinkTarget.Video("https://www.youtube.com/watch?v=${it.groupValues[1]}") }
    CHAN_RE.find(u)?.let { return LinkTarget.Channel(Chan(u, it.groupValues[1].substringAfter('/'), null)) }
    return LinkTarget.Web(u)
}

fun buildLinked(d: Any?, color: Color, open: (String) -> Unit): androidx.compose.ui.text.AnnotatedString {
    val (raw, html) = when (d) {
        null -> return androidx.compose.ui.text.AnnotatedString("")
        is Description -> d.content.orEmpty() to (d.type == Description.HTML)
        is String -> d to ("<" in d && ">" in d)
        else -> d.toString() to false
    }
    val sp: CharSequence = if (html) Html.fromHtml(raw.replace("\n", "<br>"), Html.FROM_HTML_MODE_LEGACY) else raw
    val full = sp.toString()
    val a = full.indexOfFirst { !it.isWhitespace() }
    if (a < 0) return androidx.compose.ui.text.AnnotatedString("")
    val b = full.indexOfLast { !it.isWhitespace() } + 1
    val text = full.substring(a, b)

    val ranges = mutableListOf<Triple<Int, Int, String>>()
    (sp as? Spanned)?.getSpans(0, sp.length, URLSpan::class.java)?.forEach { s ->
        val st = (sp.getSpanStart(s) - a).coerceAtLeast(0)
        val en = (sp.getSpanEnd(s) - a).coerceAtMost(text.length)
        val url = s.url
        if (en > st && !url.isNullOrBlank()) ranges += Triple(st, en, url)
    }
    URL_RE.findAll(text).forEach { m ->
        val st = m.range.first
        var en = m.range.last + 1
        while (en > st && text[en - 1] in TRAIL) en--
        if (en <= st) return@forEach
        if (ranges.any { it.first < en && st < it.second }) return@forEach
        val t = text.substring(st, en)
        ranges += Triple(st, en, if (t.startsWith("www.")) "https://$t" else t)
    }
    return buildAnnotatedString {
        append(text)
        ranges.forEach { (s, e, url) ->
            addLink(
                LinkAnnotation.Clickable(url, TextLinkStyles(SpanStyle(color = color, textDecoration = TextDecoration.Underline))) { open(url) },
                s, e
            )
        }
    }
}

@Composable
fun LinkText(
    d: Any?, modifier: Modifier = Modifier, style: TextStyle = LocalTextStyle.current,
    maxLines: Int = Int.MAX_VALUE, overflow: TextOverflow = TextOverflow.Clip, color: Color = Color.Unspecified
) {
    val open = rememberUpdatedState(LocalOpenLink.current)
    val lc = MaterialTheme.colorScheme.primary
    val text = remember(d, lc) { buildLinked(d, lc) { open.value(it) } }
    Text(text, modifier, color = color, maxLines = maxLines, overflow = overflow, style = style)
}
