package de.marween.spielebacklog

import android.content.Context
import android.text.Html
import org.json.JSONObject
import java.util.Calendar
import java.util.TimeZone

/**
 * VR-Termine, die Wikidata kaum kennt:
 *  – UploadVR „Upcoming VR Games“ (Quest, PS VR2, PC VR; laufend gepflegt)
 *  – Wikipedia „List of PlayStation VR2 games“ (für frisch erschienene PSVR2-Spiele)
 */
object VrReleases {
    private val utc = TimeZone.getTimeZone("UTC")

    private fun ms(y: Int, m: Int, d: Int): Long = Calendar.getInstance(utc).apply {
        clear(); set(y, m - 1, d)
    }.timeInMillis

    private val months = mapOf(
        "jan" to 1, "feb" to 2, "mar" to 3, "apr" to 4, "may" to 5, "jun" to 6,
        "jul" to 7, "aug" to 8, "sep" to 9, "oct" to 10, "nov" to 11, "dec" to 12,
    )

    private fun month(s: String): Int? = months[s.trim().lowercase().take(3)]
    private const val MON = "(Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|June?|July?|Aug(?:ust)?|Sep(?:t(?:ember)?)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)"

    /** Zeitraum ins Deutsche: „Fall 2026“ → „Herbst 2026“ */
    fun germanWhen(s: String): String = s
        .replace(Regex("\\bEarly\\b", RegexOption.IGNORE_CASE), "Anfang")
        .replace(Regex("\\bLate\\b", RegexOption.IGNORE_CASE), "Ende")
        .replace(Regex("\\bMid\\b", RegexOption.IGNORE_CASE), "Mitte")
        .replace(Regex("\\bFall\\b|\\bAutumn\\b", RegexOption.IGNORE_CASE), "Herbst")
        .replace(Regex("\\bSpring\\b", RegexOption.IGNORE_CASE), "Frühling")
        .replace(Regex("\\bSummer\\b", RegexOption.IGNORE_CASE), "Sommer")
        .replace(Regex("\\bHoliday\\b", RegexOption.IGNORE_CASE), "Weihnachtszeit")
        .replace(Regex("\\bTBC\\b|\\bTBA\\b|\\bTBD\\b", RegexOption.IGNORE_CASE), "Termin offen")
        .replace(Regex("\\b$MON\\b", RegexOption.IGNORE_CASE)) { m -> month(m.value)?.let { GERMAN_MONTHS[it - 1] } ?: m.value }

    private val GERMAN_MONTHS = listOf("Januar", "Februar", "März", "April", "Mai", "Juni", "Juli", "August",
        "September", "Oktober", "November", "Dezember")

    /** Grobe Zeitangabe → (Sortier-Datum, Genauigkeit 9/10/11) */
    private fun roughDate(text: String, fallbackYear: Int?): Pair<Long, Int>? {
        val t = text.trim()
        val year = Regex("\\b(20\\d\\d)\\b").find(t)?.groupValues?.get(1)?.toInt() ?: fallbackYear ?: return null
        // „November 12“ / „Nov 12, 2026“
        Regex("\\b$MON\\.?\\s+(\\d{1,2})\\b", RegexOption.IGNORE_CASE).find(t)?.let { m ->
            val mo = month(m.groupValues[1]); val d = m.groupValues[2].toInt()
            if (mo != null && d in 1..31) return ms(year, mo, d) to 11
        }
        // „12 November 2026“
        Regex("\\b(\\d{1,2})\\.?\\s+$MON\\b", RegexOption.IGNORE_CASE).find(t)?.let { m ->
            val mo = month(m.groupValues[2]); val d = m.groupValues[1].toInt()
            if (mo != null && d in 1..31) return ms(year, mo, d) to 11
        }
        Regex("\\b$MON\\b", RegexOption.IGNORE_CASE).find(t)?.let { m ->
            month(m.groupValues[1])?.let { mo -> return ms(year, mo, 1) to 10 }
        }
        val lower = t.lowercase()
        val mo = when {
            "q1" in lower || "early" in lower || "spring" in lower -> 3
            "q2" in lower || "summer" in lower || "mid" in lower -> 6
            "q3" in lower -> 8
            "fall" in lower || "autumn" in lower || "q4" in lower -> 10
            "winter" in lower || "holiday" in lower || "late" in lower -> 12
            else -> 12 // nur Jahr: ans Jahresende sortieren
        }
        return ms(year, mo, 1) to 9
    }

