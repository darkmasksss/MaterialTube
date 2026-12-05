package app.materialtube

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.withContext
import android.content.Context
import androidx.compose.runtime.mutableStateMapOf
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.ServiceList.YouTube
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs
import org.schabi.newpipe.extractor.kiosk.KioskInfo
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem

data class Item(
    val url: String, val name: String, val channel: String, val thumb: String?, val duration: Long,
    val time: Long = 0, val views: Long = -1, val channelUrl: String? = null, val isShort: Boolean = false,
    val avatar: String? = null
) {
    val short get() = isShort || duration in 1L..60L
}

fun itemOf(v: StreamInfo) = Item(v.url, v.name, v.uploaderName ?: "", v.thumbnails.firstOrNull()?.url, v.duration, 0, v.viewCount, v.uploaderUrl)

data class ChanPage(
    val desc: String, val subs: Long, val items: List<Item>, val name: String = "", val avatar: String? = null,
    val banner: String? = null, val shorts: List<Item> = emptyList()
)

object Feed {
    fun items(l: List<InfoItem>) = l.filterIsInstance<StreamInfoItem>().map {
        val av = bestAvatar(it.uploaderAvatars)
        Avatars.put(it.uploaderUrl, av)
        Item(it.url, it.name, it.uploaderName ?: "", it.thumbnails.firstOrNull()?.url, it.duration,
            it.uploadDate?.offsetDateTime()?.toEpochSecond() ?: 0, it.viewCount, it.uploaderUrl, it.isShortFormContent, av)
    }.distinctBy { it.url }

    private val homeCache = ConcurrentHashMap<Int, Pair<Long, List<Item>>>()

    fun cachedHome(t: Int): List<Item>? =
        homeCache[t]?.takeIf { System.currentTimeMillis() - it.first < 600_000 }?.second

    suspend fun home(t: Int, topicName: String): List<Item> =
        cachedHome(t) ?: (if (t == 0) forYou() else topic(topicName)).also { if (it.isNotEmpty()) homeCache[t] = System.currentTimeMillis() to it }

    suspend fun trending(): List<Item> = try {
        withContext(Dispatchers.IO) { items(KioskInfo.getInfo(YouTube, YouTube.kioskList.defaultKioskExtractor.url).relatedItems) }
    } catch (_: Exception) {
        search(Local.history.firstOrNull()?.channel ?: str(R.string.q_popular))
    }

    suspend fun topic(q: String) = search(q).filter { it.duration > 60 }

    suspend fun forYou(): List<Item> = coroutineScope {
        val q = (Local.history.map { it.channel } + Local.subs.map { it.name }).filter { it.isNotBlank() }.distinct().take(4)
            .ifEmpty { listOf(str(R.string.q_new), str(R.string.q_interesting)) }
        q.map { x -> async { try { search(x) } catch (_: Exception) { emptyList() } } }
            .awaitAll().flatten().distinctBy { it.url }.filter { it.duration > 60 }.shuffled()
    }

    private var shortsCache: List<Item>? = null

    suspend fun shorts(): List<Item> = shortsCache ?: run {
        val all = coroutineScope {
            val own = Local.subs.take(2).map { "${it.name} #shorts" }
            (listOf("#shorts", str(R.string.q_short_funny), str(R.string.q_short_music), str(R.string.q_short_animals)) + own)
                .map { x -> async { try { search(x) } catch (_: Exception) { emptyList() } } }
                .awaitAll().flatten().distinctBy { it.url }
        }
        val strict = all.filter { it.short }
        (if (strict.size >= 6) strict else all.filter { it.short || it.duration in 1L..180L }).shuffled()
    }.also { if (it.isNotEmpty()) shortsCache = it }

    var musicCache: List<Item> = emptyList(); private set

    suspend fun music(q: String): List<Item> = withContext(Dispatchers.IO) {
        val query = q.ifBlank { str(R.string.q_music_top) }
        val r = try {
            items(SearchInfo.getInfo(YouTube, YouTube.searchQHFactory.fromQuery(query, listOf(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS), "")).relatedItems)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            items(SearchInfo.getInfo(YouTube, YouTube.searchQHFactory.fromQuery("$query audio", listOf("videos"), "")).relatedItems).filter { it.duration > 60 }
        }
        if (q.isBlank() && r.isNotEmpty()) musicCache = r
        r
    }

    suspend fun searchChannels(q: String): List<Chan> = withContext(Dispatchers.IO) {
        SearchInfo.getInfo(YouTube, YouTube.searchQHFactory.fromQuery(q, listOf("channels"), "")).relatedItems
            .filterIsInstance<ChannelInfoItem>().map { Chan(it.url, it.name, it.thumbnails.firstOrNull()?.url) }
    }

    suspend fun search(q: String) = withContext(Dispatchers.IO) {
        items(SearchInfo.getInfo(YouTube, YouTube.searchQHFactory.fromQuery(q, listOf("videos"), "")).relatedItems)
    }

    private val chanCache = ConcurrentHashMap<String, Pair<Long, ChanPage>>()

