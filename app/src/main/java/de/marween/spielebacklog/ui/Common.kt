@file:OptIn(ExperimentalLayoutApi::class)

package de.marween.spielebacklog.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import de.marween.spielebacklog.German
import de.marween.spielebacklog.Platforms
import de.marween.spielebacklog.Status

@Composable
fun Cover(url: String, title: String, modifier: Modifier, corner: Int = 12) {
    Box(
        modifier.clip(RoundedCornerShape(corner.dp)).background(CardHigh),
        contentAlignment = Alignment.Center
    ) {
        Text(title.take(1).uppercase(), fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Muted)
        if (url.isNotBlank()) {
            // „Hochformat|Ersatz“: wenn das erste Bild fehlt, wird das zweite genommen
            val parts = url.split('|')
            AsyncImage(
                model = parts[0], contentDescription = null, contentScale = ContentScale.Crop,
                error = if (parts.size > 1) coil.compose.rememberAsyncImagePainter(parts[1]) else null,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

/** Zeigt Text auf Deutsch: englische Texte werden auf dem Handy übersetzt (erst Original, dann Übersetzung). */
@Composable
fun GermanText(
    text: String,
    modifier: Modifier = Modifier,
    /** Namen, die nicht übersetzt werden dürfen (z. B. Spieltitel) */
    keep: List<String> = emptyList(),
    /** auch kurze Texte übersetzen, die nicht eindeutig englisch aussehen */
    force: Boolean = false,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    maxLines: Int = Int.MAX_VALUE,
    lineHeight: TextUnit = TextUnit.Unspecified,
) {
    val shown by produceState(German.cached(text) ?: text, text) {
        if (German.enabled && (force || German.looksEnglish(text)) && German.cached(text) == null)
            value = German.translate(text, force = force, keep = keep)
    }
    Text(shown, modifier = modifier, color = color, fontSize = fontSize, fontWeight = fontWeight,
        maxLines = maxLines, overflow = TextOverflow.Ellipsis, lineHeight = lineHeight)
}

/** Ergänzt fehlendes Cover und deutsche Beschreibung (Steam), sobald die Zeile sichtbar wird. */
@Composable
fun rememberResolved(h: de.marween.spielebacklog.Hit): de.marween.spielebacklog.Hit {
    val needs = h.cover.isBlank() || h.summaryLang != "de"
    val initial = de.marween.spielebacklog.Art.cached(h.key)
    val art by produceState(initial, h.key) {
        if (needs && value == null) value = de.marween.spielebacklog.Art.forHit(h)
    }
    val a = art ?: return h
    return h.copy(
        cover = h.cover.ifBlank { a.cover },
        summary = if (h.summaryLang != "de" && a.text.isNotBlank()) a.text else h.summary,
        summaryLang = if (h.summaryLang != "de" && a.text.isNotBlank()) "de" else h.summaryLang,
        steam = h.steam.ifBlank { a.steamId },
        trailer = h.trailer.ifBlank { a.trailer },
    )
}

@Composable
fun Badge(text: String, color: Color = Blue) {
    Box(
        Modifier.clip(RoundedCornerShape(8.dp)).background(color.copy(alpha = 0.18f))
            .padding(horizontal = 7.dp, vertical = 2.dp)
    ) { Text(text, color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
}

fun platformColor(p: String): Color = when (p) {
    "PS5", Platforms.PS5 -> Blue
    "PSVR2", Platforms.PSVR2 -> Violet
    "Quest", Platforms.QUEST, Platforms.PORT -> Green
    else -> Muted
}

fun statusColor(s: Status): Color = when (s) {
    Status.PLAYING -> Blue
    Status.BACKLOG -> Violet
    Status.WISHLIST -> Gold
    Status.DONE -> Green
    Status.PAUSED -> Muted
    Status.DROPPED -> Danger
}

/** Fragt Status und Plattform ab, bevor ein Spiel in die Bibliothek kommt. */
@Composable
fun AddDialog(
    title: String,
    platformDefault: String,
    statusDefault: Status = Status.BACKLOG,
    showPlatform: Boolean = true,
    onDismiss: () -> Unit,
    onAdd: (Status, String) -> Unit,
) {
    var status by remember { mutableStateOf(statusDefault) }
    var platform by remember { mutableStateOf(platformDefault) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Wohin damit?", color = Muted, fontSize = 13.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Status.entries.forEach { s ->
                        FilterChip(selected = status == s, onClick = { status = s }, label = { Text("${s.emoji} ${s.label}") })
                    }
                }
                if (showPlatform) {
                    Text("Plattform", color = Muted, fontSize = 13.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        Platforms.all.forEach { p ->
                            FilterChip(selected = platform == p, onClick = { platform = p }, label = { Text("${Platforms.emoji(p)} $p") })
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onAdd(status, platform); onDismiss() }) { Text("Hinzufügen") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } }
    )
}