    private fun platformTags(s: String): List<String> {
        val l = s.lowercase()
        return buildList {
            if ("quest" in l || "meta" in l) add("Quest")
            if ("ps vr2" in l || "psvr2" in l || "ps vr 2" in l || "playstation vr2" in l) add("PSVR2")
            if ("pc vr" in l || "steam" in l || "pcvr" in l) add("PC VR")
            if ("pico" in l) add("Pico")
        }
    }

    @Suppress("DEPRECATION")
    private fun text(html: String) = Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY).toString()
        .replace('\u00a0', ' ').replace(Regex("\\s+"), " ").trim()

    /** UploadVR: „Titel - Datum (Plattformen)“ unter Überschriften wie „November 2026“, „Q4 2026“, „TBC“. */
    suspend fun uploadVr(ctx: Context, force: Boolean): List<GameData.Upcoming> {
        val html = Net.cached(ctx, "uploadvr_upcoming", 12L * 3600_000, force) {
            Net.get("https://www.uploadvr.com/upcoming-vr-games/", "text/html", ua = Net.BROWSER_UA)
        }
        val now = System.currentTimeMillis()
        val thisYear = Calendar.getInstance(utc).get(Calendar.YEAR)
        val out = ArrayList<GameData.Upcoming>()
        var heading = ""
        var headingYear: Int? = null
        val tokens = Regex("<h([2-4])[^>]*>(.*?)</h\\1>|<li[^>]*>(.*?)</li>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        for (m in tokens.findAll(html)) {
            if (m.groupValues[2].isNotEmpty()) {
                heading = text(m.groupValues[2])
                headingYear = Regex("\\b(20\\d\\d)\\b").find(heading)?.groupValues?.get(1)?.toInt()
                continue
            }
            val raw = m.groupValues[3]
            val line = text(raw).trimEnd('*', ' ')
            val lm = Regex("^(.+?)\\s+[-–]\\s+(.+?)\\s*\\(([^()]*)\\)\\s*\\**$").find(line)
            val title: String; val whenRaw: String; val pf: String
            if (lm != null) {
                title = lm.groupValues[1]; whenRaw = lm.groupValues[2]; pf = lm.groupValues[3]
            } else {
                val m2 = Regex("^(.+?)\\s*\\(([^()]*)\\)\\s*$").find(line) ?: continue
                title = m2.groupValues[1]; whenRaw = heading; pf = m2.groupValues[2]
            }
            val tags = platformTags(pf)
            if (tags.none { it == "Quest" || it == "PSVR2" }) continue // nur, was auf Quest 3 / PSVR2 läuft
            val cleanTitle = title.trim().trim('*').trim()
            if (cleanTitle.length < 2 || cleanTitle.length > 80) continue
            val link = Regex("href=\"([^\"]+)\"").find(raw)?.groupValues?.get(1)?.substringBefore("?") ?: ""
            val isTbc = heading.contains("TBC", true) || heading.contains("TBA", true) || whenRaw.contains("TBC", true)
            val (date, prec) = if (isTbc) (ms(thisYear + 2, 12, 31) to 0)
                else roughDate(whenRaw, headingYear) ?: continue
            if (date < now - 120L * 86400_000) continue
            out += GameData.Upcoming(
                Hit(
                    wd = "", title = cleanTitle, release = date, releasePrec = prec,
                    year = Calendar.getInstance(utc).apply { timeInMillis = date }.get(Calendar.YEAR),
                    platforms = tags, whenText = if (prec >= 11) "" else germanWhen(if (isTbc) "TBC" else whenRaw),
                    link = link,
                ),
                tags
            )
        }
        return out
    }

    // ---------------- Wikipedia: PSVR2-Liste ----------------

    private fun cleanWiki(s: String): String {
        var t = s
        t = t.replace(Regex("<ref[^>]*/>"), "").replace(Regex("<ref[^>]*>.*?</ref>", RegexOption.DOT_MATCHES_ALL), "")
        t = t.replace(Regex("\\{\\{(?:sort|sortname)\\|[^|}]*\\|([^}]*)\\}\\}", RegexOption.IGNORE_CASE), "$1")
        t = t.replace(Regex("\\[\\[(?:[^|\\]]*\\|)?([^\\]]*)\\]\\]"), "$1")
        t = t.replace("'''", "").replace("''", "")
        t = t.replace(Regex("<[^>]+>"), " ")
        return t.replace(Regex("\\s+"), " ").trim()
    }

    /** Datum aus einer Tabellenzelle; null = kein Datum, (0,0) = offen/unveröffentlicht */
    private fun cellDate(cell: String): Pair<Long, Int>? {
        val c = cell.trim()
        Regex("\\{\\{\\s*(?:dts|start date|dtsort)\\s*\\|\\s*(\\d{4})\\s*\\|\\s*(\\d{1,2})\\s*(?:\\|\\s*(\\d{1,2}))?", RegexOption.IGNORE_CASE).find(c)?.let { m ->
            val y = m.groupValues[1].toInt(); val mo = m.groupValues[2].toInt(); val d = m.groupValues[3].toIntOrNull()
            return if (d != null) ms(y, mo, d) to 11 else ms(y, mo, 1) to 10
        }
        val plain = cleanWiki(c.replace(Regex("\\{\\{\\s*(?:dts|start date)\\s*\\|", RegexOption.IGNORE_CASE), "").replace("}}", ""))
        if (Regex("unreleased|tba|tbd|n/a|cancel", RegexOption.IGNORE_CASE).containsMatchIn(plain)) return 0L to 0
        val y = Regex("\\b(20\\d\\d)\\b").find(plain)?.groupValues?.get(1)?.toInt() ?: return null
        Regex("\\b([A-Za-z]{3,9})\\.?\\s+(\\d{1,2}),?\\s+20\\d\\d").find(plain)?.let { m ->
            month(m.groupValues[1])?.let { mo -> return ms(y, mo, m.groupValues[2].toInt()) to 11 }
        }
        Regex("\\b(\\d{1,2})\\s+([A-Za-z]{3,9})\\s+20\\d\\d").find(plain)?.let { m ->
            month(m.groupValues[2])?.let { mo -> return ms(y, mo, m.groupValues[1].toInt()) to 11 }
        }
        Regex("\\b([A-Za-z]{3,9})\\.?\\s+20\\d\\d").find(plain)?.let { m ->
            month(m.groupValues[1])?.let { mo -> return ms(y, mo, 1) to 10 }
        }
        return ms(y, 12, 1) to 9
    }

    suspend fun psvr2Wiki(ctx: Context, force: Boolean): List<GameData.Upcoming> {
        val json = Net.cached(ctx, "wiki_psvr2_list", 24L * 3600_000, force) {
            Net.get("https://en.wikipedia.org/w/api.php?action=parse&page=List_of_PlayStation_VR2_games&prop=wikitext&format=json&formatversion=2", "application/json")
        }
        val wikitext = JSONObject(json).optJSONObject("parse")?.optString("wikitext") ?: return emptyList()
        val now = System.currentTimeMillis()
        val out = ArrayList<GameData.Upcoming>()
        // Nur der große Tabellenblock
        for (row in wikitext.split(Regex("\\n\\|-[^\\n]*"))) {
            val cells = ArrayList<String>()
            for (line in row.split('\n')) {
                val l = line.trim()
                if (l.isEmpty() || l.startsWith("{|") || l.startsWith("|}") || l.startsWith("|+")) continue
                if (!(l.startsWith("|") || l.startsWith("!"))) { if (cells.isNotEmpty()) cells[cells.size - 1] += " " + l; continue }
                for (part in l.substring(1).split(Regex("\\|\\||!!"))) {
                    // Attribute wie scope="row" | oder style="…" | entfernen
                    cells += part.replace(Regex("^\\s*(?:[a-z-]+\\s*=\\s*\"[^\"]*\"\\s*)+\\|(?!\\|)"), "").trim()
                }
            }
            if (cells.size < 5) continue
            val title = cleanWiki(cells[0]).trim()
            val article = Regex("\\[\\[([^|\\]#]+)").find(cells[0])?.groupValues?.get(1)?.trim() ?: ""
            if (title.isBlank() || title.length > 80 || title.equals("Title", true)) continue
            val dates = cells.drop(1).mapNotNull { cellDate(it) }
            if (dates.isEmpty()) continue
            // Spalten: Japan, Nordamerika, Europa → Europa bevorzugen, sonst Nordamerika
            val eu = dates.getOrNull(2)?.takeIf { it.first > 0 }
            val na = dates.getOrNull(1)?.takeIf { it.first > 0 }
            val best = eu ?: na ?: dates.firstOrNull { it.first > 0 } ?: continue
            if (best.first < now - 120L * 86400_000) continue
            out += GameData.Upcoming(
                Hit(wd = "", title = title, enTitle = article, release = best.first, releasePrec = best.second,
                    year = Calendar.getInstance(utc).apply { timeInMillis = best.first }.get(Calendar.YEAR),
                    platforms = listOf("PSVR2")),
                listOf("PSVR2")
            )
        }
        return out
    }

    fun norm(s: String) = s.lowercase().replace(Regex("[^a-z0-9]+"), " ")
        .replace(Regex("\\b(vr|the)\\b"), " ").replace(Regex("\\s+"), " ").trim()
}
