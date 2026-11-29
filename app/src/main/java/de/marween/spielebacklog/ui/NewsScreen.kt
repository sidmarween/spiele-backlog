package de.marween.spielebacklog.ui

import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import de.marween.spielebacklog.AppViewModel
import de.marween.spielebacklog.News
import de.marween.spielebacklog.NewsItem
import de.marween.spielebacklog.Port
import de.marween.spielebacklog.Status

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun NewsScreen(vm: AppViewModel) {
    var mode by rememberSaveable { mutableStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
            listOf("VR & PlayStation", "Quest-Mods").forEachIndexed { i, l ->
                SegmentedButton(selected = mode == i, onClick = { mode = i },
                    shape = SegmentedButtonDefaults.itemShape(i, 2)) { Text(l) }
            }
        }
        if (mode == 0) FeedList(vm) else PortList(vm)
    }
}

private fun open(ctx: android.content.Context, url: String) {
    if (url.isBlank()) return
    de.marween.spielebacklog.Links.open(ctx, url)
}

@Composable
private fun FeedList(vm: AppViewModel) {
    val st by vm.news.collectAsStateWithLifecycle()
    val seenAt by vm.newsSeenAt.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var source by rememberSaveable { mutableStateOf<String?>(null) }
    val seenBefore = remember { seenAt }
    LaunchedEffect(Unit) { vm.loadNews() }
    DisposableEffect(Unit) { onDispose { vm.markNewsSeen() } }

    val items = st.data?.items?.filter { source == null || it.source == source } ?: emptyList()
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                    item { FilterChip(selected = source == null, onClick = { source = null }, label = { Text("Alle") }) }
                    items(News.feeds.map { it.name }) { n ->
                        FilterChip(selected = source == n, onClick = { source = if (source == n) null else n }, label = { Text(n) })
                    }
                }
                IconButton(onClick = { vm.loadNews(force = true) }) { Icon(Icons.Filled.Refresh, "Neu laden") }
            }
        }
        if (st.loading && items.isEmpty()) item { Loading("News werden geladen …") }
        st.data?.failed?.takeIf { it.isNotEmpty() }?.let { f ->
            item { Text("Gerade nicht erreichbar: ${f.joinToString()}", color = Muted, fontSize = 12.sp) }
        }
        st.error?.let { e -> item { Text(e, color = Danger) } }
        items(items, key = { it.source + it.link + it.title }) { n ->
            NewsCard(n, isNew = seenBefore > 0 && n.date > seenBefore) { open(ctx, n.link) }
        }
    }
}

@Composable
private fun NewsCard(n: NewsItem, isNew: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick)
    ) {
        var failed by remember(n.image) { mutableStateOf(false) }
        if (n.image.isNotBlank() && !failed) {
            AsyncImage(model = n.image, contentDescription = null, contentScale = ContentScale.Crop,
                onError = { failed = true },
                modifier = Modifier.fillMaxWidth().aspectRatio(2f).background(CardHigh))
        }
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Badge(n.source, when (n.source) { "PlayStation Blog" -> Blue; "MIXED" -> Violet; else -> Green })
                if (isNew) Badge("NEU", Gold)
                if (n.date > 0) Text(DateUtils.getRelativeTimeSpanString(n.date).toString(), color = Muted, fontSize = 12.sp)
            }
            GermanText(n.title, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            if (n.summary.isNotBlank()) GermanText(n.summary, color = Muted, fontSize = 13.sp, maxLines = 3)
        }
    }
}

@Composable
private fun PortList(vm: AppViewModel) {
    val st by vm.ports.collectAsStateWithLifecycle()
    val seen by vm.seenPorts.collectAsStateWithLifecycle()
    val games by vm.games.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var q3 by rememberSaveable { mutableStateOf(true) }
    var status by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf<Port?>(null) }
    val seenSnapshot = remember(st.data != null) { seen }
    LaunchedEffect(Unit) { vm.loadPorts() }
    DisposableEffect(Unit) { onDispose { vm.markPortsSeen() } }

    val list = st.data?.filter { (!q3 || it.quest3) && (status == null || it.status == status) } ?: emptyList()
    val newOnes = list.filter { seenSnapshot != null && it.slug !in seenSnapshot }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                    item { FilterChip(selected = q3, onClick = { q3 = !q3 }, label = { Text("Läuft auf Quest 3") }) }
                    items(listOf("released" to "Fertig", "playable_beta" to "Beta", "in_development" to "In Arbeit")) { (k, l) ->
                        FilterChip(selected = status == k, onClick = { status = if (status == k) null else k }, label = { Text(l) })
                    }
                }
                IconButton(onClick = { vm.loadPorts(force = true) }) { Icon(Icons.Filled.Refresh, "Neu laden") }
            }
        }
        item {
            Text(
                "Fan-Ports klassischer PC- und Konsolenspiele für die Quest – aus dem offenen Katalog von QuestPorts.com. " +
                    "Meist brauchst du die Originaldateien des Spiels. Beschreibungen werden automatisch übersetzt.",
                color = Muted, fontSize = 12.sp
            )
        }
        if (st.loading && list.isEmpty()) item { Loading("QuestPorts wird geladen …") }
        st.error?.let { e -> item { Text(e, color = Danger) } }
        if (newOnes.isNotEmpty()) {
            item { Text("✨ Neu seit deinem letzten Besuch", fontWeight = FontWeight.Bold, color = Gold) }
            items(newOnes, key = { "n_" + it.slug }) { p ->
                PortCard(p, true, games.firstOrNull { it.link == p.url }?.status, { vm.openPort.value = p.slug }, { adding = p })
            }
            item { Text("Alle Ports – zuletzt aktualisiert zuerst", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp)) }
        }
        items(list.filter { it !in newOnes }, key = { it.slug }) { p ->
            PortCard(p, false, games.firstOrNull { it.link == p.url }?.status, { vm.openPort.value = p.slug }, { adding = p })
        }
        if (list.isNotEmpty()) item {
            TextButton(onClick = { open(ctx, "https://questports.com/") }) { Text("Alles auf QuestPorts.com ansehen") }
        }
    }

    adding?.let { p ->
        AddDialog(p.title, de.marween.spielebacklog.Platforms.PORT, showPlatform = false,
            onDismiss = { adding = null }) { s, _ -> vm.addPort(p, s) }
    }
}

@Composable
private fun PortCard(p: Port, isNew: Boolean, have: Status?, onOpen: () -> Unit, onAdd: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onOpen).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Cover(p.cover, p.title, Modifier.width(96.dp).height(56.dp), corner = 10)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(p.title, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (isNew) Badge("NEU", Gold)
                Badge(p.statusLabel, when (p.status) { "released" -> Green; "playable_beta" -> Blue; else -> Muted })
                if (p.sixDof) Badge("6DoF", Violet)
            }
            val meta = listOfNotNull(
                p.developer.ifBlank { null },
                p.version.ifBlank { null },
                p.updated.takeIf { it > 0 }?.let { "aktualisiert " + DateUtils.getRelativeTimeSpanString(it) },
            ).joinToString(" · ")
            if (meta.isNotEmpty()) Text(meta, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (p.description.isNotBlank()) GermanText(p.description, keep = listOf(p.title, p.originalGame, p.developer).filter { it.isNotBlank() }, color = Muted, fontSize = 12.sp, maxLines = 3)
        }
        if (have != null) Badge(have.emoji, statusColor(have))
        else TextButton(onClick = onAdd) { Text("+") }
    }
}

@Composable
private fun Loading(text: String) {
    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Text(text, color = Muted, modifier = Modifier.padding(top = 8.dp))
        }
    }
}
