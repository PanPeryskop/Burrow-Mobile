package io.github.panperyskop.burrow

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import io.github.panperyskop.burrow.data.Core
import io.github.panperyskop.burrow.data.Door
import io.github.panperyskop.burrow.ui.App
import io.github.panperyskop.burrow.ui.LocalCore
import io.github.panperyskop.burrow.ui.theme.BurrowTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

data class Errand(val action: String, val id: String? = null)

class MainActivity : ComponentActivity() {
    private val errand = MutableStateFlow<Errand?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val core: Core = (application as BurrowApp).core
        splash.setKeepOnScreenCondition { core.gate.value == Door.Opening }
        lifecycleScope.launch { core.open() }
        lifecycleScope.launch {
            core.prefs.choices.collect {
                val secure = WindowManager.LayoutParams.FLAG_SECURE
                when {
                    Build.VERSION.SDK_INT >= 33 -> setRecentsScreenshotEnabled(!it.hideInRecents)
                    it.hideInRecents -> window.addFlags(secure)
                    else -> window.clearFlags(secure)
                }
            }
        }
        if (savedInstanceState == null) take(intent)
        setContent {
            val choices by core.prefs.choices.collectAsStateWithLifecycle()
            BurrowTheme(choices.look, choices.wallpaper) {
                CompositionLocalProvider(LocalCore provides core) { App(errand) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        take(intent)
    }

    private fun take(intent: Intent) {
        val action = intent.action ?: return
        errand.value = when (action) {
            Intent.ACTION_VIEW -> intent.data?.takeIf { it.scheme == "ssh" }?.let { Errand(LINK, it.toString()) }
            Intent.ACTION_MAIN -> null
            else -> Errand(action, intent.getStringExtra(ID))
        }
    }

    companion object {
        private const val BASE = "io.github.panperyskop.burrow."
        const val ID = "id"
        const val OPEN = BASE + "OPEN"
        const val WATCH = BASE + "WATCH"
        const val PROBLEM = BASE + "PROBLEM"
        const val TERMINAL = BASE + "TERMINAL"
        const val HOST = BASE + "HOST"
        const val LINK = BASE + "LINK"
    }
}
