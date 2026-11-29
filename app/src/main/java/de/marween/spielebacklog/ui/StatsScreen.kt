package de.marween.spielebacklog.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.marween.spielebacklog.AppViewModel
import de.marween.spielebacklog.Platforms
import de.marween.spielebacklog.Status
import de.marween.spielebacklog.fmtHours
import java.util.Calendar
import java.util.Locale

@Composable
fun StatsScreen(vm: AppViewModel) {
    val games by vm.games.collectAsStateWithLifecycle()
    if (games.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Text("Sobald Spiele in deiner Bibliothek sind, siehst du hier deine Statistik. 📊", color = Muted)
        }
        return
    }
    val done = games.filter { it.status == Status.DONE }
    val minutes = games.sumOf { it.minutes }
    val rated = games.filter { it.rating > 0 }
    val avg = if (rated.isEmpty()) 0.0 else rated.map { it.rating }.average()
    val backlog = games.count { it.status == Status.BACKLOG }
    val cal = Calendar.getInstance()
    val thisYear = cal.get(Calendar.YEAR)
    fun yearOf(ms: Long) = Calendar.getInstance().apply { timeInMillis = ms }.get(Calendar.YEAR)
    val perYear = (thisYear - 4..thisYear).map { y -> y to done.count { it.finishedAt > 0 && yearOf(it.finishedAt) == y } }
    val doneLast12 = done.count { it.finishedAt > System.currentTimeMillis() - 365L * 86400_000 }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Tile("Spiele", "${games.size}", Modifier.weight(1f))
                Tile("Durchgespielt", "${done.size}", Modifier.weight(1f), Green)
                Tile("Backlog", "$backlog", Modifier.weight(1f), Violet)
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Tile("Spielzeit", fmtHours(minutes), Modifier.weight(1f), Blue)
                Tile("Platin", "🏆 ${games.count { it.platinum }}", Modifier.weight(1f), Gold)
                Tile("∅ Wertung", if (avg > 0) String.format(Locale.GERMANY, "%.1f", avg) else "–", Modifier.weight(1f))
            }
        }
        if (backlog > 0) item {
            val text = if (doneLast12 > 0) {
                val years = backlog.toDouble() / doneLast12
                "Bei deinem Tempo (${doneLast12} Spiele im letzten Jahr) brauchst du etwa " +
                    (if (years < 1) "${(years * 12).toInt().coerceAtLeast(1)} Monate" else String.format(Locale.GERMANY, "%.1f Jahre", years)) +
                    " für deinen Backlog. 😅"
            } else "Noch kein Spiel im letzten Jahr durchgespielt – der Backlog wartet. 😉"
            Card { Text(text) }
        }
        item {
            Card {
                Text("Durchgespielt pro Jahr", fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                val max = (perYear.maxOfOrNull { it.second } ?: 0).coerceAtLeast(1)
                Row(Modifier.fillMaxWidth().height(140.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Bottom) {
                    perYear.forEach { (y, n) ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxHeight(), verticalArrangement = Arrangement.Bottom) {
                            Text("$n", fontSize = 12.sp, color = if (n > 0) MaterialTheme.colorScheme.onSurface else Muted)
                            Box(
                                Modifier.width(28.dp).height((100f * n / max).dp.coerceAtLeast(2.dp))
                                    .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                                    .background(if (y == thisYear) Blue else Blue.copy(alpha = 0.55f))
                            )
                            Text("$y", fontSize = 11.sp, color = Muted)
                        }
                    }
                }
            }
        }
        item {
            Card {
                Text("Nach Plattform", fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                val by = Platforms.all.map { p -> p to games.filter { it.platform == p } }.filter { it.second.isNotEmpty() }
                val maxN = by.maxOfOrNull { it.second.size } ?: 1
                by.forEach { (p, l) ->
                    Bar("${Platforms.emoji(p)} $p", l.size, maxN, platformColor(p),
                        "${l.size} · ${fmtHours(l.sumOf { it.minutes })}")
                }
            }
        }
        val genres = games.flatMap { it.genres }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(6)
        if (genres.isNotEmpty()) item {
            Card {
                Text("Lieblings-Genres", fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                val maxG = genres.first().value
                genres.forEach { (g, n) -> Bar(g, n, maxG, Violet, "$n") }
            }
        }
        val top = rated.sortedByDescending { it.rating }.take(5)
        if (top.isNotEmpty()) item {
            Card {
                Text("Deine Top 5", fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                top.forEachIndexed { i, g ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${i + 1}.", color = Muted, modifier = Modifier.width(24.dp))
                        Text(g.title, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("★ ${g.rating}", color = Gold, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        val most = games.filter { it.minutes > 0 }.sortedByDescending { it.minutes }.take(5)
        if (most.isNotEmpty()) item {
            Card {
                Text("Am längsten gespielt", fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                most.forEach { g ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Text(g.title, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(fmtHours(g.minutes), color = Blue)
                    }
                }
            }
        }
    }
}

@Composable
private fun Tile(label: String, value: String, modifier: Modifier, color: Color = MaterialTheme.colorScheme.onSurface) {
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(12.dp)
    ) {
        Text(value, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = color, maxLines = 1)
        Text(label, fontSize = 12.sp, color = Muted)
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(14.dp)
    ) { content() }
}

@Composable
private fun Bar(label: String, n: Int, max: Int, color: Color, right: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(label, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Text(right, fontSize = 13.sp, color = Muted)
        }
        Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(CardHigh)) {
            Box(Modifier.fillMaxWidth(n.toFloat() / max.coerceAtLeast(1)).fillMaxHeight().clip(RoundedCornerShape(4.dp)).background(color))
        }
    }
}
