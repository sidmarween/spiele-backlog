package de.marween.spielebacklog.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.marween.spielebacklog.AppViewModel
import de.marween.spielebacklog.GameData
import de.marween.spielebacklog.Hit
import de.marween.spielebacklog.Status
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Composable
fun UpcomingScreen(vm: AppViewModel) {
    val st by vm.upcoming.collectAsStateWithLifecycle()
    val games by vm.games.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf("Alle") }
    var adding by remember { mutableStateOf<Hit?>(null) }
    LaunchedEffect(Unit) { vm.loadUpcoming() }

    val now = System.currentTimeMillis()
    val all = st.data ?: emptyList()
    val filtered = all.filter { u ->
        when (filter) {
            "VR" -> "PSVR2" in u.tags || "Quest" in u.tags
            "Alle" -> true
            else -> filter in u.tags
        }
    }
    val fresh = filtered.filter { it.hit.release <= now }.sortedByDescending { it.hit.release }
    val soon = filtered.filter { it.hit.release > now }
    val monthFmt = SimpleDateFormat("MMMM yyyy", Locale.GERMANY).apply { timeZone = TimeZone.getTimeZone("UTC") }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                    items(listOf("Alle", "VR", "PS5", "PSVR2", "Quest")) { f ->
                        FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f) })
                    }
                }
                IconButton(onClick = { vm.loadUpcoming(force = true) }) { Icon(Icons.Filled.Refresh, "Neu laden") }
            }
        }
        if (st.loading && all.isEmpty()) item {
            Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Text("Termine werden geladen …", color = Muted, modifier = Modifier.padding(top = 8.dp))
                }
            }
        }
        st.error?.let { e -> item { Text(e, color = Danger) } }
        if (!st.loading && st.data != null && filtered.isEmpty()) item {
            Text("Keine Termine gefunden.", color = Muted)
        }
        if (soon.isNotEmpty()) {
            item { Text("Demnächst", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(top = 4.dp)) }
            var lastMonth = ""
            var n = 0
            soon.forEach { u ->
                val m = when {
                    u.hit.releasePrec >= 10 -> monthFmt.format(Date(u.hit.release))
                    u.hit.releasePrec == 0 -> "Termin noch offen"
                    else -> "${u.hit.year} – genauer Termin offen"
                }
                if (m != lastMonth) {
                    lastMonth = m
                    item(key = "m_${n++}_$m") { Text(m, color = Muted, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp)) }
                }
                item(key = "s_" + u.hit.key) {
                    UpcomingRow(u, findIn(games, u.hit)?.status) { adding = u.hit }
                }
            }
        }
        if (fresh.isNotEmpty()) {
            item { Text("Gerade erschienen", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(top = 12.dp)) }
            items(fresh, key = { "f_" + it.hit.key }) { u ->
                UpcomingRow(u, findIn(games, u.hit)?.status) { adding = u.hit }
            }
        }
        if (all.isNotEmpty()) item {
            Text("Termine aus Wikidata – bei kleinen VR-Titeln kann etwas fehlen.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp))
        }
    }

    adding?.let { h ->
        val future = h.release > now
        GamePreviewSheet(h, findIn(games, h), vm.defaultPlatform(h),
            if (future) Status.WISHLIST else Status.BACKLOG,
            onDismiss = { adding = null }, onAdd = { r, s, p -> vm.addHit(r, s, p) },
            onOpen = { g -> adding = null; vm.openGame.value = g.id })
    }
}

@Composable
private fun UpcomingRow(u: GameData.Upcoming, have: Status?, onClick: () -> Unit) {
    val h = u.hit
    val date = h.whenText.ifBlank { GameData.fmtRelease(h.release, h.releasePrec) }
    HitRow(h.copy(platforms = u.tags), have, subtitle = "📅 $date", onClick = onClick)
}

/** Spiel in der Bibliothek finden – über Wikidata-ID oder, falls keine da ist, über den Namen. */
fun findIn(games: List<de.marween.spielebacklog.Game>, h: Hit): de.marween.spielebacklog.Game? =
    if (h.wd.isNotBlank()) games.firstOrNull { it.wd == h.wd } else games.firstOrNull { it.title.equals(h.title, true) }
