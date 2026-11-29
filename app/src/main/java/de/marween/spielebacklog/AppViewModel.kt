package de.marween.spielebacklog

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

data class Loadable<T>(val loading: Boolean = false, val data: T? = null, val error: String? = null)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx: Context get() = getApplication()
    private val store = GameStore.get(app)
    private val prefs = app.getSharedPreferences(ReleaseWorker.PREFS, Context.MODE_PRIVATE)

    val games: StateFlow<List<Game>> = store.games
    val message = MutableStateFlow<String?>(null)
    val openGame = MutableStateFlow<String?>(null)
    /** Geöffnete QuestPorts-Seite (Slug) */
    val openPort = MutableStateFlow<String?>(null)

    fun openPortFor(link: String) {
        val slug = link.substringAfter("/ports/", "").substringBefore('?').trim('/')
        if (slug.isBlank()) return
        loadPorts()
        openPort.value = slug
    }

    init {
        viewModelScope.launch { games.collect { list -> German.addKnown(list.map { it.title }) } }
        // Spielen ohne Bild in der Bibliothek ein Cover nachreichen
        viewModelScope.launch {
            games.value.filter { it.cover.isBlank() && it.platform != Platforms.PORT }.take(40).forEach { g ->
                val a = Art.find(Art.keyFor(g.wd, g.title), g.title)
                if (a.cover.isNotBlank()) store.find(g.id)?.let { cur -> if (cur.cover.isBlank()) store.upsert(cur.copy(cover = a.cover)) }
            }
        }
    }

    // ---------- Suche ----------
    val query = MutableStateFlow("")
    val results = MutableStateFlow(Loadable<List<Hit>>())
    private var searchJob: Job? = null

    fun search(q: String, immediate: Boolean = false) {
        query.value = q
        searchJob?.cancel()
        if (q.trim().length < 2) { results.value = Loadable(); return }
        searchJob = viewModelScope.launch {
            if (!immediate) delay(450)
            results.value = Loadable(loading = true, data = results.value.data)
            results.value = try {
                Loadable(data = GameData.search(ctx, q))
            } catch (e: Exception) {
                Loadable(error = "Suche gerade nicht möglich: ${e.localizedMessage ?: "kein Netz?"}")
            }
        }
    }

    // ---------- Neu & bald ----------
    val upcoming = MutableStateFlow(Loadable<List<GameData.Upcoming>>())
    fun loadUpcoming(force: Boolean = false) {
        if (upcoming.value.loading) return
        if (!force && upcoming.value.data != null) return
        upcoming.value = upcoming.value.copy(loading = true, error = null)
        viewModelScope.launch {
            upcoming.value = try {
                Loadable(data = GameData.upcoming(ctx, force).also { l -> German.addKnown(l.map { it.hit.title }) })
            } catch (e: Exception) {
                upcoming.value.copy(loading = false, error = "Termine konnten nicht geladen werden: ${e.localizedMessage ?: ""}")
            }
        }
    }

    // ---------- News & Ports ----------
    val news = MutableStateFlow(Loadable<News.Result>())
    val ports = MutableStateFlow(Loadable<List<Port>>())
    /** Ports, die man in der App schon gesehen hat (für „Neu“-Markierung) */
    val seenPorts = MutableStateFlow(prefs.getStringSet("seenPorts", null))
    val newsSeenAt = MutableStateFlow(prefs.getLong("newsSeenAt", 0L))

    fun loadNews(force: Boolean = false) {
        if (news.value.loading || (!force && news.value.data != null)) return
        news.value = news.value.copy(loading = true, error = null)
        viewModelScope.launch {
            news.value = try {
                Loadable(data = News.load(ctx, force))
            } catch (e: Exception) {
                news.value.copy(loading = false, error = e.localizedMessage)
            }
        }
    }

    fun loadPorts(force: Boolean = false) {
        if (ports.value.loading || (!force && ports.value.data != null)) return
        ports.value = ports.value.copy(loading = true, error = null)
        viewModelScope.launch {
            ports.value = try {
                val list = News.ports(ctx, force)
                German.addKnown(list.map { it.title } + list.map { it.originalGame })
                if (seenPorts.value == null) { // erster Besuch: nichts als neu markieren
                    val all = list.map { it.slug }.toSet()
                    prefs.edit().putStringSet("seenPorts", all).putStringSet("knownPorts", all).apply()
                    seenPorts.value = all
                }
                Loadable(data = list)
            } catch (e: Exception) {
                ports.value.copy(loading = false, error = "QuestPorts nicht erreichbar: ${e.localizedMessage ?: ""}")
            }
        }
    }

    /** Beim Verlassen des Ports-Bereichs alles als gesehen markieren. */
    fun markPortsSeen() {
        val list = ports.value.data ?: return
        val all = (seenPorts.value ?: emptySet()) + list.map { it.slug }
        prefs.edit().putStringSet("seenPorts", all)
            .putStringSet("knownPorts", (prefs.getStringSet("knownPorts", emptySet()) ?: emptySet()) + all).apply()
        seenPorts.value = all
    }

    fun markNewsSeen() {
        val now = System.currentTimeMillis()
        prefs.edit().putLong("newsSeenAt", now).apply()
        newsSeenAt.value = now
    }

    var translate: Boolean
        get() = prefs.getBoolean("translate", true)
        set(v) { prefs.edit().putBoolean("translate", v).apply(); German.enabled = v; if (v) German.warmUp() }

    var notifyPorts: Boolean
        get() = prefs.getBoolean("notifyPorts", true)
        set(v) { prefs.edit().putBoolean("notifyPorts", v).apply() }

    // ---------- Bibliothek ----------

    fun find(id: String?) = id?.let { store.find(it) }

    fun inLibrary(wd: String): Game? = if (wd.isBlank()) null else games.value.firstOrNull { it.wd == wd }
    fun portInLibrary(p: Port): Game? = games.value.firstOrNull { it.link == p.url }

    fun defaultPlatform(h: Hit): String = when {
        "PSVR2" in h.platforms -> Platforms.PSVR2
        "Quest" in h.platforms && "PS5" !in h.platforms -> Platforms.QUEST
        "PS5" in h.platforms -> Platforms.PS5
        "Quest" in h.platforms -> Platforms.QUEST
        else -> Platforms.PS5
    }

    fun addHit(h: Hit, status: Status, platform: String): String {
        (inLibrary(h.wd) ?: if (h.wd.isBlank()) games.value.firstOrNull { it.title.equals(h.title, true) } else null)
            ?.let { g -> setStatus(g, status); return g.id }
        val now = System.currentTimeMillis()
        val g = Game(
            id = UUID.randomUUID().toString(), wd = h.wd, title = h.title, cover = h.cover, year = h.year,
            release = h.release, releasePrec = h.releasePrec, genres = h.genres, developer = h.developer,
            platform = platform, status = status,
            startedAt = if (status == Status.PLAYING) now else 0, finishedAt = if (status == Status.DONE) now else 0,
            progress = if (status == Status.DONE) 100 else 0,
            notifiedRelease = h.release in 1..now,
            link = h.link.ifBlank { if (h.enTitle.isNotBlank()) "https://en.wikipedia.org/wiki/" + h.enTitle.replace(' ', '_') else "" },
            steam = h.steam,
        )
        store.upsert(g)
        message.value = if (status == Status.WISHLIST && !g.notifiedRelease) "${h.title} auf der Wunschliste – du wirst erinnert, sobald es erscheint 🔔"
            else "${h.title} → ${status.label}"
        ReleaseWorker.scheduleExact(ctx, listOf(g))
        if (g.cover.isBlank()) viewModelScope.launch {
            val a = Art.forHit(h)
            if (a.cover.isNotBlank()) store.find(g.id)?.let { cur -> if (cur.cover.isBlank()) store.upsert(cur.copy(cover = a.cover)) }
        }
        // Fehlende Details (Genre, Entwickler) nachladen, z. B. bei Treffern aus „Neu & bald“
        if (h.wd.isNotBlank() && h.genres.isEmpty() && h.developer.isBlank()) viewModelScope.launch {
            runCatching { GameData.details(ctx, listOf(h.wd)).firstOrNull() }.getOrNull()?.let { d ->
                store.find(g.id)?.let { cur ->
                    store.upsert(cur.copy(genres = d.genres, developer = d.developer, cover = cur.cover.ifBlank { d.cover }))
                }
            }
        }
        return g.id
    }

    fun addPort(p: Port, status: Status): String {
        portInLibrary(p)?.let { g -> setStatus(g, status); return g.id }
        val now = System.currentTimeMillis()
        val g = Game(
            id = UUID.randomUUID().toString(), title = p.title, cover = p.cover.replace("/covers/thumbs/", "/covers/"),
            developer = p.developer, genres = listOf(News.categoryLabel(p.category)),
            platform = Platforms.PORT, status = status, link = p.url,
            startedAt = if (status == Status.PLAYING) now else 0,
            notes = p.description,
        )
        store.upsert(g)
        message.value = "${p.title} → ${status.label}"
        if (German.looksEnglish(p.description)) viewModelScope.launch {
            val de = German.translate(p.description)
            store.find(g.id)?.let { cur -> if (cur.notes == p.description) store.upsert(cur.copy(notes = de)) }
        }
        return g.id
    }

    fun addManual(title: String, platform: String, status: Status): String {
        val now = System.currentTimeMillis()
        val g = Game(
            id = UUID.randomUUID().toString(), title = title.trim(), platform = platform, status = status,
            startedAt = if (status == Status.PLAYING) now else 0, finishedAt = if (status == Status.DONE) now else 0,
            progress = if (status == Status.DONE) 100 else 0,
        )
        store.upsert(g)
        message.value = "${g.title} hinzugefügt"
        return g.id
    }

    fun update(g: Game) = store.upsert(g)

    fun delete(g: Game) {
        store.delete(g.id)
        if (openGame.value == g.id) openGame.value = null
        message.value = "${g.title} gelöscht"
    }

    fun setStatus(g: Game, s: Status) {
        if (s == Status.WISHLIST && g.status != Status.WISHLIST && (g.release == 0L || g.release > System.currentTimeMillis()))
            message.value = "Du wirst erinnert, sobald ${g.title} erscheint 🔔"
        val now = System.currentTimeMillis()
        var n = g.copy(status = s)
        if (s == Status.PLAYING && g.startedAt == 0L) n = n.copy(startedAt = now)
        if (s == Status.DONE) n = n.copy(finishedAt = if (g.finishedAt == 0L) now else g.finishedAt, progress = 100)
        if (s != Status.DONE && g.status == Status.DONE) n = n.copy(finishedAt = 0)
        if (s != Status.PLAYING && g.sessionStart > 0) n = stopped(n)
        // Wieder auf die Wunschliste, obwohl noch nicht erschienen → Erinnerung wieder scharf schalten
        if (s == Status.WISHLIST && (n.release == 0L || n.release > System.currentTimeMillis())) n = n.copy(notifiedRelease = false)
        store.upsert(n)
        ReleaseWorker.scheduleExact(ctx, listOf(n))
    }

    private fun stopped(g: Game): Game {
        if (g.sessionStart == 0L) return g
        val mins = ((System.currentTimeMillis() - g.sessionStart) / 60000L).toInt().coerceIn(0, 24 * 60)
        return g.copy(minutes = g.minutes + mins, sessionStart = 0)
    }

    fun startSession(g: Game) {
        // Nur eine Sitzung gleichzeitig
        games.value.filter { it.sessionStart > 0 && it.id != g.id }.forEach { store.upsert(stopped(it)) }
        val n = g.copy(sessionStart = System.currentTimeMillis(),
            status = if (g.status == Status.PLAYING) g.status else Status.PLAYING,
            startedAt = if (g.startedAt == 0L) System.currentTimeMillis() else g.startedAt)
        store.upsert(n)
    }

    fun stopSession(g: Game) {
        val mins = ((System.currentTimeMillis() - g.sessionStart) / 60000L).toInt()
        store.upsert(stopped(g))
        message.value = "+${fmtMinutes(mins.coerceAtLeast(0))} für ${g.title}"
    }

    /** Zufällige Auswahl aus dem Backlog, bevorzugt gut passende (z. B. schon erschienen). */
    fun randomPick(vrOnly: Boolean): Game? {
        val now = System.currentTimeMillis()
        val pool = games.value.filter {
            it.status == Status.BACKLOG && (it.release == 0L || it.release <= now) && (!vrOnly || Platforms.isVr(it.platform))
        }
        return pool.randomOrNull()
    }

    /** Steam-Infos (Trailer, ggf. Cover) für die Detailseite vorladen */
    fun loadArt(g: Game) = viewModelScope.launch {
        if (g.platform == Platforms.PORT) return@launch
        val link = if (g.link.contains("wikipedia.org")) "" else g.link
        val a = Art.find(Art.keyFor(g.wd, g.title), g.title, link = link)
        if (g.cover.isBlank() && a.cover.isNotBlank()) store.find(g.id)?.let { store.upsert(it.copy(cover = a.cover)) }
    }

    // ---------- Wikipedia-Beschreibung ----------
    val summaries = MutableStateFlow<Map<String, GameData.Summary?>>(emptyMap())

    fun loadSummary(g: Game) {
        if (g.wd.isBlank() || summaries.value.containsKey(g.id)) return
        summaries.value = summaries.value + (g.id to null)
        viewModelScope.launch {
            val d = runCatching { GameData.details(ctx, listOf(g.wd)).firstOrNull() }.getOrNull() ?: return@launch
            val s = runCatching { GameData.summary(d.deTitle, d.enTitle) }.getOrNull()
                ?.let { it.copy(text = German.translate(it.text)) }
            summaries.value = summaries.value + (g.id to s)
            store.find(g.id)?.let { cur ->
                val cover = cur.cover.ifBlank { d.cover.ifBlank { s?.image?.ifBlank { null } ?: Art.forHit(d).cover } }
                if (cover != cur.cover || (cur.genres.isEmpty() && d.genres.isNotEmpty()))
                    store.upsert(cur.copy(cover = cover, genres = cur.genres.ifEmpty { d.genres },
                        developer = cur.developer.ifBlank { d.developer }))
            }
        }
    }

    // ---------- Backup ----------

    fun exportTo(uri: Uri) = viewModelScope.launch {
        message.value = try {
            withContext(Dispatchers.IO) {
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(store.exportJson().toByteArray()) }
                    ?: throw IllegalStateException("Datei konnte nicht geschrieben werden")
            }
            "Backup gespeichert (${games.value.size} Spiele)"
        } catch (e: Exception) {
            "Backup fehlgeschlagen: ${e.localizedMessage}"
        }
    }

    fun importFrom(uri: Uri) = viewModelScope.launch {
        message.value = try {
            val text = withContext(Dispatchers.IO) {
                ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                    ?: throw IllegalStateException("Datei konnte nicht gelesen werden")
            }
            "${store.importJson(text)} Spiele aus dem Backup übernommen"
        } catch (e: Exception) {
            "Import fehlgeschlagen: ${e.localizedMessage}"
        }
    }
}

fun fmtMinutes(m: Int): String = when {
    m < 60 -> "$m Min."
    m % 60 == 0 -> "${m / 60} Std."
    else -> "${m / 60} Std. ${m % 60} Min."
}

fun fmtHours(minutes: Int): String {
    val h = minutes / 60.0
    return if (h >= 10) "${h.toInt()} Std." else String.format(java.util.Locale.GERMANY, "%.1f Std.", h)
}
