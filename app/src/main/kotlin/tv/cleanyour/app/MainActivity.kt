package tv.cleanyour.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import tv.cleanyour.android.platform.AndroidCredentialGate
import tv.cleanyour.core.flows.resolveStart
import tv.cleanyour.ui.design.theme.CytTheme

// The one exported component (SECURITY 4.2). It reads no extras and no data URI: every start
// opens the destination decided from disk.
class MainActivity : ComponentActivity() {
    private val graph get() = (application as CytApplication).graph

    override fun onCreate(savedInstanceState: Bundle?) {
        // Always dark (D-W8-27): light icons on transparent bars whatever the phone's own mode.
        enableEdgeToEdge(
            // Bloatless 2.0: the bars follow the phone's light or dark mode, as the app does.
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        // Bloatless 2.0: phone mode (1.1 to 1.3) left a "pairing" notification channel; it has no use now.
        runCatching { getSystemService(android.app.NotificationManager::class.java)?.deleteNotificationChannel("pairing") }
        graph.credentialGate.attach(this)
        setContent {
            // Bloatless 2.0 (look B): light or dark as the phone is set.
            CytTheme(darkTheme = androidx.compose.foundation.isSystemInDarkTheme()) {
                var start by remember { mutableStateOf<Dest?>(null) }
                LaunchedEffect(Unit) {
                    graph.tvs.load()
                    start = startKey(resolveStart(graph.tvs.tvs.value, graph.seams.journal))
                }
                val s = start
                if (s == null) Box(Modifier.fillMaxSize().background(CytTheme.colors.bg))
                else AppRoot(graph, s, onExit = { finish() })
            }
        }
    }

    override fun onStart() { super.onStart(); graph.foreground.set(true) }
    override fun onStop() { graph.foreground.set(false); super.onStop() }

    override fun onDestroy() {
        graph.credentialGate.attach(null)
        super.onDestroy()
    }

    // API 28's keyguard confirm-credential screen (AndroidCredentialGate).
    @Deprecated("Activity result API is used everywhere else; the keyguard intent needs this on API 28")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == AndroidCredentialGate.REQUEST_CONFIRM) graph.credentialGate.onConfirmCredentialResult(resultCode == RESULT_OK)
    }
}
