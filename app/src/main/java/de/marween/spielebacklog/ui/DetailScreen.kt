@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package de.marween.spielebacklog.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.marween.spielebacklog.AppViewModel
import de.marween.spielebacklog.Game
import de.marween.spielebacklog.GameData
import de.marween.spielebacklog.Net
import de.marween.spielebacklog.Platforms
import de.marween.spielebacklog.Status
import de.marween.spielebacklog.fmtHours
import de.marween.spielebacklog.fmtMinutes
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DetailScreen(vm: AppViewModel, g: Game, snack: SnackbarHostState, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val summaries by vm.summaries.collectAsStateWithLifecycle()
    var notes by remember(g.id) { mutableStateOf(g.notes) }
    var progress by remember(g.id) { mutableFloatStateOf(g.progress.toFloat()) }
    var confirmDelete by remember { mutableStateOf(false) }
    var editTime by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(g.id) { vm.loadSummary(g); vm.loadArt(g) }
    LaunchedEffect(g.sessionStart) { while (g.sessionStart > 0) { now = System.currentTimeMillis(); delay(15_000) } }
    // Notizen speichern, sobald man kurz aufhört zu tippen
    LaunchedEffect(notes) {
        if (notes != g.notes) { delay(800); vm.find(g.id)?.let { vm.update(it.copy(notes = notes)) } }
    }

    fun open(url: String) = de.marween.spielebacklog.Links.open(ctx, url)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") } },
                actions = { IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, "Löschen") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        },
        snackbarHost = { SnackbarHost(snack) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row {
                Cover(g.cover, g.title, Modifier.width(110.dp).height(150.dp), corner = 14)
                Spacer(Modifier.width(14.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(g.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    val meta = listOfNotNull(
                        GameData.fmtRelease(g.release, g.releasePrec).ifBlank { g.year.takeIf { it > 0 }?.toString() },
                        g.developer.ifBlank { null },
                    ).joinToString(" · ")
                    if (meta.isNotBlank()) Text(meta, color = Muted)
                    if (g.genres.isNotEmpty()) Text(g.genres.joinToString(" · "), color = Violet, fontSize = 13.sp)
                    if (g.platinum) Text("🏆 Platin geholt", color = Gold, fontWeight = FontWeight.SemiBold)
                }
            }

            Section("Status")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Status.entries.forEach { s ->
                    FilterChip(selected = g.status == s, onClick = { vm.setStatus(g, s) }, label = { Text("${s.emoji} ${s.label}") })
                }
            }

            Section("Plattform")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Platforms.all.forEach { p ->
                    FilterChip(selected = g.platform == p, onClick = { vm.update(g.copy(platform = p)) }, label = { Text("${Platforms.emoji(p)} $p") })
                }
            }

            Section("Bewertung")
            Row(verticalAlignment = Alignment.CenterVertically) {
                (1..10).forEach { i ->
                    Icon(
                        if (i <= g.rating) Icons.Filled.Star else Icons.Filled.StarBorder, "$i",
                        tint = if (i <= g.rating) Gold else Muted,
                        modifier = Modifier.size(28.dp).clickable { vm.update(g.copy(rating = if (g.rating == i) 0 else i)) }
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(if (g.rating > 0) "${g.rating}/10" else "–", fontWeight = FontWeight.Bold)
            }

            Section("Spielzeit")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(fmtHours(g.minutes), fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { editTime = true })
                FilledTonalIconButton(onClick = { vm.update(g.copy(minutes = (g.minutes - 30).coerceAtLeast(0))) }) { Icon(Icons.Filled.Remove, "−30 Min.") }
                FilledTonalIconButton(onClick = { vm.update(g.copy(minutes = g.minutes + 30)) }) { Icon(Icons.Filled.Add, "+30 Min.") }
                Spacer(Modifier.weight(1f))
                if (g.sessionStart > 0) {
                    Button(onClick = { vm.stopSession(g) }) {
                        Icon(Icons.Filled.Stop, null); Spacer(Modifier.width(4.dp))
                        Text(fmtMinutes(((now - g.sessionStart) / 60000).toInt().coerceAtLeast(0)))
                    }
                } else {
                    OutlinedButton(onClick = { vm.startSession(g) }) {
                        Icon(Icons.Filled.PlayArrow, null); Spacer(Modifier.width(4.dp)); Text("Spielen")
                    }
                }
            }
            Text("„Spielen“ startet eine Stoppuhr – nach dem Zocken einfach stoppen. Auf die Zahl tippen zum Ändern.", color = Muted, fontSize = 12.sp)

            Section("Fortschritt: ${progress.toInt()} %")
            Slider(
                value = progress, onValueChange = { progress = it }, valueRange = 0f..100f, steps = 19,
                onValueChangeFinished = { vm.update(g.copy(progress = progress.toInt())) }
            )

            if (g.platform == Platforms.PS5 || g.platform == Platforms.PSVR2) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("🏆 Platin-Trophäe", modifier = Modifier.weight(1f))
                    Switch(checked = g.platinum, onCheckedChange = { vm.update(g.copy(platinum = it)) })
                }
            }

            val df = SimpleDateFormat("d. MMM yyyy", Locale.GERMANY)
            val dates = listOfNotNull(
                "Hinzugefügt ${df.format(Date(g.addedAt))}",
                g.startedAt.takeIf { it > 0 }?.let { "angefangen ${df.format(Date(it))}" },
                g.finishedAt.takeIf { it > 0 }?.let { "durchgespielt ${df.format(Date(it))}" },
            ).joinToString(" · ")
            Text(dates, color = Muted, fontSize = 12.sp)

            Section("Notizen")
            OutlinedTextField(
                notes, { notes = it },
                placeholder = { Text("Wo war ich? Tipps, Codes, Mods …") },
                minLines = 3, modifier = Modifier.fillMaxWidth()
            )

            summaries[g.id]?.let { s ->
                Section("Über das Spiel")
                GermanText(s.text, keep = listOf(g.title), lineHeight = 21.sp)
                if (s.url.isNotBlank()) TextButton(onClick = { open(s.url) }) { Text("Weiterlesen bei Wikipedia") }
            }

            Section("Links")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (g.platform == Platforms.PS5 || g.platform == Platforms.PSVR2) {
                    OutlinedButton(onClick = { open("https://store.playstation.com/de-de/search/" + Uri.encode(g.title)) }) { Text("PS Store") }
                }
                if (g.platform == Platforms.QUEST) {
                    OutlinedButton(onClick = { open("https://www.meta.com/de-de/experiences/search/?q=" + Uri.encode(g.title)) }) { Text("Meta Store") }
                }
                if (g.link.contains("questports.com")) {
                    Button(onClick = { vm.openPortFor(g.link) }) { Text("Installationsanleitung (deutsch)") }
                }
                OutlinedButton(onClick = {
                    val video = de.marween.spielebacklog.Art.cached(de.marween.spielebacklog.Art.keyFor(g.wd, g.title))?.trailer ?: ""
                    de.marween.spielebacklog.Links.trailer(ctx, g.title, listOf(g.platform), video)
                }) { Text("Trailer") }
                OutlinedButton(onClick = { open("https://www.google.com/search?q=" + Net.enc(g.title + " Komplettlösung")) }) { Text("Komplettlösung") }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (editTime) {
        var h by remember { mutableStateOf((g.minutes / 60).toString()) }
        var m by remember { mutableStateOf((g.minutes % 60).toString()) }
        AlertDialog(
            onDismissRequest = { editTime = false },
            title = { Text("Spielzeit") },
            text = {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(h, { h = it.filter(Char::isDigit).take(5) }, label = { Text("Stunden") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(m, { m = it.filter(Char::isDigit).take(2) }, label = { Text("Minuten") }, singleLine = true, modifier = Modifier.weight(1f))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.update(g.copy(minutes = (h.toIntOrNull() ?: 0) * 60 + (m.toIntOrNull() ?: 0).coerceIn(0, 59)))
                    editTime = false
                }) { Text("Speichern") }
            },
            dismissButton = { TextButton(onClick = { editTime = false }) { Text("Abbrechen") } }
        )
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("${g.title} löschen?") },
        text = { Text("Bewertung, Spielzeit und Notizen gehen verloren.") },
        confirmButton = { TextButton(onClick = { confirmDelete = false; vm.delete(g) }) { Text("Löschen", color = Danger) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Abbrechen") } }
    )
}

@Composable
private fun Section(t: String) {
    Text(t, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(top = 4.dp))
}
