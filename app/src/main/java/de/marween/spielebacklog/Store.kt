package de.marween.spielebacklog

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Alle Spiele liegen als JSON-Datei auf dem Handy. */
class GameStore private constructor(ctx: Context) {
    private val file = File(ctx.filesDir, "games.json")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val _games = MutableStateFlow(load())
    val games: StateFlow<List<Game>> = _games

    private fun load(): List<Game> = try {
        if (!file.exists()) emptyList() else {
            val arr = JSONObject(file.readText()).optJSONArray("games") ?: JSONArray()
            (0 until arr.length()).mapNotNull { Game.from(arr.getJSONObject(it)) }
        }
    } catch (e: Exception) {
        File(file.path + ".bak").takeIf { it.exists() }?.let { bak ->
            runCatching {
                val arr = JSONObject(bak.readText()).optJSONArray("games") ?: JSONArray()
                (0 until arr.length()).mapNotNull { Game.from(arr.getJSONObject(it)) }
            }.getOrNull()
        } ?: emptyList()
    }

    private fun persist(list: List<Game>) {
        scope.launch {
            lock.withLock {
                val json = exportJson(list)
                val tmp = File(file.path + ".tmp")
                tmp.writeText(json)
                if (file.exists()) file.copyTo(File(file.path + ".bak"), overwrite = true)
                tmp.renameTo(file)
            }
        }
    }

    @Synchronized
    fun update(transform: (List<Game>) -> List<Game>) {
        val next = transform(_games.value)
        _games.value = next
        persist(next)
    }

    fun upsert(g: Game) = update { list ->
        val ng = g.copy(updatedAt = System.currentTimeMillis())
        if (list.any { it.id == g.id }) list.map { if (it.id == g.id) ng else it } else list + ng
    }

    fun delete(id: String) = update { list -> list.filterNot { it.id == id } }

    fun find(id: String) = _games.value.firstOrNull { it.id == id }

    fun exportJson(list: List<Game> = _games.value): String = JSONObject().apply {
        put("app", "Spiele-Backlog")
        put("version", 1)
        put("exportedAt", System.currentTimeMillis())
        put("games", JSONArray().apply { list.forEach { put(it.toJson()) } })
    }.toString(1)

    /** Backup einlesen. Gibt die Zahl der Spiele zurück. Gleiche IDs werden ersetzt. */
    fun importJson(text: String): Int {
        val arr = JSONObject(text).optJSONArray("games") ?: throw IllegalArgumentException("Das ist keine Backup-Datei.")
        val incoming = (0 until arr.length()).mapNotNull { Game.from(arr.getJSONObject(it)) }
        update { list ->
            val ids = incoming.map { it.id }.toSet()
            list.filterNot { it.id in ids } + incoming
        }
        return incoming.size
    }

    companion object {
        @Volatile private var inst: GameStore? = null
        fun get(c: Context): GameStore = inst ?: synchronized(this) {
            inst ?: GameStore(c.applicationContext).also { inst = it }
        }
    }
}
