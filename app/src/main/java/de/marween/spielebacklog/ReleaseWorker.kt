package de.marween.spielebacklog

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/**
 * Läuft etwa alle 12 Stunden:
 * – aktualisiert Termine von Spielen auf Wunschliste/Backlog, die noch nicht erschienen sind
 * – erinnert am Erscheinungstag
 * – meldet neue Ports bei QuestPorts
 */
class ReleaseWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val c = applicationContext
        German.init(c)
        Art.init(c)
        val store = GameStore.get(c)
        val prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val quick = inputData.getBoolean("quick", false)
        if (!quick) runCatching { refreshDates(c, store) }
        runCatching { notifyDue(c, store) }
        scheduleExact(c, store.games.value)
        if (!quick && prefs.getBoolean("notifyPorts", true)) runCatching { ports(c) }
        return Result.success()
    }

    /**
     * Termine aller noch nicht erschienenen Spiele auf Wunschliste/Backlog auffrischen:
     * Wikidata, Steam (zeigt sicher, ob ein Spiel draußen ist) und die VR-Listen.
     */
    private suspend fun refreshDates(c: Context, store: GameStore) {
        val now = System.currentTimeMillis()
        val pending = store.games.value.filter { watched(it) && (it.release == 0L || it.releasePrec < 11 || it.release > now - 2 * 86400_000L) }
        if (pending.isEmpty()) return
        val found = HashMap<String, Pair<Long, Int>>() // Spiel-ID -> (Datum, Genauigkeit)
        val released = HashSet<String>()
        val steamIds = HashMap<String, String>()
        fun offer(id: String, d: Pair<Long, Int>) {
            val cur = found[id]
            if (cur == null || d.second > cur.second || (d.second == cur.second && d.first != cur.first)) found[id] = d
        }
        // 1) Wikidata
        val wd = pending.filter { it.wd.isNotBlank() }
        runCatching { GameData.releaseDates(wd.map { it.wd }) }.getOrNull()?.let { dates ->
            wd.forEach { g -> dates[g.wd]?.let { offer(g.id, it) } }
        }
        // 2) VR-Listen (UploadVR, PSVR2-Wikipedia)
        val vr = runCatching { VrReleases.uploadVr(c, true) }.getOrDefault(emptyList()) +
            runCatching { VrReleases.psvr2Wiki(c, false) }.getOrDefault(emptyList())
        if (vr.isNotEmpty()) {
            val byName = vr.associateBy { VrReleases.norm(it.hit.title) }
            pending.forEach { g -> byName[VrReleases.norm(g.title)]?.let { u -> if (u.hit.releasePrec > 0) offer(g.id, u.hit.release to u.hit.releasePrec) } }
        }
        // 3) Steam
        for (g in pending.take(40)) {
            val id = g.steam.ifBlank { runCatching { Art.find(Art.keyFor(g.wd, g.title), g.title, link = g.link).steamId }.getOrDefault("") }
            if (id.isBlank()) continue
            steamIds[g.id] = id
            val (out, text) = runCatching { Art.steamRelease(id) }.getOrNull() ?: continue
            if (out) released += g.id
            VrReleases.roughDate(text, null)?.let { offer(g.id, it) }
        }
        val todayStart = java.util.Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = now; set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        val announce = ArrayList<Game>()
        store.update { list ->
            list.map { g ->
                if (g !in pending) return@map g
                var n = g
                steamIds[g.id]?.let { if (n.steam.isBlank()) n = n.copy(steam = it) }
                found[g.id]?.let { (d, p) -> if (d != n.release || p != n.releasePrec) n = n.copy(release = d, releasePrec = p) }
                // Steam sagt „erschienen“, aber wir kennen kein passendes Datum → heute
                if (g.id in released && (n.releasePrec < 11 || n.release > now)) n = n.copy(release = todayStart, releasePrec = 11)
                // Termin steht neu fest (oder hat sich verschoben) → Bescheid geben
                if (n.status == Status.WISHLIST && n.releasePrec >= 11 && n.release > now &&
                    (g.releasePrec < 11 || dayKey(g.release) != dayKey(n.release))) announce += n
                n
            }
        }
        announce.forEach { g ->
            notify(c, notifId(g, 2), "📅 Termin für ${g.title}", "Erscheint am ${GameData.fmtRelease(g.release, g.releasePrec)} – du wirst an dem Tag erinnert.")
        }
    }

    private fun notifyDue(c: Context, store: GameStore) {
        val now = System.currentTimeMillis()
        val today = dayKey(now)
        val due = store.games.value.filter {
            watched(it) && it.releasePrec >= 11 && it.release > 0 && dayKey(it.release) <= today &&
                now - it.release < 14 * 86400_000L
        }
        due.forEach { g ->
            val heute = dayKey(g.release) == today
            notify(c, notifId(g, 1),
                if (heute) "🎉 Heute erscheint ${g.title}" else "🎉 ${g.title} ist erschienen",
                "Steht auf deiner ${if (g.status == Status.WISHLIST) "Wunschliste" else "Backlog-Liste"}" +
                    (if (g.platform.isNotBlank()) " (${g.platform})" else "") + ".")
        }
        if (due.isNotEmpty()) {
            val ids = due.map { it.id }.toSet()
            store.update { list -> list.map { if (it.id in ids) it.copy(notifiedRelease = true) else it } }
        }
    }

    private suspend fun ports(c: Context) {
        val prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val known = prefs.getStringSet("knownPorts", null)
        val ports = News.ports(c, force = true)
        val slugs = ports.map { it.slug }.toSet()
        if (known == null) { // erster Lauf: alles als bekannt merken
            prefs.edit().putStringSet("knownPorts", slugs).apply(); return
        }
        val fresh = ports.filter { it.slug !in known }
        if (fresh.isNotEmpty()) {
            val t = if (fresh.size == 1) "Neuer Quest-Port: ${fresh.first().title}" else "${fresh.size} neue Quest-Ports bei QuestPorts"
            notify(c, 50, "🛠️ $t", fresh.joinToString(", ") { it.title }, tab = 3)
            prefs.edit().putStringSet("knownPorts", known + slugs).apply()
        }
    }

    companion object {
        const val PREFS = "backlog"

        /** Diese Spiele bekommen eine Erinnerung zum Erscheinen */
        fun watched(g: Game) = !g.notifiedRelease && g.status in setOf(Status.WISHLIST, Status.BACKLOG)

        private fun notifId(g: Game, kind: Int) = 1000 + kind * 100000 + (g.id.hashCode() and 0xFFFF)

        /** Für jedes Spiel mit festem Termin eine Erinnerung am Erscheinungstag um 9 Uhr einplanen. */
        fun scheduleExact(c: Context, games: List<Game>) {
            val wm = WorkManager.getInstance(c)
            val now = System.currentTimeMillis()
            for (g in games) {
                val name = "release_" + g.id
                if (!watched(g) || g.releasePrec < 11 || g.release <= 0) { wm.cancelUniqueWork(name); continue }
                val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = g.release }
                val at = Calendar.getInstance(TimeZone.getTimeZone("Europe/Berlin")).apply {
                    clear(); set(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH), 9, 0)
                }.timeInMillis
                if (at <= now) continue // fällig: erledigt der nächste Lauf
                val req = androidx.work.OneTimeWorkRequestBuilder<ReleaseWorker>()
                    .setInitialDelay(at - now, TimeUnit.MILLISECONDS)
                    .setInputData(androidx.work.workDataOf("quick" to true))
                    .build()
                wm.enqueueUniqueWork(name, androidx.work.ExistingWorkPolicy.REPLACE, req)
            }
        }
        private const val CHANNEL = "releases"

        fun dayKey(ms: Long): Int {
            val cal = Calendar.getInstance(TimeZone.getTimeZone("Europe/Berlin")).apply { timeInMillis = ms }
            return cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR)
        }

        fun schedule(c: Context) {
            val req = PeriodicWorkRequestBuilder<ReleaseWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(c).enqueueUniquePeriodicWork("releases6", ExistingPeriodicWorkPolicy.KEEP, req)
            WorkManager.getInstance(c).cancelUniqueWork("releases")
        }

        fun notify(c: Context, id: Int, title: String, text: String, tab: Int = 0) {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return
            val nm = c.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Erscheinungstermine & Ports", NotificationManager.IMPORTANCE_DEFAULT))
            val open = PendingIntent.getActivity(
                c, id, Intent(c, MainActivity::class.java).putExtra("tab", tab).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val n = NotificationCompat.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_notif)
                .setColor(0xFF4A5BF0.toInt())
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            try { NotificationManagerCompat.from(c).notify(id, n) } catch (_: SecurityException) { }
        }
    }
}
