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
        val store = GameStore.get(c)
        val prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        runCatching { releases(c, store) }
        if (prefs.getBoolean("notifyPorts", true)) runCatching { ports(c) }
        return Result.success()
    }

    private suspend fun releases(c: Context, store: GameStore) {
        val now = System.currentTimeMillis()
        val pending = store.games.value.filter {
            it.wd.isNotBlank() && !it.notifiedRelease && it.status in setOf(Status.WISHLIST, Status.BACKLOG) &&
                (it.release == 0L || it.release > now - 86400_000L * 2)
        }
        if (pending.isNotEmpty()) {
            val dates = runCatching { GameData.releaseDates(pending.map { it.wd }) }.getOrDefault(emptyMap())
            store.update { list ->
                list.map { g ->
                    val d = dates[g.wd]
                    if (d != null && g in pending && (d.first != g.release || d.second != g.releasePrec))
                        g.copy(release = d.first, releasePrec = d.second) else g
                }
            }
        }
        val today = dayKey(now)
        val due = store.games.value.filter {
            !it.notifiedRelease && it.releasePrec >= 11 && it.release > 0 &&
                it.status in setOf(Status.WISHLIST, Status.BACKLOG) && dayKey(it.release) <= today &&
                now - it.release < 7 * 86400_000L
        }
        due.forEachIndexed { i, g ->
            notify(c, 100 + i, "🎉 Heute erscheint ${g.title}", "Steht bei dir auf „${g.status.label}“.")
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
        private const val CHANNEL = "releases"

        fun dayKey(ms: Long): Int {
            val cal = Calendar.getInstance(TimeZone.getTimeZone("Europe/Berlin")).apply { timeInMillis = ms }
            return cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR)
        }

        fun schedule(c: Context) {
            val req = PeriodicWorkRequestBuilder<ReleaseWorker>(12, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(c).enqueueUniquePeriodicWork("releases", ExistingPeriodicWorkPolicy.KEEP, req)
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
