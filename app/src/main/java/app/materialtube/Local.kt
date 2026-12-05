package app.materialtube

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject

data class Chan(val url: String, val name: String, val avatar: String?)

object Local {
    private lateinit var p: SharedPreferences
    val subs = mutableStateListOf<Chan>()
    val history = mutableStateListOf<Item>()
    val favs = mutableStateListOf<Item>()

    private fun rItem(o: JSONObject) = Item(o.getString("u"), o.getString("n"), o.getString("c"), o.optString("t").ifBlank { null }, o.getLong("d"), 0, o.optLong("v", -1), o.optString("cu").ifBlank { null })
    private fun wItem(i: Item) = JSONObject().put("u", i.url).put("n", i.name).put("c", i.channel).put("t", i.thumb ?: "").put("d", i.duration).put("v", i.views).put("cu", i.channelUrl ?: "")
    private fun rChan(o: JSONObject) = Chan(o.getString("u"), o.getString("n"), o.optString("a").ifBlank { null })
    private fun wChan(c: Chan) = JSONObject().put("u", c.url).put("n", c.name).put("a", c.avatar ?: "")

    private fun <T> load(k: String, f: (JSONObject) -> T): List<T> {
        val a = JSONArray(p.getString(k, "[]"))
        return (0 until a.length()).map { f(a.getJSONObject(it)) }
    }

    private fun <T> save(k: String, l: List<T>, f: (T) -> JSONObject) {
        p.edit().putString(k, JSONArray(l.map(f)).toString()).apply()
    }

    private var ready = false

    @Synchronized
    fun init(c: Context) {
        if (ready) return
        ready = true
        p = c.getSharedPreferences("local", Context.MODE_PRIVATE)
        subs.addAll(load("subs") { rChan(it) })
        history.addAll(load("history") { rItem(it) })
        favs.addAll(load("favs") { rItem(it) })
    }

    private fun saveSubs() = save("subs", subs.toList()) { wChan(it) }
    private fun saveHistory() = save("history", history.toList()) { wItem(it) }

    fun toggleSub(c: Chan) {
        if (!subs.removeAll { it.url == c.url }) subs.add(0, c)
        saveSubs()
    }

    fun toggleFav(i: Item) {
        if (!favs.removeAll { it.url == i.url }) favs.add(0, i)
        save("favs", favs.toList()) { wItem(it) }
    }

    fun addHistory(i: Item) {
        history.removeAll { it.url == i.url }
        history.add(0, i)
        while (history.size > 200) history.removeAt(history.lastIndex)
        saveHistory()
    }

    fun clearHistory() {
        history.clear()
        saveHistory()
    }
}
