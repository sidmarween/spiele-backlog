@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package de.marween.spielebacklog.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import de.marween.spielebacklog.AppViewModel
import de.marween.spielebacklog.German
import de.marween.spielebacklog.Links
import de.marween.spielebacklog.News
import de.marween.spielebacklog.Port
import de.marween.spielebacklog.Status

/** Die komplette QuestPorts-Seite eines Ports – auf Deutsch, mit Installationsanleitung. */
@Composable
fun PortScreen(vm: AppViewModel, p: Port, snack: SnackbarHostState, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val have = vm.portInLibrary(p)
    var adding by remember { mutableStateOf(false) }
    val keep = listOfNotNull(p.title, p.originalGame.ifBlank { null }, p.developer.ifBlank { null })

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(p.title, maxLines = 1) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        },
        snackbarHost = { SnackbarHost(snack) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Video-Vorschau oder Cover
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp)).background(CardHigh)
                .clickable(enabled = p.youtubeId.isNotBlank()) { Links.open(ctx, "https://www.youtube.com/watch?v=${p.youtubeId}") },
                contentAlignment = Alignment.Center) {
                val img = if (p.youtubeId.isNotBlank()) "https://i.ytimg.com/vi/${p.youtubeId}/hqdefault.jpg" else p.coverLarge
                if (img.isNotBlank()) AsyncImage(model = img, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                if (p.youtubeId.isNotBlank()) Icon(Icons.Filled.PlayCircle, "Video ansehen", tint = Color.White, modifier = Modifier.size(64.dp))
            }

            Text(p.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Badge(p.statusLabel, when (p.status) { "released" -> Green; "playable_beta" -> Blue; else -> Muted })
                Badge(News.categoryLabel(p.category), Violet)
                if (p.sixDof) Badge("6DoF-Steuerung", Violet)
                p.headsets.forEach { Badge(it, Green) }
            }
            if (p.description.isNotBlank()) GermanText(p.description, keep = keep, fontSize = 16.sp, lineHeight = 22.sp)

            // Steckbrief
            Card2 {
                Fact("Entwickler", p.developer, p.developerUrl)
                if (p.originalGame.isNotBlank()) Fact("Originalspiel", p.originalGame)
                if (p.version.isNotBlank()) Fact("Version", p.version)
                if (p.updated > 0) Fact("Aktualisiert", android.text.format.DateUtils.getRelativeTimeSpanString(p.updated).toString())
                if (p.workflowLabel.isNotBlank()) Fact("Installation", p.workflowLabel)
                if (p.locomotion.isNotEmpty()) FactTranslated("Fortbewegung", p.locomotion.joinToString(", "), keep)
                if (p.downloadSource.isNotBlank()) Fact("Download über", p.downloadSource)
            }

            if (p.baseGameStore.isNotBlank() || p.baseGameUrl.isNotBlank()) {
                Section2("Was du brauchst")
                if (p.baseGameStore.isNotBlank()) GermanText(p.baseGameStore, keep = keep, force = true, lineHeight = 21.sp)
                if (p.baseGameUrl.isNotBlank()) OutlinedButton(onClick = { Links.open(ctx, p.baseGameUrl) }) {
                    Text("Originalspiel kaufen" + (Regex("store\\.steampowered|gog\\.com|epicgames").find(p.baseGameUrl)?.let {
                        when { "steam" in it.value -> " (Steam)"; "gog" in it.value -> " (GOG)"; else -> " (Epic)" }
                    } ?: ""))
                }
            }

            if (p.storagePath.isNotBlank() && !p.storagePath.equals("N/A", true)) {
                Section2("Speicherort auf der Quest")
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(CardHigh).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(p.storagePath, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
                    IconButton(onClick = { copy(ctx, p.storagePath) }) { Icon(Icons.Filled.ContentCopy, "Kopieren") }
                }
            }

            if (p.installGuide.isNotBlank()) {
                Section2("Installationsanleitung")
                Markdown(p.installGuide, keep)
            }
            if (p.troubleshooting.isNotBlank()) {
                Section2("Hinweise & Problemlösung")
                Markdown(p.troubleshooting, keep)
            }

            Section2("Links")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (p.downloadUrl.isNotBlank()) Button(onClick = { Links.open(ctx, p.downloadUrl) }) { Text("Port herunterladen") }
                if (p.githubUrl.isNotBlank()) OutlinedButton(onClick = { Links.open(ctx, p.githubUrl) }) { Text("GitHub") }
                if (p.youtubeId.isNotBlank()) OutlinedButton(onClick = { Links.open(ctx, "https://www.youtube.com/watch?v=${p.youtubeId}") }) { Text("Video") }
                OutlinedButton(onClick = { Links.open(ctx, p.url) }) { Text("Original bei QuestPorts") }
            }
            Text("Den Download am besten am PC oder direkt im Quest-Browser öffnen und per SideQuest bzw. als APK installieren.",
                color = Muted, fontSize = 12.sp)

            if (have != null) {
                Text("In deiner Bibliothek: ${have.status.emoji} ${have.status.label}", fontWeight = FontWeight.SemiBold)
            } else {
                Button(onClick = { adding = true }, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text("Zu meinen Spielen hinzufügen") }
            }
            Text("Übersetzt aus dem englischen Original von QuestPorts.com – Pfade, Dateinamen und Befehle bleiben unverändert.",
                color = Muted, fontSize = 11.sp)
            Spacer(Modifier.height(24.dp))
        }
    }
    if (adding) AddDialog(p.title, de.marween.spielebacklog.Platforms.PORT, Status.BACKLOG, showPlatform = false,
        onDismiss = { adding = false }) { s, _ -> vm.addPort(p, s) }
}

