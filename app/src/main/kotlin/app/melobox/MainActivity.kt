package app.melobox

import app.melobox.ui.DemoShots
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import android.graphics.Color
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.melobox.ui.theme.Appearance
import app.melobox.ui.theme.isDark
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import app.melobox.ui.MeloboxRoot
import app.melobox.ui.theme.MeloboxTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Keep the system splash until the first real screen can be drawn (settings loaded),
        // instead of flashing an empty window on cold start.
        var ready = false
        installSplashScreen().setKeepOnScreenCondition { !ready }
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as MeloboxApp).container
        DemoShots.handle(intent, container)
        setContent {
            val appearance by container.appearance.collectAsState()
            val a = appearance ?: Appearance()
            // The splash goes away once both are true, in whatever order they arrive.
            var rootReady by remember { mutableStateOf(false) }
            LaunchedEffect(rootReady, appearance) { if (rootReady && appearance != null) ready = true }
            val dark = a.isDark()
            LaunchedEffect(dark) {
                val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            MeloboxTheme(a) {
                Surface(Modifier.fillMaxSize()) {
                    MeloboxRoot(container, onReady = { rootReady = true })
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        DemoShots.handle(intent, (application as MeloboxApp).container)
    }

    override fun onDestroy() {
        // Closing the app (Back from the root, swipe from Recents) lets go of the player.
        // Rotation is not closing: the controller survives it.
        if (isFinishing) (application as MeloboxApp).container.player.release()
        super.onDestroy()
    }
}
