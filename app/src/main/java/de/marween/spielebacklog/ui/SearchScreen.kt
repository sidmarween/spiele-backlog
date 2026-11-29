package de.marween.spielebacklog.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.marween.spielebacklog.AppViewModel
import de.marween.spielebacklog.Hit
import de.marween.spielebacklog.Platforms
import de.marween.spielebacklog.Status

@Composable
fun SearchScreen(vm: AppViewModel) {
    val q by vm.query.collectAsStateWithLifecycle()
    val res by vm.results.collectAsStateWithLifecycle()
    val games by vm.games.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf<Hit?>(null) }
    var manual by remember { mutableStateOf(false) }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            OutlinedTextField(
                q, { vm.search(it) },
                placeholder = { Text("Spiel suchen, z. B. Horizon, Asgard's Wrath …") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = { if (q.isNotEmpty()) IconButton(onClick = { vm.search("") }) { Icon(Icons.Filled.Clear, "Leeren") } },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { vm.search(q, immediate = true) }),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (res.loading) item {
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator() }
        }
        res.error?.let { e -> item { Text(e, color = Danger) } }
        val list = res.data
        if (list != null && list.isEmpty() && !res.loading) item {
            Text("Nichts gefunden. Gerade bei kleineren VR-Spielen fehlen manchmal Einträge – trag es einfach selbst ein.", color = Muted)
        }
        items(list ?: emptyList(), key = { it.key }) { h ->
            val have = games.firstOrNull { it.wd == h.wd }
            HitRow(h, have?.status, onClick = { adding = h })
        }
        item {
            Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (q.isBlank()) {
                    Text("🔎", fontSize = 48.sp)
                    Text("Durchsucht eine freie Spiele-Datenbank. PS5-, PSVR2- und Quest-Spiele stehen oben.",
                        color = Muted, modifier = Modifier.padding(vertical = 8.dp))
                }
                OutlinedButton(onClick = { manual = true }) { Text("Spiel selbst eintragen") }
            }
        }
    }

    adding?.let { h ->
        GamePreviewSheet(h, games.firstOrNull { it.wd == h.wd }, vm.defaultPlatform(h),
            if (h.release > System.currentTimeMillis()) Status.WISHLIST else Status.BACKLOG,
            onDismiss = { adding = null }, onAdd = { r, s, p -> vm.addHit(r, s, p) },
            onOpen = { g -> adding = null; vm.openGame.value = g.id })
    }
    if (manual) ManualDialog(q, onDismiss = { manual = false }) { title, s, p -> vm.addManual(title, p, s) }
}

@Composable
fun HitRow(hit: Hit, have: Status?, subtitle: String? = null, onClick: () -> Unit) {
    val h = rememberResolved(hit)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Cover(h.cover, h.title, Modifier.width(66.dp).height(88.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(h.title, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val meta = subtitle ?: listOfNotNull(h.year.takeIf { it > 0 }?.toString(), h.developer.ifBlank { null }, h.genres.firstOrNull()).joinToString(" · ")
            if (meta.isNotEmpty()) Text(meta, color = if (subtitle != null) Gold else Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val about = h.summary.ifBlank { h.desc }
            if (about.isNotBlank()) GermanText(about, keep = listOf(h.title), color = Muted, fontSize = 12.sp, maxLines = 2)
            if (h.platforms.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                h.platforms.take(5).forEach { Badge(it, platformColor(it)) }
            }
        }
        if (have != null) Badge("${have.emoji} ${have.label}", statusColor(have))
        else FilledTonalIconButton(onClick = onClick, modifier = Modifier.size(40.dp)) { Icon(Icons.Filled.Add, "Hinzufügen") }
    }
}

@Composable
private fun ManualDialog(prefill: String, onDismiss: () -> Unit, onAdd: (String, Status, String) -> Unit) {
    var title by remember { mutableStateOf(prefill) }
    var step2 by remember { mutableStateOf(false) }
    if (!step2) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Spiel eintragen") },
            text = {
                OutlinedTextField(title, { title = it }, label = { Text("Name des Spiels") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            },
            confirmButton = { androidx.compose.material3.TextButton(enabled = title.isNotBlank(), onClick = { step2 = true }) { Text("Weiter") } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Abbrechen") } }
        )
    } else {
        AddDialog(title, Platforms.PS5, onDismiss = onDismiss) { s, p -> onAdd(title, s, p) }
    }
    Spacer(Modifier.height(0.dp))
}
