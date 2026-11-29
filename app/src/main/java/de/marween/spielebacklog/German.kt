package de.marween.spielebacklog

import android.content.Context
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import org.json.JSONObject
import java.io.File

/**
 * Übersetzt englische Texte (News, Port-Beschreibungen, Wikipedia, Genres) ins Deutsche –
 * direkt auf dem Handy mit Google ML Kit. Beim ersten Mal wird einmalig ein Sprachpaket
 * (~30 MB) geladen. Fertige Übersetzungen werden gespeichert.
 */
object German {
    private val translator by lazy {
        Translation.getClient(
            TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.ENGLISH)
                .setTargetLanguage(TranslateLanguage.GERMAN)
                .build()
        )
    }
    private val lock = Mutex()
    private var modelReady = false
    private var cache: LinkedHashMap<String, String>? = null
    private var file: File? = null
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var saveJob: Job? = null
    @Volatile var enabled = true

    fun init(c: Context) {
        if (file != null) return
        file = File(c.filesDir, "translations3.json")
        File(c.filesDir, "translations.json").delete(); File(c.filesDir, "translations2.json").delete() // alte Übersetzungen ohne Schutz
        enabled = c.getSharedPreferences(ReleaseWorker.PREFS, Context.MODE_PRIVATE).getBoolean("translate", true)
    }

    private fun map(): LinkedHashMap<String, String> {
        cache?.let { return it }
        val m = LinkedHashMap<String, String>()
        runCatching {
            val f = file
            if (f != null && f.exists()) {
                val o = JSONObject(f.readText())
                for (k in o.keys()) m[k] = o.getString(k)
            }
        }
        cache = m
        return m
    }

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = io.launch {
            delay(2000)
            val f = file ?: return@launch
            val snapshot = synchronized(this@German) {
                val m = map()
                while (m.size > 3000) m.remove(m.keys.first())
                JSONObject(m as Map<*, *>).toString()
            }
            runCatching { File(f.path + ".tmp").apply { writeText(snapshot) }.renameTo(f) }
        }
    }

    private val en = setOf("the", "and", "of", "is", "his", "her", "with", "to", "in", "when", "who", "their", "they",
        "an", "for", "after", "on", "are", "this", "that", "from", "new", "now", "gets", "your", "you", "out", "how", "why",
        "what", "has", "have", "will", "can", "be", "it", "its", "at", "by", "into", "more", "game", "games", "update",
        "coming", "launches", "released", "review", "first", "free", "now", "port", "ported", "play", "playable", "brings")
    private val de = setOf("der", "die", "das", "und", "ist", "sein", "seine", "ihre", "mit", "zu", "ein", "eine", "wird",
        "sich", "nicht", "den", "dem", "des", "auf", "als", "nach", "für", "von", "im", "jetzt", "neue", "neues", "bei",
        "auch", "noch", "wie", "über", "kommt", "gibt", "erscheint", "spiel", "spiele", "für", "ab", "vor", "aus")

    fun looksEnglish(text: String): Boolean {
        if (text.any { it in "äöüßÄÖÜ" }) return false
        val words = text.lowercase().split(Regex("[^a-z']+")).filter { it.isNotBlank() }
        val e = words.count { it in en }
        val d = words.count { it in de }
        return (e >= 2 && e > d) || (words.size < 30 && e >= 1 && d == 0)
    }

    /** Sprachpaket im Hintergrund vorab laden, damit Übersetzungen später sofort da sind. */
    fun warmUp() {
        if (!enabled || modelReady) return
        io.launch {
            runCatching {
                lock.withLock {
                    if (!modelReady) {
                        translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
                        modelReady = true
                    }
                }
            }
        }
    }

    /** Ohne Warten: übersetzt nur, wenn das Sprachpaket schon da ist – sonst Original (oder gespeicherte Übersetzung). */
    suspend fun quick(text: String): String {
        cached(text)?.let { return it }
        return if (modelReady) translate(text, force = true) else text
    }

    fun cached(text: String): String? = if (!enabled) null else synchronized(this) { map()[text] }

    /** Namen, die nie übersetzt werden (Spiele aus Bibliothek, Neu & bald, Ports, Marken). */
    private val known = java.util.concurrent.ConcurrentHashMap.newKeySet<String>().apply {
        addAll(listOf("PlayStation Plus", "PlayStation Store", "PlayStation VR2", "PlayStation 5", "PlayStation",
            "PS VR2", "PSVR2", "PS5", "Meta Quest 3S", "Meta Quest 3", "Meta Quest", "Quest 3", "Horizon Store",
            "Steam", "SteamVR", "Xbox", "Nintendo Switch", "Game Pass", "Early Access", "Team Beef", "SideQuest"))
    }

    fun addKnown(names: Collection<String>) {
        names.forEach { n -> val t = n.trim(); if (t.length >= 3) known += t }
    }

    /** Wörter mit Großbuchstaben in Folge (z. B. „The Great Villainess“), wenn der Text kein Titel-Satz ist. */
    private fun autoNames(text: String): List<String> {
        val words = text.split(Regex("\\s+")).filter { it.any(Char::isLetter) }
        val caps = words.count { it.first().isUpperCase() }
        if (words.isEmpty() || caps.toDouble() / words.size > 0.5) return emptyList() // Überschrift in Title Case
        return Regex("(?<![.!?]\\s)(?<!^)\\b([A-Z][\\w'’]*(?:[ :\\-–]+(?:of|the|and|in|on|to|&)?\\s*[A-Z0-9][\\w'’]*)+)")
            .findAll(text).map { it.groupValues[1].trim() }.filter { it.length >= 5 }.toList()
    }

    /** Technisches, das nie übersetzt werden darf: Code, Links, Pfade, Dateinamen, Tastenkürzel */
    private val technical = listOf(
        Regex("`[^`]+`"),
        Regex("\\]\\([^)\\s]+\\)"),
        Regex("https?://[^\\s)\\]]+"),
        Regex("(?:/sdcard|/storage|/data|Android/|[A-Za-z]:\\\\)[^\\s,;)]*"),
        Regex("\\b[\\w.-]+/[\\w./-]+\\b"),
        Regex("\\b[\\w-]+\\.(?:pk3|pk4|apk|obb|iso|zip|7z|rar|exe|xex|bin|cue|chd|wad|pak|ini|cfg|json|txt|dat|rom|z64|n64|nds|gba|gcm|rvz|wbfs|cso|vpk|xbe|elf)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b[A-Z]{2,5}-\\d{3,5}\\b"),
    )

    private fun protect(text: String, keep: Collection<String>): Pair<String, List<String>> {
        var tech = text
        val used0 = ArrayList<String>()
        for (r in technical) {
            tech = r.replace(tech) { m -> val i = used0.size; used0 += m.value; "[$i]" }
        }
        val (t2, used2) = protectNames(tech, keep, used0.size)
        return t2 to (used0 + used2)
    }

    private fun protectNames(text: String, keep: Collection<String>, offset: Int): Pair<String, List<String>> {
        val names = (keep.map { it.trim() } + keep.mapNotNull { k -> k.substringBefore(':').trim().takeIf { it != k.trim() } } +
            known.filter { text.contains(it, ignoreCase = true) } + autoNames(text))
            .filter { it.length >= 3 && text.contains(it, ignoreCase = true) }
            .distinct().sortedByDescending { it.length }.take(25)
        var t = text
        val used = ArrayList<String>()
        for (n in names) {
            val r = Regex(Regex.escape(n), RegexOption.IGNORE_CASE)
            val m = r.find(t) ?: continue
            val idx = offset + used.size
            used += m.value
            t = r.replace(t, "[$idx]")
        }
        return t to used
    }

    private fun restore(text: String, used: List<String>): String =
        Regex("\\[\\s*(\\d+)\\s*\\]").replace(text) { m -> used.getOrNull(m.groupValues[1].toInt()) ?: m.value }

    /** Gibt den Text auf Deutsch zurück – oder unverändert, wenn er schon deutsch ist oder es nicht klappt. */
    suspend fun translate(text: String, force: Boolean = false, keep: Collection<String> = emptyList()): String {
        if (!enabled || text.isBlank() || (!force && !looksEnglish(text))) return text
        cached(text)?.let { return it }
        return runCatching {
            val out = lock.withLock {
                if (!modelReady) {
                    translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
                    modelReady = true
                }
                val (prot, used) = protect(text, keep)
                val parts = ArrayList<String>()
                for (line in prot.split("\n")) parts += if (line.isBlank()) line else translator.translate(line).await()
                restore(parts.joinToString("\n"), used)
                    .replace(Regex("\\*\\*\\s*(.+?)\\s*\\*\\*"), "**$1**")
            }
            synchronized(this) { map()[text] = out }
            scheduleSave()
            out
        }.getOrDefault(text)
    }
}
