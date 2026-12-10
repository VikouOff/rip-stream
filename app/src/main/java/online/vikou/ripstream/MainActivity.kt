package online.vikou.ripstream

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import online.vikou.ripstream.ui.AppState
import online.vikou.ripstream.ui.LocalPalette
import online.vikou.ripstream.ui.RipTheme
import online.vikou.ripstream.ui.Root
import online.vikou.ripstream.ui.Tab

class MainActivity : ComponentActivity() {
    private lateinit var state: AppState
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        state = AppState(applicationContext)
        handle(intent)

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)

        setContent {
            val settings by state.prefs.settings.collectAsState()
            RipTheme(settings) {
                val dark = LocalPalette.current.isDark
                SideEffect {
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = !dark
                        isAppearanceLightNavigationBars = !dark
                    }
                }
                Root(remember { state })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        intent?.getStringExtra(EXTRA_SHARED)?.let { state.pendingInput = it; state.tab = Tab.Home }
        if (intent?.getStringExtra(EXTRA_TAB) == "queue") state.tab = Tab.Queue
    }

    companion object {
        const val EXTRA_SHARED = "shared"
        const val EXTRA_TAB = "tab"
    }
}
