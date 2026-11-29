package de.marween.spielebacklog

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

/** Links und Trailer zuverlässig öffnen – auch aus Vorschau-Fenstern heraus. */
object Links {
    fun open(ctx: Context, url: String) {
        if (url.isBlank()) return
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            ctx.startActivity(i)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(ctx, "Keine App zum Öffnen gefunden", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(ctx, "Link konnte nicht geöffnet werden", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * Trailer: offizielles Steam-Video, wenn vorhanden – sonst gezielte YouTube-Suche
     * mit exaktem Namen und „VR game“/Plattform, damit z. B. bei „Automa“ nicht der Film „Automata“ kommt.
     */
    fun trailer(ctx: Context, title: String, platforms: Collection<String> = emptyList(), video: String = "") {
        if (video.startsWith("https://")) {
            val type = if (video.contains(".m3u8")) "application/x-mpegURL" else if (video.contains(".webm")) "video/webm" else "video/mp4"
            val i = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(video), type).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try { ctx.startActivity(i); return } catch (_: Exception) { /* kein Videoplayer → YouTube */ }
        }
        val vr = platforms.any { it.contains("Quest", true) || it.contains("VR", true) }
        val ps = platforms.any { it.startsWith("PS") }
        val suffix = when {
            vr && platforms.any { it == "PSVR2" } && platforms.none { it.contains("Quest", true) } -> "PS VR2 game trailer"
            vr -> "VR game trailer"
            ps -> "PS5 game trailer"
            else -> "game trailer"
        }
        val q = "\"$title\" $suffix"
        val yt = Intent(Intent.ACTION_SEARCH).setPackage("com.google.android.youtube")
            .putExtra("query", q).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            ctx.startActivity(yt)
        } catch (e: Exception) {
            open(ctx, "https://www.youtube.com/results?search_query=" + Net.enc(q))
        }
    }
}