    suspend fun channelFull(url: String, withShorts: Boolean = true): ChanPage {
        chanCache[url]?.takeIf { System.currentTimeMillis() - it.first < 300_000 && (it.second.shorts.isNotEmpty() || !withShorts) }
            ?.let { return it.second }
        val page = withContext(Dispatchers.IO) {
            val info = ChannelInfo.getInfo(YouTube, url)
            coroutineScope {
                val videos = async {
                    val tab = info.tabs.firstOrNull { ChannelTabs.VIDEOS in it.contentFilters }
                    if (tab == null) emptyList() else items(ChannelTabInfo.getInfo(YouTube, tab).relatedItems)
                        .map { if (it.channelUrl == null) it.copy(channelUrl = url) else it }
                }
                val shorts = async {
                    if (!withShorts) emptyList() else try {
                        val tab = info.tabs.firstOrNull { ChannelTabs.SHORTS in it.contentFilters }
                        if (tab == null) emptyList() else items(ChannelTabInfo.getInfo(YouTube, tab).relatedItems)
                            .map { it.copy(isShort = true, channelUrl = url, channel = it.channel.ifBlank { info.name ?: "" }) }
                    } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; emptyList() }
                }
                ChanPage(
                    info.description ?: "", info.subscriberCount, videos.await(), info.name ?: "",
                    info.avatars.firstOrNull()?.url, info.banners.firstOrNull()?.url, shorts.await()
                )
            }
        }
        Avatars.put(url, page.avatar)
        if (withShorts) chanCache[url] = System.currentTimeMillis() to page
        return page
    }

    private val infoCache = object : LinkedHashMap<String, Pair<Long, StreamInfo>>(32, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Pair<Long, StreamInfo>>?) = size > 24
    }

    suspend fun info(url: String): StreamInfo {
        synchronized(infoCache) { infoCache[url] }
            ?.takeIf { System.currentTimeMillis() - it.first < 1_200_000 }?.let { return it.second }
        val i = withContext(Dispatchers.IO) { StreamInfo.getInfo(url) }
        Avatars.put(i.uploaderUrl, bestAvatar(i.uploaderAvatars))
        synchronized(infoCache) { infoCache[url] = System.currentTimeMillis() to i }
        return i
    }

    fun forget(url: String) { synchronized(infoCache) { infoCache.remove(url) } }

    suspend fun channel(url: String): List<Item> = channelFull(url, withShorts = false).items

    private val cache = ConcurrentHashMap<String, Pair<Long, List<Item>>>()

    private suspend fun cached(url: String): List<Item> {
        val hit = cache[url]
        if (hit != null && System.currentTimeMillis() - hit.first < 600_000) return hit.second
        val r = try { withTimeout(15_000) { channel(url).take(6) } } catch (_: Exception) { return hit?.second ?: emptyList() }
        cache[url] = System.currentTimeMillis() to r
        return r
    }

    suspend fun subscriptions(l: List<Chan>, onPart: (List<Item>) -> Unit) {
        val gate = Semaphore(6)
        val all = mutableListOf<Item>()
        coroutineScope {
            l.map { c ->
                async {
                    val part = gate.withPermit { cached(c.url) }
                    synchronized(all) {
                        all.addAll(part)
                        onPart(all.sortedByDescending { it.time })
                    }
                }
            }.awaitAll()
        }
    }
}

fun bestAvatar(l: List<Image>?): String? {
    val ok = l?.filter { it.url.isNotBlank() } ?: return null
    if (ok.isEmpty()) return null
    return (ok.filter { it.height > 0 }.minByOrNull { kotlin.math.abs(it.height - 176) } ?: ok.first()).url
}

fun fixUrl(u: String?): String? = when {
    u.isNullOrBlank() -> null
    u.startsWith("//") -> "https:$u"
    u.startsWith("http://") -> "https://" + u.removePrefix("http://")
    else -> u
}

object Avatars {
    private val map = mutableStateMapOf<String, String>()
    private val tried = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val gate = Semaphore(3)
    private var prefs: android.content.SharedPreferences? = null

    @Synchronized
    fun init(c: Context) {
        if (prefs != null) return
        val p = c.applicationContext.getSharedPreferences("avatars", Context.MODE_PRIVATE)
        prefs = p
        p.all.forEach { (k, v) -> if (v is String && v.isNotBlank()) map[k] = v }
    }

    fun get(url: String?): String? = if (url.isNullOrBlank()) null else map[url]

    fun put(url: String?, avatar: String?) {
        val a = fixUrl(avatar) ?: return
        if (url.isNullOrBlank() || map[url] == a) return
        map[url] = a
        prefs?.edit()?.putString(url, a)?.apply()
    }

    suspend fun resolve(url: String) {
        if (url.isBlank() || map.containsKey(url) || !tried.add(url)) return
        try {
            gate.withPermit {
                val a = withContext(Dispatchers.IO) { bestAvatar(ChannelInfo.getInfo(YouTube, url).avatars) }
                put(url, a)
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) { tried.remove(url); throw e }
        }
    }
}
