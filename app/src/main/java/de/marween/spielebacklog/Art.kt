package de.marween.spielebacklog

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Cover und deutsche Kurzbeschreibung aus dem Steam-Shop (ohne Schlüssel).
 * Fast alle PS5- und VR-Spiele gibt es auch auf Steam – dort gibt es Hochformat-Cover
 * und Beschreibungen auf Deutsch. Ergebnisse werden auf dem Handy gemerkt.
 */
object Art {
    data class Info(val cover: String, val text: String, val steamId: String)

    private val mem = ConcurrentHashMap<String, Info>()
    private val sem = Semaphore(4)
    private var prefs: SharedPreferences? = null
    private val EMPTY = Info("", "", "")

    fun init(c: Context) {
        if (prefs == null) prefs = c.getSharedPreferences("art", Context.MODE_PRIVATE)
    }

    /** Hochformat-Cover, mit Querformat-Bild als Ersatz (Trennzeichen „|“, siehe Cover()). */
    fun steamCover(id: String, header: String = "") =
        "https://cdn.cloudflare.steamstatic.com/steam/apps/$id/library_600x900.jpg|" +
            header.ifBlank { "https://cdn.cloudflare.steamstatic.com/steam/apps/$id/header.jpg" }

    private fun norm(s: String) = s.lowercase()
        .replace(Regex("[™®©:'’\\-–—.,!?&]"), " ")
        .replace(Regex("\\b(vr|the|edition|remastered|deluxe)\\b"), " ")
        .replace(Regex("\\s+"), " ").trim()

    private suspend fun search(title: String): String? {
        val url = "https://store.steampowered.com/api/storesearch/?l=german&cc=DE&term=" + Net.enc(title)
        val items = JSONObject(Net.get(url, "application/json", ua = Net.BROWSER_UA)).optJSONArray("items") ?: return null
        val want = norm(title)
        var best: String? = null
        for (i in 0 until items.length()) {
            val o = items.getJSONObject(i)
            if (o.optString("type") != "app") continue
            val n = norm(o.optString("name"))
            if (n == want) return o.optString("id")
            if (best == null && want.length >= 4 && (n.startsWith(want) || want.startsWith(n)) &&
                kotlin.math.abs(n.length - want.length) <= 12) best = o.optString("id")
        }
        return best
    }

    private suspend fun details(id: String): Info {
        val url = "https://store.steampowered.com/api/appdetails?l=german&cc=de&appids=$id"
        val root = JSONObject(Net.get(url, "application/json", ua = Net.BROWSER_UA)).optJSONObject(id) ?: return Info(steamCover(id), "", id)
        val d = root.optJSONObject("data") ?: return Info(steamCover(id), "", id)
        val text = News.clean(d.optString("short_description"))
        return Info(steamCover(id, d.optString("header_image")), text, id)
    }

    fun cached(key: String): Info? = mem[key] ?: prefs?.getString(key, null)?.let { s ->
        runCatching {
            val o = JSONObject(s)
            // Leere Ergebnisse nach 7 Tagen erneut versuchen
            if (o.optString("cover").isBlank() && System.currentTimeMillis() - o.optLong("at") > 7 * 86400_000L) null
            else Info(o.optString("cover"), o.optString("text"), o.optString("steam")).also { mem[key] = it }
        }.getOrNull()
    }

    private fun store(key: String, i: Info) {
        mem[key] = i
        prefs?.edit()?.putString(key, JSONObject().apply {
            put("cover", i.cover); put("text", i.text); put("steam", i.steamId); put("at", System.currentTimeMillis())
        }.toString())?.apply()
    }

    /** Liefert Cover/Text zu einem Spiel – über die Steam-ID aus Wikidata oder per Namenssuche. */
    suspend fun find(key: String, title: String, steamId: String = ""): Info {
        cached(key)?.let { return it }
        return sem.withPermit {
            cached(key)?.let { return@withPermit it }
            val info = runCatching {
                val id = steamId.ifBlank { search(title) ?: "" }
                if (id.isBlank()) EMPTY else details(id)
            }.getOrElse { return@withPermit EMPTY } // Netzfehler: nicht merken
            store(key, info)
            info
        }
    }

    suspend fun forHit(h: Hit): Info = find(h.wd.ifBlank { "t:" + h.title.lowercase() }, h.title, h.steam)
}
