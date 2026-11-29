package de.marween.spielebacklog

import org.json.JSONArray
import org.json.JSONObject

enum class Status(val label: String, val emoji: String) {
    PLAYING("Spiele ich", "🎮"),
    BACKLOG("Backlog", "📚"),
    WISHLIST("Wunschliste", "⭐"),
    DONE("Durchgespielt", "✅"),
    PAUSED("Pausiert", "⏸️"),
    DROPPED("Abgebrochen", "🛑");

    companion object {
        fun of(s: String?) = entries.firstOrNull { it.name == s } ?: BACKLOG
    }
}

/** Wo gespielt wird. */
object Platforms {
    const val PS5 = "PS5"
    const val PSVR2 = "PSVR2"
    const val QUEST = "Quest 3"
    const val PORT = "Quest-Port"
    const val OTHER = "Andere"
    val all = listOf(PS5, PSVR2, QUEST, PORT, OTHER)
    fun emoji(p: String) = when (p) {
        PS5 -> "🎮"; PSVR2 -> "🥽"; QUEST -> "🥽"; PORT -> "🛠️"; else -> "🕹️"
    }
    fun isVr(p: String) = p == PSVR2 || p == QUEST || p == PORT
}

data class Game(
    val id: String,
    val wd: String = "",
    val title: String,
    val cover: String = "",
    val year: Int = 0,
    /** Erscheinungstermin (ms, UTC) und Genauigkeit: 11 = Tag, 10 = Monat, 9 = Jahr, 0 = unbekannt */
    val release: Long = 0,
    val releasePrec: Int = 0,
    val genres: List<String> = emptyList(),
    val developer: String = "",
    val platform: String = Platforms.PS5,
    val status: Status = Status.BACKLOG,
    /** 0 = nicht bewertet, sonst 1–10 */
    val rating: Int = 0,
    val minutes: Int = 0,
    val progress: Int = 0,
    val platinum: Boolean = false,
    val notes: String = "",
    val addedAt: Long = System.currentTimeMillis(),
    val startedAt: Long = 0,
    val finishedAt: Long = 0,
    /** Läuft gerade eine Spielsitzung? Startzeit, sonst 0 */
    val sessionStart: Long = 0,
    /** Link, z. B. QuestPorts-Seite */
    val link: String = "",
    /** Steam-App-ID: zeigt zuverlässig, wann ein Spiel erschienen ist */
    val steam: String = "",
    val notifiedRelease: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val hours: Double get() = minutes / 60.0

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("wd", wd); put("title", title); put("cover", cover); put("year", year)
        put("release", release); put("releasePrec", releasePrec)
        put("genres", JSONArray(genres)); put("developer", developer); put("platform", platform)
        put("status", status.name); put("rating", rating); put("minutes", minutes); put("progress", progress)
        put("platinum", platinum); put("notes", notes); put("addedAt", addedAt); put("startedAt", startedAt)
        put("finishedAt", finishedAt); put("sessionStart", sessionStart); put("link", link); put("steam", steam)
        put("notifiedRelease", notifiedRelease); put("updatedAt", updatedAt)
    }

    companion object {
        fun from(o: JSONObject): Game? {
            val title = o.optString("title").ifBlank { return null }
            val g = o.optJSONArray("genres")
            return Game(
                id = o.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
                wd = o.optString("wd"),
                title = title,
                cover = o.optString("cover"),
                year = o.optInt("year"),
                release = o.optLong("release"),
                releasePrec = o.optInt("releasePrec"),
                genres = if (g == null) emptyList() else (0 until g.length()).map { g.optString(it) },
                developer = o.optString("developer"),
                platform = o.optString("platform").ifBlank { Platforms.PS5 },
                status = Status.of(o.optString("status")),
                rating = o.optInt("rating").coerceIn(0, 10),
                minutes = o.optInt("minutes").coerceAtLeast(0),
                progress = o.optInt("progress").coerceIn(0, 100),
                platinum = o.optBoolean("platinum"),
                notes = o.optString("notes"),
                addedAt = o.optLong("addedAt", System.currentTimeMillis()),
                startedAt = o.optLong("startedAt"),
                finishedAt = o.optLong("finishedAt"),
                sessionStart = o.optLong("sessionStart"),
                link = o.optString("link"),
                steam = o.optString("steam"),
                notifiedRelease = o.optBoolean("notifiedRelease"),
                updatedAt = o.optLong("updatedAt", System.currentTimeMillis()),
            )
        }
    }
}

/** Treffer aus der Spiele-Datenbank (Wikidata). */
data class Hit(
    val wd: String,
    val title: String,
    val desc: String = "",
    val year: Int = 0,
    val release: Long = 0,
    val releasePrec: Int = 0,
    val genres: List<String> = emptyList(),
    val developer: String = "",
    /** Kürzel wie PS5, PSVR2, Quest, PS4, PC, Switch */
    val platforms: List<String> = emptyList(),
    val enTitle: String = "",
    val deTitle: String = "",
    val cover: String = "",
    /** Kurzbeschreibung aus Wikipedia (deutsch, sonst englisch) */
    val summary: String = "",
    val summaryLang: String = "",
    /** Steam-App-ID (für Cover und deutsche Beschreibung) */
    val steam: String = "",
    /** Ungefährer Termin als Text („Herbst 2026“), wenn es kein genaues Datum gibt */
    val whenText: String = "",
    /** Shop- oder Infoseite */
    val link: String = "",
    /** Offizieller Trailer (Video-Datei aus Steam) */
    val trailer: String = "",
) {
    /** Eindeutiger Schlüssel – auch für Spiele ohne Wikidata-Eintrag */
    val key: String get() = Art.keyFor(wd, title)
}

data class NewsItem(
    val source: String,
    val title: String,
    val link: String,
    val date: Long,
    val image: String,
    val summary: String,
)

/** Ein Eintrag aus dem QuestPorts-Katalog. */
data class Port(
    val slug: String,
    val title: String,
    val description: String,
    val developer: String,
    val status: String,
    val category: String,
    val cover: String,
    val headsets: List<String>,
    val version: String,
    val updated: Long,
    val originalGame: String,
    val sixDof: Boolean,
    val developerUrl: String = "",
    val installGuide: String = "",
    val troubleshooting: String = "",
    val storagePath: String = "",
    val baseGameUrl: String = "",
    val baseGameStore: String = "",
    val downloadUrl: String = "",
    val downloadSource: String = "",
    val githubUrl: String = "",
    val youtubeId: String = "",
    val locomotion: List<String> = emptyList(),
    val workflow: String = "",
    val coverLarge: String = "",
) {
    val workflowLabel get() = when (workflow) {
        "direct" -> "Direkt installieren (nur APK)"
        "pc_assets" -> "Original-Spieldateien vom PC/Steam nötig"
        "obb_extractor" -> "Dateien aus der Android-Version nötig"
        "smart_converter" -> "Konsolen-Abbild wird umgewandelt"
        "emulator_roms" -> "Emulator mit eigenen ROMs"
        else -> ""
    }
    val url get() = "https://questports.com/ports/$slug"
    val statusLabel get() = when (status) {
        "released" -> "Fertig"
        "playable_beta" -> "Spielbare Beta"
        "in_development" -> "In Entwicklung"
        else -> status
    }
    val quest3 get() = headsets.any { it.trim().equals("Quest 3", true) }
}
