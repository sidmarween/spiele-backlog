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
        file = File(c.filesDir, "translations.json")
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

    /** Gibt den Text auf Deutsch zurück – oder unverändert, wenn er schon deutsch ist oder es nicht klappt. */
    suspend fun translate(text: String, force: Boolean = false): String {
        if (!enabled || text.isBlank() || (!force && !looksEnglish(text))) return text
        cached(text)?.let { return it }
        return runCatching {
            val out = lock.withLock {
                if (!modelReady) {
                    translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
                    modelReady = true
                }
                val parts = ArrayList<String>()
                for (line in text.split("\n")) parts += if (line.isBlank()) line else translator.translate(line).await()
                parts.joinToString("\n")
            }
            synchronized(this) { map()[text] = out }
            scheduleSave()
            out
        }.getOrDefault(text)
    }
}
