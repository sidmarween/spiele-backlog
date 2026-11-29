package de.marween.spielebacklog

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Spieledaten aus Wikidata (frei, ohne Schlüssel) und Cover/Beschreibung aus Wikipedia.
 */
object GameData {
    /** Plattformen, nach denen gesucht wird (englische Wikidata-Namen) */
    private val PS5_NAMES = listOf("PlayStation 5")
    private val PSVR2_NAMES = listOf("PlayStation VR2")
    private val QUEST_NAMES = listOf(
        "Meta Quest 3", "Meta Quest 3S", "Meta Quest 2", "Meta Quest Pro", "Meta Quest",
        "Oculus Quest", "Oculus Quest 2"
    )
    private const val PS5_FALLBACK = "Q63184502"

    data class PlatformIds(val ps5: Set<String>, val psvr2: Set<String>, val quest: Set<String>) {
        val all get() = ps5 + psvr2 + quest
        fun tag(q: String) = when (q) { in ps5 -> "PS5"; in psvr2 -> "PSVR2"; in quest -> "Quest"; else -> null }
    }

    private fun sparql(q: String) = "https://query.wikidata.org/sparql?format=json&query=" + Net.enc(q)

    private suspend fun rows(ctx: Context?, q: String, cacheKey: String? = null, maxAge: Long = 0, force: Boolean = false): JSONArray {
        val load: suspend () -> String = { Net.get(sparql(q), "application/sparql-results+json", 60000) }
        val txt = if (ctx != null && cacheKey != null) Net.cached(ctx, cacheKey, maxAge, force, load) else load()
        return JSONObject(txt).getJSONObject("results").getJSONArray("bindings")
    }

    private fun JSONObject.v(k: String) = optJSONObject(k)?.optString("value") ?: ""
    private fun JSONObject.lang(k: String) = optJSONObject(k)?.optString("xml:lang") ?: ""
    private fun qid(uri: String) = uri.substringAfterLast('/')

    private var platformCache: PlatformIds? = null

    suspend fun platforms(ctx: Context): PlatformIds {
        platformCache?.let { return it }
        val names = (PS5_NAMES + PSVR2_NAMES + QUEST_NAMES).joinToString(" ") { "\"$it\"@en" }
        val q = """
            SELECT DISTINCT ?p ?l WHERE {
              VALUES ?l { $names }
              ?p rdfs:label ?l .
              FILTER EXISTS { ?x wdt:P400 ?p }
            }
        """.trimIndent()
        val ps5 = HashSet<String>(); val vr2 = HashSet<String>(); val quest = HashSet<String>()
        runCatching {
            val r = rows(ctx, q, "platforms", 30L * 86400_000)
            for (i in 0 until r.length()) {
                val o = r.getJSONObject(i)
                val id = qid(o.v("p")); val l = o.v("l")
                when (l) { in PS5_NAMES -> ps5 += id; in PSVR2_NAMES -> vr2 += id; else -> quest += id }
            }
        }
        if (ps5.isEmpty()) ps5 += PS5_FALLBACK
        return PlatformIds(ps5, vr2, quest).also { if (vr2.isNotEmpty() || quest.isNotEmpty()) platformCache = it }
    }

    private val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
    private fun parseDate(s: String): Long = runCatching {
        // Wikidata kennt auch Jahre wie +2027-00-00 – dann Januar nehmen
        val t = s.removePrefix("+").replace("-00", "-01")
        iso.parse(t)?.time ?: 0L
    }.getOrDefault(0L)

    private fun shortPlatform(label: String): String? = when {
        label == "PlayStation 5" -> "PS5"
        label == "PlayStation VR2" -> "PSVR2"
        label == "PlayStation VR" -> "PSVR"
        label == "PlayStation 4" -> "PS4"
        label.contains("Quest", true) -> "Quest"
        label == "Microsoft Windows" -> "PC"
        label.startsWith("Nintendo Switch") -> "Switch"
        label.startsWith("Xbox Series") -> "Xbox"
        label == "SteamVR" -> "PC VR"
        else -> null
    }

    private val GAME_TYPES = setOf(
        "Q7889", "Q209163", "Q1066707", "Q4393107", "Q65963104", "Q865493", "Q21125433", "Q64170203", "Q111223304"
    )

