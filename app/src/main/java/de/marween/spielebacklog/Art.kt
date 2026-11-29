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
    data class Info(val cover: String, val text: String, val steamId: String, val trailer: String = "")

    /** Gleicher Schlüssel für Treffer und Bibliotheks-Spiele */
    fun keyFor(wd: String, title: String) = wd.ifBlank { "t:" + title.lowercase().replace(Regex("[^a-z0-9]+"), "") }

    private val mem = ConcurrentHashMap<String, Info>()
    private val sem = Semaphore(4)
    private var prefs: SharedPreferences? = null
    private val EMPTY = Info("", "", "")

    fun init(c: Context) {
        if (prefs == null) {
            c.deleteSharedPreferences("art") // alte Ergebnisse ohne Seiten-/Wikipedia-Suche
            c.deleteSharedPreferences("art2") // ohne Trailer
            prefs = c.getSharedPreferences("art3", Context.MODE_PRIVATE)
        }
    }

    /** Hochformat-Cover, mit Querformat-Bild als Ersatz (Trennzeichen „|“, siehe Cover()). */
    fun steamCover(id: String, header: String = "") =
        "https://cdn.cloudflare.steamstatic.com/steam/apps/$id/library_600x900.jpg|" +
            header.ifBlank { "https://cdn.cloudflare.steamstatic.com/steam/apps/$id/header.jpg" }

    private fun norm(s: String) = s.lowercase()
        .replace(Regex("[™®©:'’\\-–—.,!?&+/()\\[\\]]"), " ")
        .replace(Regex("\\b(vr|the|a|an|and|of|edition|remastered|deluxe|definitive|psvr2|ps vr2|quest)\\b"), " ")
        .replace(Regex("\\s+"), " ").trim()

    /** Ähnlichkeit zweier Namen (0..1) über gemeinsame Wörter */
    private fun similar(a: String, b: String): Double {
        val x = norm(a).split(' ').filter { it.isNotBlank() }.toSet()
        val y = norm(b).split(' ').filter { it.isNotBlank() }.toSet()
        if (x.isEmpty() || y.isEmpty()) return 0.0
        return (x intersect y).size.toDouble() / (x union y).size
    }

    private suspend fun search(title: String): String? {
        val url = "https://store.steampowered.com/api/storesearch/?l=german&cc=DE&term=" + Net.enc(title)
        val items = JSONObject(Net.get(url, "application/json", ua = Net.BROWSER_UA)).optJSONArray("items") ?: return null
        val want = norm(title)
        var best: String? = null
        var bestScore = 0.0
        for (i in 0 until items.length()) {
            val o = items.getJSONObject(i)
            if (o.optString("type") != "app") continue
            val name = o.optString("name")
            val n = norm(name)
            if (n == want) return o.optString("id")
            val score = when {
                want.length >= 4 && (n.startsWith(want) || want.startsWith(n)) && kotlin.math.abs(n.length - want.length) <= 14 -> 0.9
                else -> similar(name, title)
            }
            if (score > bestScore) { bestScore = score; best = o.optString("id") }
        }
        return if (bestScore >= 0.75) best else null
    }

    private suspend fun details(id: String): Info {
        val url = "https://store.steampowered.com/api/appdetails?l=german&cc=de&appids=$id"
        val root = JSONObject(Net.get(url, "application/json", ua = Net.BROWSER_UA)).optJSONObject(id) ?: return Info(steamCover(id), "", id)
        val d = root.optJSONObject("data") ?: return Info(steamCover(id), "", id)
        val text = News.clean(d.optString("short_description"))
        // Offizieller Trailer aus dem Steam-Shop (bevorzugt der als „highlight“ markierte)
        val movies = d.optJSONArray("movies")
        var trailer = ""
        if (movies != null) {
            val list = (0 until movies.length()).map { movies.getJSONObject(it) }
            val m = list.firstOrNull { it.optBoolean("highlight") } ?: list.firstOrNull()
            if (m != null) {
                trailer = m.optJSONObject("mp4")?.let { it.optString("max").ifBlank { it.optString("480") } }
                    ?: m.optJSONObject("webm")?.let { it.optString("max").ifBlank { it.optString("480") } }
                    ?: ""
                if (trailer.isBlank()) trailer = m.optString("hls_h264")
            }
        }
        return Info(steamCover(id, d.optString("header_image")), text, id, trailer.replace("http://", "https://"))
    }

    /** Steam: (schon erschienen?, Datumstext auf Englisch wie „Dec 5, 2026“ / „Q1 2027“) */
    suspend fun steamRelease(id: String): Pair<Boolean, String>? {
        val url = "https://store.steampowered.com/api/appdetails?l=english&cc=us&filters=release_date&appids=$id"
        val d = JSONObject(Net.get(url, "application/json", ua = Net.BROWSER_UA)).optJSONObject(id)?.optJSONObject("data") ?: return null
        val r = d.optJSONObject("release_date") ?: return null
        return !r.optBoolean("coming_soon", true) to r.optString("date")
    }

    fun cached(key: String): Info? = mem[key] ?: prefs?.getString(key, null)?.let { s ->
        runCatching {
            val o = JSONObject(s)
            // Leere Ergebnisse nach 7 Tagen erneut versuchen
            if (o.optString("cover").isBlank() && System.currentTimeMillis() - o.optLong("at") > 7 * 86400_000L) null
            else Info(o.optString("cover"), o.optString("text"), o.optString("steam"), o.optString("trailer")).also { mem[key] = it }
        }.getOrNull()
    }

    private fun store(key: String, i: Info) {
        mem[key] = i
        prefs?.edit()?.putString(key, JSONObject().apply {
            put("cover", i.cover); put("text", i.text); put("steam", i.steamId); put("trailer", i.trailer); put("at", System.currentTimeMillis())
        }.toString())?.apply()
    }

    /** og:image / og:description einer Shop- oder Artikelseite (Meta Store, itch.io, UploadVR …) */
    private suspend fun pageMeta(url: String): Pair<String, String> {
        val html = Net.get(url, "text/html", ua = Net.BROWSER_UA).take(400_000)
        fun meta(vararg keys: String): String {
            for (k in keys) {
                val e = Regex.escape(k)
                val v = Regex("<meta[^>]+(?:property|name)=[\"']$e[\"'][^>]*content=[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
                    ?: Regex("<meta[^>]+content=[\"']([^\"']*)[\"'][^>]*(?:property|name)=[\"']$e[\"']", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
                if (!v.isNullOrBlank()) return News.clean(v)
            }
            return ""
        }
        return meta("og:image", "twitter:image", "og:image:url") to meta("og:description", "description", "twitter:description")
    }

    /** Wikipedia-Volltextsuche nach dem Spiel (für Spiele ohne Wikidata/Steam). */
    private suspend fun wikiSearch(title: String): Pair<String, String>? {
        for (lang in listOf("de", "en")) {
            val url = "https://$lang.wikipedia.org/w/api.php?action=query&format=json&generator=search&gsrlimit=4" +
                "&gsrsearch=" + Net.enc("$title " + if (lang == "de") "Spiel" else "video game") +
                "&prop=pageimages%7Cextracts&piprop=thumbnail&pithumbsize=500&pilicense=any&exintro=1&explaintext=1&exsentences=4&exlimit=4"
            val pages = JSONObject(Net.get(url, "application/json")).optJSONObject("query")?.optJSONObject("pages") ?: continue
            for (k in pages.keys()) {
                val p = pages.getJSONObject(k)
                val t = p.optString("title").substringBefore(" (")
                if (norm(t) == norm(title) || similar(t, title) >= 0.8) {
                    val ex = p.optString("extract")
                    if (ex.isNotBlank()) return (p.optJSONObject("thumbnail")?.optString("source") ?: "") to ex
                }
            }
        }
        return null
    }

    /**
     * Liefert Cover/Text zu einem Spiel. Reihenfolge: Steam (deutscher Text) → verlinkte Shop-/Artikelseite
     * → Wikipedia-Suche. Fehlendes wird jeweils aus der nächsten Quelle ergänzt.
     */
    suspend fun find(key: String, title: String, steamId: String = "", link: String = ""): Info {
        cached(key)?.let { return it }
        return sem.withPermit {
            cached(key)?.let { return@withPermit it }
            var netOk = false
            var cover = ""; var text = ""; var id = steamId; var articleText = ""; var trailer = ""
            runCatching {
                if (id.isBlank()) id = search(title) ?: ""
                netOk = true
                if (id.isNotBlank()) details(id).let { cover = it.cover; text = it.text; trailer = it.trailer }
            }
            if ((cover.isBlank() || text.isBlank()) && link.startsWith("http") && !link.contains("store.steampowered")) runCatching {
                val (img, desc) = pageMeta(link)
                netOk = true
                // Artikel-Seiten (UploadVR) nur fürs Bild, die Beschreibung dort ist oft ein Newstext
                if (cover.isBlank() && img.isNotBlank()) cover = img
                if (text.isBlank() && desc.length >= 40) { if (link.contains("uploadvr.com")) articleText = desc else text = desc }
            }
            if (cover.isBlank() || text.isBlank()) runCatching {
                wikiSearch(title)?.let { (img, ex) ->
                    netOk = true
                    if (cover.isBlank()) cover = img
                    if (text.isBlank()) text = ex
                }
            }
            if (text.isBlank()) text = articleText // Artikel-Anreißer als letzte Wahl
            val info = Info(cover, text, id, trailer)
            if (netOk) store(key, info) // Netzfehler: nicht merken, später neu versuchen
            info
        }
    }

    suspend fun forHit(h: Hit): Info = find(h.key, h.title, h.steam, h.link)
}