private fun copy(ctx: Context, text: String) {
    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)?.setPrimaryClip(ClipData.newPlainText("Pfad", text))
    Toast.makeText(ctx, "Kopiert", Toast.LENGTH_SHORT).show()
}

@Composable
private fun Section2(t: String) {
    Text(t, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(top = 6.dp))
}

@Composable
private fun Card2(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) { content() }
}

@Composable
private fun Fact(label: String, value: String, url: String = "") {
    if (value.isBlank()) return
    val ctx = LocalContext.current
    Row {
        Text(label, color = Muted, modifier = Modifier.width(120.dp), fontSize = 14.sp)
        Text(value, fontSize = 14.sp, color = if (url.isNotBlank()) Blue else MaterialTheme.colorScheme.onSurface,
            modifier = if (url.isNotBlank()) Modifier.clickable { Links.open(ctx, url) } else Modifier)
    }
}

@Composable
private fun FactTranslated(label: String, value: String, keep: List<String>) {
    Row {
        Text(label, color = Muted, modifier = Modifier.width(120.dp), fontSize = 14.sp)
        GermanText(value, keep = keep, force = true, fontSize = 14.sp)
    }
}

// ---------------- Kleine Markdown-Darstellung mit Übersetzung ----------------

private data class MdLine(val kind: Char, val marker: String, val text: String)

private fun parseMd(md: String): List<MdLine> = md.replace("\r", "").lines().map { raw ->
    val l = raw.trimEnd()
    val h = Regex("^\\s*(#{1,6})\\s+(.*)$").find(l)
    val n = Regex("^\\s*(\\d+[.)])\\s+(.*)$").find(l)
    val b = Regex("^\\s*[-*•]\\s+(.*)$").find(l)
    when {
        l.isBlank() -> MdLine(' ', "", "")
        h != null -> MdLine('h', "", h.groupValues[2])
        n != null -> MdLine('n', n.groupValues[1], n.groupValues[2])
        b != null -> MdLine('b', "•", b.groupValues[1])
        else -> MdLine('p', "", l.trim())
    }
}

@Composable
private fun Markdown(md: String, keep: List<String>) {
    val lines = remember(md) { parseMd(md) }
    // Zeile für Zeile übersetzen (gespeichert, beim nächsten Mal sofort da)
    val translated by produceState(lines.map { German.cached(it.text) ?: it.text }, md) {
        if (!German.enabled) return@produceState
        val out = value.toMutableList()
        lines.forEachIndexed { i, l ->
            if (l.text.isNotBlank() && German.cached(l.text) == null) {
                out[i] = German.translate(l.text, force = true, keep = keep)
                value = out.toList()
            }
        }
    }
    val busy = German.enabled && lines.indices.any { lines[it].text.isNotBlank() && translated[it] == lines[it].text && German.cached(lines[it].text) == null }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (busy) Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
            Text("Wird übersetzt …", color = Muted, fontSize = 12.sp)
        }
        lines.forEachIndexed { i, l ->
            val t = translated.getOrElse(i) { l.text }
            when (l.kind) {
                ' ' -> Spacer(Modifier.height(2.dp))
                'h' -> Text(inline(t), fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Blue, modifier = Modifier.padding(top = 6.dp))
                'n', 'b' -> Row {
                    Text(l.marker, color = Blue, fontWeight = FontWeight.Bold, modifier = Modifier.width(26.dp))
                    Text(inline(t), lineHeight = 21.sp, modifier = Modifier.weight(1f))
                }
                else -> Text(inline(t), lineHeight = 21.sp)
            }
        }
    }
}

/** **fett**, `Code`, [Text](Link) und nackte Links */
private fun inline(s: String): AnnotatedString = buildAnnotatedString {
    val re = Regex("\\*\\*(.+?)\\*\\*|`([^`]+)`|\\[([^\\]]+)]\\((https?://[^)\\s]+)\\)|(https?://[^\\s)]+)")
    var pos = 0
    for (m in re.findAll(s)) {
        append(s.substring(pos, m.range.first))
        when {
            m.groupValues[1].isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(m.groupValues[1]) }
            m.groupValues[2].isNotEmpty() -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = Color(0xFF2A3150), color = Gold)) {
                append(" " + m.groupValues[2] + " ")
            }
            m.groupValues[3].isNotEmpty() -> withLink(LinkAnnotation.Url(m.groupValues[4],
                TextLinkStyles(SpanStyle(color = Blue, textDecoration = TextDecoration.Underline)))) { append(m.groupValues[3]) }
            else -> withLink(LinkAnnotation.Url(m.groupValues[5],
                TextLinkStyles(SpanStyle(color = Blue, textDecoration = TextDecoration.Underline)))) { append(m.groupValues[5]) }
        }
        pos = m.range.last + 1
    }
    append(s.substring(pos))
}
