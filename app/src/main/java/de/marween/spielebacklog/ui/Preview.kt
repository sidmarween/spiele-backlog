@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package de.marween.spielebacklog.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.marween.spielebacklog.Game
import de.marween.spielebacklog.GameData
import de.marween.spielebacklog.Hit
import de.marween.spielebacklog.Net
import de.marween.spielebacklog.Platforms
import de.marween.spielebacklog.Status

/** Vorschau eines Spiels mit Cover, Termin, Beschreibung – und direkt einsortieren. */
@Composable
fun GamePreviewSheet(
    hit: Hit,
    have: Game?,
    platformDefault: String,
    statusDefault: Status,
    onDismiss: () -> Unit,
    onAdd: (Hit, Status, String) -> Unit,
    onOpen: (Game) -> Unit,
) {
    val h = rememberResolved(hit)
    val ctx = LocalContext.current
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var status by remember { mutableStateOf(statusDefault) }
    var platform by remember { mutableStateOf(platformDefault) }
    fun open(url: String) = de.marween.spielebacklog.Links.open(ctx, url)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row {
                Cover(h.cover, h.title, Modifier.width(120.dp).height(165.dp), corner = 14)
                Spacer(Modifier.width(14.dp))
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(h.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    val date = h.whenText.ifBlank { GameData.fmtRelease(h.release, h.releasePrec) }
                    if (date.isNotBlank()) {
                        val future = h.release > System.currentTimeMillis()
                        Text((if (future) "Erscheint " else "Erschienen ") + date, color = if (future) Gold else Muted, fontWeight = FontWeight.SemiBold)
                    }
                    if (h.developer.isNotBlank()) Text(h.developer, color = Muted, fontSize = 13.sp)
                    if (h.genres.isNotEmpty()) Text(h.genres.joinToString(" · "), color = Violet, fontSize = 13.sp)
                    if (h.platforms.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        h.platforms.forEach { Badge(it, platformColor(it)) }
                    }
                }
            }
            val text = h.summary.ifBlank { h.desc }
            if (text.isNotBlank()) GermanText(text, keep = listOf(h.title), lineHeight = 21.sp)
            else {
                val vr = h.platforms.filter { it == "Quest" || it == "PSVR2" || it == "PC VR" }
                val kind = if (vr.isNotEmpty()) "VR-Spiel" else "Spiel"
                val on = h.platforms.joinToString(", ") { if (it == "Quest") "Meta Quest" else if (it == "PSVR2") "PS VR2" else it }
                val date = h.whenText.ifBlank { GameData.fmtRelease(h.release, h.releasePrec) }
                val future = h.release > System.currentTimeMillis()
                Text(
                    buildString {
                        append("$kind")
                        if (on.isNotBlank()) append(" für $on")
                        if (h.developer.isNotBlank()) append(" von ${h.developer}")
                        append(". ")
                        if (date.isNotBlank()) append(if (future) "Erscheint $date. " else "Erschienen $date. ")
                        append("Eine ausführliche Beschreibung gibt es noch nicht – schau dir am besten den Trailer an.")
                    },
                    color = Muted, lineHeight = 21.sp
                )
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { de.marween.spielebacklog.Links.trailer(ctx, h.title, h.platforms, h.trailer) }) {
                    Text(if (h.trailer.isNotBlank()) "▶ Trailer" else "Trailer")
                }
                if (h.link.isNotBlank())
                    OutlinedButton(onClick = { open(h.link) }) { Text(if (h.link.contains("meta.com")) "Meta Store" else "Infoseite") }
                if (h.steam.isNotBlank())
                    OutlinedButton(onClick = { open("https://store.steampowered.com/app/${h.steam}/") }) { Text("Steam") }
                if (h.platforms.any { it == "PS5" || it == "PSVR2" })
                    OutlinedButton(onClick = { open("https://store.playstation.com/de-de/search/" + Uri.encode(h.title)) }) { Text("PS Store") }
                if (h.enTitle.isNotBlank() || h.deTitle.isNotBlank()) OutlinedButton(onClick = {
                    open(if (h.deTitle.isNotBlank()) "https://de.wikipedia.org/wiki/" + Uri.encode(h.deTitle.replace(' ', '_'))
                    else "https://en.wikipedia.org/wiki/" + Uri.encode(h.enTitle.replace(' ', '_')))
                }) { Text("Wikipedia") }
            }

            if (have != null) {
                Text("In deiner Bibliothek: ${have.status.emoji} ${have.status.label}", fontWeight = FontWeight.SemiBold)
                Button(onClick = { onOpen(have) }, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text("Öffnen") }
            } else {
                Text("Einsortieren", fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(Status.WISHLIST, Status.BACKLOG, Status.PLAYING, Status.DONE).forEach { s ->
                        FilterChip(selected = status == s, onClick = { status = s }, label = { Text("${s.emoji} ${s.label}") })
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Platforms.all.filter { it != Platforms.PORT }.forEach { p ->
                        FilterChip(selected = platform == p, onClick = { platform = p }, label = { Text("${Platforms.emoji(p)} $p") })
                    }
                }
                Button(onClick = { onAdd(h, status, platform); onDismiss() }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                    Text("Zu „${status.label}“ hinzufügen")
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
