@file:OptIn(ExperimentalMaterial3Api::class)

package de.marween.spielebacklog.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Newspaper
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideogameAsset
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.marween.spielebacklog.AppViewModel
import de.marween.spielebacklog.BuildConfig
import de.marween.spielebacklog.Game
import de.marween.spielebacklog.Status
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val tabs = listOf(
    "Bibliothek" to Icons.Filled.VideogameAsset,
    "Suchen" to Icons.Filled.Search,
    "Neu & bald" to Icons.Filled.Event,
    "News" to Icons.Filled.Newspaper,
    "Statistik" to Icons.Filled.BarChart,
)

@Composable
fun BacklogRoot(vm: AppViewModel, tab: Int, setTab: (Int) -> Unit) {
    val msg by vm.message.collectAsStateWithLifecycle()
    val openId by vm.openGame.collectAsStateWithLifecycle()
    val games by vm.games.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    var settings by remember { mutableStateOf(false) }
    var pick by remember { mutableStateOf<Game?>(null) }
    var noPick by remember { mutableStateOf(false) }

    LaunchedEffect(msg) { msg?.let { snack.showSnackbar(it); vm.message.value = null } }

    val portSlug by vm.openPort.collectAsStateWithLifecycle()
    val portsState by vm.ports.collectAsStateWithLifecycle()
    val port = portSlug?.let { s -> portsState.data?.firstOrNull { it.slug == s } }
    if (port != null) {
        BackHandler { vm.openPort.value = null }
        PortScreen(vm, port, snack) { vm.openPort.value = null }
        return
    }

    val open = games.firstOrNull { it.id == openId }
    if (open != null) {
        BackHandler { vm.openGame.value = null }
        DetailScreen(vm, open, snack) { vm.openGame.value = null }
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (tab == 0) "Spiele-Backlog" else tabs[tab].first, fontWeight = FontWeight.Bold) },
                actions = {
                    if (tab == 0) IconButton(onClick = {
                        pick = vm.randomPick(false); noPick = pick == null
                    }) { Icon(Icons.Filled.Casino, "Was spiele ich als Nächstes?") }
                    IconButton(onClick = { settings = true }) { Icon(Icons.Filled.Settings, "Einstellungen") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                tabs.forEachIndexed { i, (label, icon) ->
                    NavigationBarItem(
                        selected = tab == i, onClick = { setTab(i) },
                        icon = { Icon(icon, null) },
                        label = { Text(label, fontSize = 11.sp, maxLines = 1) }
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snack) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize().imePadding()) {
            when (tab) {
                0 -> LibraryScreen(vm) { setTab(1) }
                1 -> SearchScreen(vm)
                2 -> UpcomingScreen(vm)
                3 -> NewsScreen(vm)
                else -> StatsScreen(vm)
            }
        }
    }

    if (settings) SettingsDialog(vm) { settings = false }
    pick?.let { g ->
        AlertDialog(
            onDismissRequest = { pick = null },
            title = { Text("🎲 Wie wär's mit …") },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Cover(g.cover, g.title, Modifier.width(140.dp).height(190.dp))
                    Spacer(Modifier.height(10.dp))
                    Text(g.title, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    Text(g.platform + (g.genres.firstOrNull()?.let { " · $it" } ?: ""), color = Muted)
                }
            },
            confirmButton = { TextButton(onClick = { vm.setStatus(g, Status.PLAYING); pick = null }) { Text("Jetzt anfangen") } },
            dismissButton = {
                Row {
                    TextButton(onClick = { pick = vm.randomPick(false) }) { Text("Nochmal würfeln") }
                    TextButton(onClick = { pick = vm.randomPick(true) ?: g }) { Text("Nur VR") }
                }
            }
        )
    }
    if (noPick) AlertDialog(
        onDismissRequest = { noPick = false },
        title = { Text("Backlog ist leer") },
        text = { Text("Setz ein paar Spiele auf „Backlog“, dann würfelt die App dir eins aus.") },
        confirmButton = { TextButton(onClick = { noPick = false }) { Text("OK") } }
    )
}

@Composable
private fun SettingsDialog(vm: AppViewModel, onClose: () -> Unit) {
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let { vm.exportTo(it) }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.importFrom(it) }
    }
    var ports by remember { mutableStateOf(vm.notifyPorts) }
    var translate by remember { mutableStateOf(vm.translate) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Einstellungen") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Bei neuen Quest-Ports benachrichtigen", modifier = Modifier.weight(1f))
                    Switch(checked = ports, onCheckedChange = { ports = it; vm.notifyPorts = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Englische Texte ins Deutsche übersetzen", modifier = Modifier.weight(1f))
                    Switch(checked = translate, onCheckedChange = { translate = it; vm.translate = it })
                }
                Text(
                    "Die Übersetzung läuft direkt auf dem Handy. Beim ersten Mal wird einmalig ein Sprachpaket (ca. 30 MB) geladen.",
                    color = Muted, fontSize = 13.sp
                )
                Text(
                    "Am Erscheinungstag bekommst du automatisch eine Erinnerung für Spiele auf Wunschliste und Backlog.",
                    color = Muted, fontSize = 13.sp
                )
                Text("Deine Liste liegt nur auf diesem Handy. Mach ab und zu ein Backup:", color = Muted, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        val d = SimpleDateFormat("yyyy-MM-dd", Locale.GERMANY).format(Date())
                        exporter.launch("spiele-backlog-$d.json")
                    }) { Text("Backup speichern") }
                    TextButton(onClick = { importer.launch(arrayOf("application/json", "text/plain", "*/*")) }) {
                        Text("Backup laden")
                    }
                }
                Text(
                    "Spieledaten: Wikidata & Wikipedia · News: MIXED, UploadVR, PlayStation Blog · Ports: QuestPorts.com",
                    color = Muted, fontSize = 12.sp
                )
                Text("Version ${BuildConfig.VERSION_NAME} · © marween", color = Muted, fontSize = 12.sp)
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Schließen") } }
    )
}
