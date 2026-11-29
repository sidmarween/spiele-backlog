package de.marween.spielebacklog

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object Net {
    const val BROWSER_UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36"
    const val UA = "SpieleBacklog/1.0 (Android; privates Spiele-Tagebuch; github.com/sidmarween/spiele-backlog)"

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    suspend fun get(url: String, accept: String = "*/*", timeout: Int = 30000, ua: String = UA): String = withContext(Dispatchers.IO) {
        var u = URL(url)
        repeat(6) {
            val c = u.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 15000
            c.readTimeout = timeout
            c.setRequestProperty("User-Agent", ua)
            c.setRequestProperty("Accept", accept)
            c.setRequestProperty("Accept-Language", "de-DE,de;q=0.9,en;q=0.7")
            try {
                val code = c.responseCode
                if (code in 300..399) {
                    u = URL(u, c.getHeaderField("Location") ?: throw IOException("Weiterleitung ohne Ziel"))
                    return@repeat
                }
                if (code !in 200..299) throw IOException("Server antwortet nicht (Fehler $code)")
                return@withContext c.inputStream.bufferedReader().use { it.readText() }
            } finally {
                c.disconnect()
            }
        }
        throw IOException("Zu viele Weiterleitungen")
    }

    /** Mit Zwischenspeicher: höchstens alle [maxAgeMs] neu laden, offline den alten Stand nehmen. */
    suspend fun cached(ctx: Context, key: String, maxAgeMs: Long, force: Boolean = false, load: suspend () -> String): String {
        val f = File(ctx.cacheDir, "net_$key.txt")
        if (!force && f.exists() && System.currentTimeMillis() - f.lastModified() < maxAgeMs) {
            return withContext(Dispatchers.IO) { f.readText() }
        }
        return try {
            val txt = load()
            withContext(Dispatchers.IO) { f.writeText(txt) }
            txt
        } catch (e: Exception) {
            if (f.exists()) withContext(Dispatchers.IO) { f.readText() } else throw e
        }
    }
}
