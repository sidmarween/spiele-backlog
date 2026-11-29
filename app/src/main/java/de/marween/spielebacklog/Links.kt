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

    /** Trailer: direkt in der YouTube-App suchen, sonst im Browser. */
    fun trailer(ctx: Context, title: String) {
        val q = "$title trailer deutsch"
        val yt = Intent(Intent.ACTION_SEARCH).setPackage("com.google.android.youtube")
            .putExtra("query", q).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            ctx.startActivity(yt)
        } catch (e: Exception) {
            open(ctx, "https://www.youtube.com/results?search_query=" + Net.enc(q))
        }
    }
}
