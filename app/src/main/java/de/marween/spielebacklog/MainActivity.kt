package de.marween.spielebacklog

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.mutableIntStateOf
import de.marween.spielebacklog.ui.BacklogRoot
import de.marween.spielebacklog.ui.BacklogTheme

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()
    private val tab = mutableIntStateOf(0)
    private val askNotify = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        German.warmUp()
        intent?.takeIf { it.hasExtra("tab") }?.let { tab.intValue = it.getIntExtra("tab", 0) }
        if (Build.VERSION.SDK_INT >= 33) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        ReleaseWorker.schedule(this)
        ReleaseWorker.scheduleExact(this, GameStore.get(this).games.value)
        setContent { BacklogTheme { BacklogRoot(vm, tab.intValue) { tab.intValue = it } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasExtra("tab")) tab.intValue = intent.getIntExtra("tab", 0)
    }
}
