package de.marween.spielebacklog.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.marween.spielebacklog.AppViewModel
import de.marween.spielebacklog.Game
import de.marween.spielebacklog.GameData
import de.marween.spielebacklog.Platforms
import de.marween.spielebacklog.Status
import de.marween.spielebacklog.fmtHours
import de.marween.spielebacklog.fmtMinutes
import kotlinx.coroutines.delay

private val sorts = listOf("Zuletzt geändert", "Name", "Bewertung", "Spielzeit", "Erscheinung")

@Composable
fun LibraryScreen(vm: AppViewModel, onAdd: () -> Unit) {
    val games by vm.games.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf<String?>(null) } // Status-Name oder null = Start
    var platform by rememberSaveable { mutableStateOf<String?>(null) }
    var sort by rememberSaveable { mutableStateOf(0) }
    var sortMenu by remember { mutableStateOf(false) }

    // Zähler für laufende Sitzungen
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val running = games.any { it.sessionStart > 0 }
    LaunchedEffect(running) { while (running) { delay(30_000); now = System.currentTimeMillis() } }

    val byPlatform = games.filter { platform == null || it.platform == platform }
    val counts = Status.entries.associateWith { s -> byPlatform.count { it.status == s } }
    val statusFilter = filter?.let { Status.of(it) }
    val shown = byPlatform.filter { statusFilter == null || it.status == statusFilter }.let { l ->
        when (sort) {
            1 -> l.sortedBy { it.title.lowercase() }
            2 -> l.sortedByDescending { it.rating }
            3 -> l.sortedByDescending { it.minutes }
            4 -> l.sortedBy { if (it.release == 0L) Long.MAX_VALUE else it.release }
            else -> l.sortedByDescending { it.updatedAt }
        }
    }.let { l ->
        // Ohne Filter: „Spiele ich“ immer oben
        if (statusFilter == null) l.sortedBy { if (it.status == Status.PLAYING) 0 else 1 } else l
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { FilterChip(selected = filter == null, onClick = { filter = null }, label = { Text("Alle ${byPlatform.size}") }) }
                    items(Status.entries.filter { (counts[it] ?: 0) > 0 || it == Status.PLAYING || it == Status.BACKLOG }) { s ->
                        FilterChip(
                            selected = filter == s.name,
                            onClick = { filter = if (filter == s.name) null else s.name },
                            label = { Text("${s.emoji} ${s.label} ${counts[s] ?: 0}") }
                        )
                    }
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                        items(Platforms.all.filter { p -> games.any { it.platform == p } }) { p ->
                            FilterChip(selected = platform == p, onClick = { platform = if (platform == p) null else p },
                                label = { Text("${Platforms.emoji(p)} $p", fontSize = 12.sp) })
                        }
                    }
                    Box {
                        IconButton(onClick = { sortMenu = true }) { Icon(Icons.Filled.Sort, "Sortieren") }
                        DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                            sorts.forEachIndexed { i, s ->
                                DropdownMenuItem(text = { Text((if (i == sort) "✓ " else "   ") + s) }, onClick = { sort = i; sortMenu = false })
                            }
                        }
                    }
                }
            }
            if (games.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(top = 48.dp, start = 16.dp, end = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("🎮", fontSize = 64.sp)
                    Spacer(Modifier.height(12.dp))
                    Text("Noch keine Spiele", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        "Tipp auf „Spiel“, such nach deinen PS5-, PSVR2- und Quest-Spielen und sortiere sie ein: " +
                            "Spiele ich, Backlog, Wunschliste oder Durchgespielt.",
                        color = Muted, textAlign = TextAlign.Center
                    )
                }
            } else if (shown.isEmpty()) item {
                Text("Hier ist nichts.", color = Muted, modifier = Modifier.padding(16.dp))
            }
            items(shown, key = { it.id }) { g ->
                GameCard(g, now,
                    onClick = { vm.openGame.value = g.id },
                    onSession = { if (g.sessionStart > 0) vm.stopSession(g) else vm.startSession(g) })
            }
        }
        ExtendedFloatingActionButton(
            onClick = onAdd,
            icon = { Icon(Icons.Filled.Add, null) },
            text = { Text("Spiel") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)
        )
    }
}

@Composable
fun GameCard(g: Game, now: Long, onClick: () -> Unit, onSession: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Cover(g.cover, g.title, Modifier.width(60.dp).height(80.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(g.title, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Badge(g.platform, platformColor(g.platform))
                Badge("${g.status.emoji} ${g.status.label}", statusColor(g.status))
                if (g.platinum) Text("🏆", fontSize = 14.sp)
            }
            val info = buildList {
                if (g.rating > 0) add("★ ${g.rating}/10")
                if (g.minutes > 0) add(fmtHours(g.minutes))
                if (g.release > now) add("erscheint " + GameData.fmtRelease(g.release, g.releasePrec))
                else if (g.status == Status.WISHLIST && g.year > 0) add("${g.year}")
            }.joinToString(" · ")
            if (info.isNotEmpty()) Text(info, color = Muted, fontSize = 13.sp)
            if (de.marween.spielebacklog.ReleaseWorker.watched(g) && g.status == Status.WISHLIST && (g.release == 0L || g.release > now - 86400_000L)) {
                val txt = if (g.releasePrec >= 11 && g.release > 0) "🔔 Erinnerung am ${GameData.fmtRelease(g.release, g.releasePrec)}"
                    else "🔔 Erinnerung, sobald es erscheint"
                Text(txt, color = Gold, fontSize = 12.sp)
            }
            if (g.sessionStart > 0) {
                Text("▶ läuft seit ${fmtMinutes(((now - g.sessionStart) / 60000).toInt().coerceAtLeast(0))}", color = Green, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            if (g.status == Status.PLAYING && g.progress > 0) {
                LinearProgressIndicator(progress = { g.progress / 100f }, modifier = Modifier.fillMaxWidth().padding(top = 2.dp))
            }
        }
        if (g.status == Status.PLAYING || g.sessionStart > 0) {
            FilledTonalIconButton(onClick = onSession, modifier = Modifier.size(44.dp)) {
                Icon(if (g.sessionStart > 0) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                    if (g.sessionStart > 0) "Sitzung beenden" else "Sitzung starten")
            }
        }
    }
}