    /** Spiele suchen (deutsch und englisch). */
    suspend fun search(ctx: Context, query: String): List<Hit> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val url = "https://www.wikidata.org/w/api.php?action=wbsearchentities&format=json&type=item&limit=25" +
            "&language=de&uselang=de&search=" + Net.enc(q)
        val arr = JSONObject(Net.get(url, "application/json")).optJSONArray("search") ?: return emptyList()
        val ids = LinkedHashMap<String, String>() // id -> description
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            ids[o.optString("id")] = o.optString("description")
        }
        if (ids.isEmpty()) return emptyList()
        val hits = details(ctx, ids.keys.toList(), ids)
        val order = ids.keys.toList()
        return hits.sortedWith(compareBy<Hit>({ h -> if (h.platforms.any { it in setOf("PS5", "PSVR2", "Quest") }) 0 else 1 },
            { order.indexOf(it.wd) }))
    }

    /** Details zu Wikidata-Einträgen; nur echte Spiele werden zurückgegeben. */
    suspend fun details(ctx: Context, ids: List<String>, descs: Map<String, String> = emptyMap()): List<Hit> {
        if (ids.isEmpty()) return emptyList()
        val values = ids.joinToString(" ") { "wd:$it" }
        val q = """
            SELECT ?i ?kind ?v ?l WHERE {
              VALUES ?i { $values }
              { BIND("label" AS ?kind) ?i rdfs:label ?l FILTER(LANG(?l) IN ("de","en")) }
              UNION { BIND("type" AS ?kind) ?i wdt:P31 ?v }
              UNION { BIND("date" AS ?kind) ?i p:P577 ?st . ?st psv:P577 [ wikibase:timeValue ?v ; wikibase:timePrecision ?l ] }
              UNION { BIND("pf" AS ?kind) ?i wdt:P400 ?v . ?v rdfs:label ?l FILTER(LANG(?l) = "en") }
              UNION { BIND("genre" AS ?kind) ?i wdt:P136 ?v . ?v rdfs:label ?l FILTER(LANG(?l) IN ("de","en")) }
              UNION { BIND("dev" AS ?kind) ?i wdt:P178 ?v . ?v rdfs:label ?l FILTER(LANG(?l) IN ("de","en")) }
              UNION { BIND("en" AS ?kind) ?a schema:about ?i ; schema:isPartOf <https://en.wikipedia.org/> ; schema:name ?l }
              UNION { BIND("de" AS ?kind) ?a schema:about ?i ; schema:isPartOf <https://de.wikipedia.org/> ; schema:name ?l }
              UNION { BIND("steam" AS ?kind) ?i wdt:P1733 ?l }
            }
        """.trimIndent()
        val r = rows(null, q)
        class Acc {
            var de = ""; var en = ""; val types = HashSet<String>(); var date = 0L; var prec = 0
            val pfs = LinkedHashSet<String>(); val genresDe = LinkedHashMap<String, String>(); val genreLang = HashMap<String, String>()
            val devs = LinkedHashMap<String, String>()
            var enT = ""; var deT = ""; var steam = ""
        }
        val acc = LinkedHashMap<String, Acc>()
        for (k in 0 until r.length()) {
            val o = r.getJSONObject(k)
            val id = qid(o.v("i"))
            val a = acc.getOrPut(id) { Acc() }
            val v = o.v("v"); val l = o.v("l")
            when (o.v("kind")) {
                "label" -> if (o.lang("l") == "de") a.de = l else a.en = l
                "type" -> a.types += qid(v)
                "date" -> {
                    val t = parseDate(v); val p = l.toIntOrNull() ?: 0
                    if (t > 0 && (a.date == 0L || t < a.date)) { a.date = t; a.prec = p }
                }
                "pf" -> shortPlatform(l)?.let { a.pfs += it }
                "genre" -> { val key = qid(v); if (o.lang("l") == "de" || key !in a.genresDe) { a.genresDe[key] = l; a.genreLang[key] = o.lang("l") } }
                "dev" -> { val key = qid(v); if (o.lang("l") == "de" || key !in a.devs) a.devs[key] = l }
                "en" -> a.enT = l
                "de" -> a.deT = l
                "steam" -> if (a.steam.isBlank()) a.steam = l
            }
        }
        val list = ids.mapNotNull { id ->
            val a = acc[id] ?: return@mapNotNull null
            val desc = descs[id] ?: ""
            val isGame = a.types.any { it in GAME_TYPES } || a.pfs.isNotEmpty() ||
                Regex("(video|computer)?spiel|video game|vr-spiel|game", RegexOption.IGNORE_CASE).containsMatchIn(desc)
            if (!isGame) return@mapNotNull null
            val title = a.de.ifBlank { a.en }.ifBlank { return@mapNotNull null }
            val cal = java.util.Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = a.date }
            Hit(
                wd = id, title = title, desc = desc,
                year = if (a.date > 0) cal.get(java.util.Calendar.YEAR) else 0,
                release = a.date, releasePrec = a.prec,
                genres = a.genresDe.entries.take(3).map { (k, label) ->
                    (if (a.genreLang[k] == "en") German.quick(label) else label)
                        .replaceFirstChar { c -> c.uppercase() }
                },
                developer = a.devs.values.firstOrNull() ?: "",
                platforms = a.pfs.toList().sortedBy { listOf("PS5", "PSVR2", "Quest", "PSVR", "PS4", "PC VR", "PC", "Xbox", "Switch").indexOf(it) },
                enTitle = a.enT, deTitle = a.deT, steam = a.steam,
            )
        }
        return enrich(ctx, list)
    }

    data class WikiInfo(val image: String, val text: String)

    /**
     * Cover und Einleitungstext aus Wikipedia für viele Titel auf einmal.
     * pilicense=any ist wichtig: Spiele-Cover sind nicht frei lizenziert und fehlen sonst.
     */
    suspend fun wiki(ctx: Context?, lang: String, titles: List<String>): Map<String, WikiInfo> {
        val out = HashMap<String, WikiInfo>()
        for (chunk in titles.filter { it.isNotBlank() }.distinct().chunked(20)) {
            runCatching {
                val url = "https://$lang.wikipedia.org/w/api.php?action=query&format=json&redirects=1" +
                    "&prop=pageimages%7Cextracts&piprop=thumbnail&pithumbsize=500&pilicense=any&pilimit=20" +
                    "&exintro=1&explaintext=1&exsentences=4&exlimit=20&titles=" + Net.enc(chunk.joinToString("|"))
                val txt = if (ctx != null) Net.cached(ctx, "wiki_${lang}_" + Integer.toHexString(url.hashCode()), 3L * 86400_000) {
                    Net.get(url, "application/json")
                } else Net.get(url, "application/json")
                val q = JSONObject(txt).optJSONObject("query") ?: return@runCatching
                val back = HashMap<String, String>() // neuer Titel -> ursprünglicher
                listOf("normalized", "redirects").forEach { k ->
                    q.optJSONArray(k)?.let { a ->
                        for (i in 0 until a.length()) {
                            val o = a.getJSONObject(i)
                            back[o.optString("to")] = back[o.optString("from")] ?: o.optString("from")
                        }
                    }
                }
                val pages = q.optJSONObject("pages") ?: return@runCatching
                for (key in pages.keys()) {
                    val p = pages.getJSONObject(key)
                    val src = p.optJSONObject("thumbnail")?.optString("source") ?: ""
                    val ex = p.optString("extract").trim()
                    if (src.isBlank() && ex.isBlank()) continue
                    val t = p.optString("title")
                    out[back[t] ?: t] = WikiInfo(src, ex)
                }
            }
        }
        return out
    }

    /** Cover + Beschreibung an Treffer hängen (englisches Cover, deutscher Text bevorzugt). */
    suspend fun enrich(ctx: Context?, hits: List<Hit>): List<Hit> {
        val en = wiki(ctx, "en", hits.map { it.enTitle })
        val de = wiki(ctx, "de", hits.map { it.deTitle })
        return hits.map { h ->
            val e = en[h.enTitle]; val d = de[h.deTitle]
            val deText = d?.text?.takeIf { it.isNotBlank() }
            h.copy(
                cover = h.cover.ifBlank { e?.image?.ifBlank { null } ?: d?.image ?: "" },
                summary = h.summary.ifBlank { deText ?: e?.text ?: "" },
                summaryLang = if (h.summary.isNotBlank()) h.summaryLang else if (deText != null) "de" else if (!e?.text.isNullOrBlank()) "en" else "",
            )
        }
    }

    data class Summary(val text: String, val image: String, val url: String)

    /** Kurzbeschreibung aus Wikipedia, deutsch bevorzugt. */
    suspend fun summary(deTitle: String, enTitle: String): Summary? {
        for ((lang, t) in listOf("de" to deTitle, "en" to enTitle)) {
            if (t.isBlank()) continue
            val o = runCatching {
                JSONObject(Net.get("https://$lang.wikipedia.org/api/rest_v1/page/summary/" + Net.enc(t.replace(' ', '_')), "application/json"))
            }.getOrNull() ?: continue
            val text = o.optString("extract")
            if (text.isBlank()) continue
            return Summary(
                text = text,
                image = o.optJSONObject("thumbnail")?.optString("source") ?: "",
                url = o.optJSONObject("content_urls")?.optJSONObject("mobile")?.optString("page") ?: "",
            )
        }
        return null
    }

    data class Upcoming(val hit: Hit, val tags: List<String>)

    /**
     * Neuerscheinungen und kommende Spiele für PS5, PSVR2 und Quest
     * (von vor [pastDays] Tagen bis ca. 2 Jahre in die Zukunft).
     */
    suspend fun upcoming(ctx: Context, force: Boolean, pastDays: Int = 120): List<Upcoming> {
        val pf = platforms(ctx)
        val now = System.currentTimeMillis()
        val from = iso.format(java.util.Date(now - pastDays * 86400_000L)).substring(0, 10) + "T00:00:00Z"
        val to = iso.format(java.util.Date(now + 730L * 86400_000)).substring(0, 10) + "T00:00:00Z"
        val values = pf.all.joinToString(" ") { "wd:$it" }
        val q = """
            SELECT ?i ?iLabel ?pf ?d ?prec ?q ?t ?dt ?desc ?steam WHERE {
              VALUES ?pf { $values }
              ?i wdt:P400 ?pf ; p:P577 ?s .
              ?s psv:P577 [ wikibase:timeValue ?d ; wikibase:timePrecision ?prec ] .
              FILTER(?d >= "$from"^^xsd:dateTime && ?d < "$to"^^xsd:dateTime)
              OPTIONAL { ?s pq:P400 ?q }
              OPTIONAL { ?a schema:about ?i ; schema:isPartOf <https://en.wikipedia.org/> ; schema:name ?t }
              OPTIONAL { ?b schema:about ?i ; schema:isPartOf <https://de.wikipedia.org/> ; schema:name ?dt }
              OPTIONAL { ?i schema:description ?desc FILTER(LANG(?desc) = "de") }
              OPTIONAL { ?i wdt:P1733 ?steam }
              SERVICE wikibase:label { bd:serviceParam wikibase:language "de,en". }
            }
        """.trimIndent()
        val r = rows(ctx, q, "upcoming5", 12L * 3600_000, force)
        class Acc { var title = ""; var en = ""; var de = ""; var desc = ""; var steam = ""; val tags = LinkedHashSet<String>()
            var best = 0L; var bestPrec = 0; var bestQualified = false; var otherOnly = true }
        val acc = LinkedHashMap<String, Acc>()
        for (k in 0 until r.length()) {
            val o = r.getJSONObject(k)
            val id = qid(o.v("i"))
            val label = o.v("iLabel")
            if (Regex("^Q\\d+$").matches(label)) continue
            val a = acc.getOrPut(id) { Acc() }
            a.title = label
            if (o.v("t").isNotBlank()) a.en = o.v("t")
            if (o.v("dt").isNotBlank()) a.de = o.v("dt")
            if (o.v("desc").isNotBlank()) a.desc = o.v("desc")
            if (o.v("steam").isNotBlank() && a.steam.isBlank()) a.steam = o.v("steam")
            pf.tag(qid(o.v("pf")))?.let { a.tags += it }
            val d = parseDate(o.v("d")); val prec = o.v("prec").toIntOrNull() ?: 0
            val qual = o.v("q").takeIf { it.isNotBlank() }?.let { qid(it) }
            val forUs = qual == null || qual in pf.all
            if (!forUs || d == 0L) continue
            a.otherOnly = false
            val qualified = qual != null
            // Ein Datum speziell für unsere Plattform schlägt ein allgemeines
            if (a.best == 0L || (qualified && !a.bestQualified) || (qualified == a.bestQualified && d < a.best)) {
                a.best = d; a.bestPrec = prec; a.bestQualified = qualified
            }
        }
        val list = acc.filter { !it.value.otherOnly && it.value.best > 0 }.map { (id, a) ->
            val cal = java.util.Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = a.best }
            Upcoming(
                Hit(wd = id, title = a.title, desc = a.desc, year = cal.get(java.util.Calendar.YEAR), release = a.best,
                    releasePrec = a.bestPrec, enTitle = a.en, deTitle = a.de, steam = a.steam, platforms = a.tags.toList()),
                a.tags.toList()
            )
        }
        val enriched = enrich(ctx, list.map { it.hit }).associateBy { it.wd }
        val wdList = list.map { it.copy(hit = enriched[it.hit.wd] ?: it.hit) }
        return mergeVr(ctx, force, wdList).sortedBy { it.hit.release }
    }

    /** VR-Termine von UploadVR und der Wikipedia-PSVR2-Liste dazumischen (Wikidata kennt kaum VR-Spiele). */
    private suspend fun mergeVr(ctx: Context, force: Boolean, base: List<Upcoming>): List<Upcoming> {
        val extra = (runCatching { VrReleases.uploadVr(ctx, force) }.getOrDefault(emptyList()) +
            runCatching { VrReleases.psvr2Wiki(ctx, force) }.getOrDefault(emptyList()))
        if (extra.isEmpty()) return base
        val byName = LinkedHashMap<String, Upcoming>()
        base.forEach { byName[VrReleases.norm(it.hit.title)] = it }
        for (u in extra) {
            val k = VrReleases.norm(u.hit.title)
            if (k.isBlank()) continue
            val cur = byName[k]
            if (cur == null) { byName[k] = u; continue }
            val tags = (cur.tags + u.tags).distinct()
            // Genaueres Datum gewinnt
            val better = u.hit.releasePrec > cur.hit.releasePrec
            val h = if (better) cur.hit.copy(release = u.hit.release, releasePrec = u.hit.releasePrec, whenText = u.hit.whenText) else cur.hit
            byName[k] = Upcoming(h.copy(platforms = tags, link = h.link.ifBlank { u.hit.link }), tags)
        }
        // Wikipedia-Text/Bild für VR-Spiele mit Artikel (PSVR2-Liste)
        val all = byName.values.toList()
        val needWiki = all.filter { it.hit.wd.isBlank() && it.hit.enTitle.isNotBlank() }.map { it.hit }
        if (needWiki.isEmpty()) return all
        val withWiki = enrich(ctx, needWiki).associateBy { it.key }
        return all.map { u -> withWiki[u.hit.key]?.let { u.copy(hit = it) } ?: u }
    }

    /** Aktuelle Termine für Spiele aus der eigenen Liste nachschlagen (für Erinnerungen). */
    suspend fun releaseDates(ids: List<String>): Map<String, Pair<Long, Int>> {
        if (ids.isEmpty()) return emptyMap()
        val out = HashMap<String, Pair<Long, Int>>()
        for (chunk in ids.chunked(80)) {
            val q = """
                SELECT ?i ?d ?prec WHERE {
                  VALUES ?i { ${chunk.joinToString(" ") { "wd:$it" }} }
                  ?i p:P577 ?s . ?s psv:P577 [ wikibase:timeValue ?d ; wikibase:timePrecision ?prec ] .
                }
            """.trimIndent()
            val r = rows(null, q)
            for (k in 0 until r.length()) {
                val o = r.getJSONObject(k)
                val id = qid(o.v("i")); val d = parseDate(o.v("d")); val p = o.v("prec").toIntOrNull() ?: 0
                val cur = out[id]
                if (d > 0 && (cur == null || d < cur.first)) out[id] = d to p
            }
        }
        return out
    }

    /** „14. März 2027“, „März 2027“ oder „2027“ – je nach Genauigkeit. */
    fun fmtRelease(ms: Long, prec: Int): String {
        if (ms <= 0) return ""
        val pattern = when {
            prec >= 11 -> "d. MMMM yyyy"
            prec == 10 -> "MMMM yyyy"
            else -> "yyyy"
        }
        return SimpleDateFormat(pattern, Locale.GERMANY).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(java.util.Date(ms))
    }
}
