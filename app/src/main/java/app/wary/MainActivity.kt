package app.wary

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.wary.ui.nav.WaryNavHost
import app.wary.ui.theme.WaryTheme
import com.solanamobile.seekerconnect.compose.SeekerConnectDialogs

class MainActivity : ComponentActivity() {
    private var pendingLink by mutableStateOf<DeepLink?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingLink = DeepLink.from(intent)
        setContent {
            WaryTheme {
                WaryNavHost(
                    pendingLink = pendingLink,
                    onLinkConsumed = { pendingLink = null },
                )
                SeekerConnectDialogs(container.wallet.dialogs)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        DeepLink.from(intent)?.let { pendingLink = it }
    }
}

sealed interface DeepLink {
    data class Token(val mint: String, val swap: String?) : DeepLink
    data class Text(val text: String) : DeepLink
    data object Scan : DeepLink
    data object Watchlist : DeepLink

    companion object {
        const val EXTRA_TEXT = "app.wary.extra.TEXT"
        const val ACTION_SCAN = "app.wary.action.SCAN"

        fun from(intent: Intent?): DeepLink? {
            if (intent == null) return null
            if (intent.action == ACTION_SCAN) return Scan
            intent.getStringExtra(EXTRA_TEXT)?.let { return Text(it) }
            val data = intent.data ?: return null
            if (data.scheme != "wary") return null
            return when (data.host) {
                "token" -> data.pathSegments.firstOrNull()?.let { mint ->
                    val swap = when (data.getQueryParameter("swap")) {
                        "sell" -> "sell"
                        "1", "buy" -> "buy"
                        else -> null
                    }
                    Token(mint, swap)
                }
                "scan" -> Scan
                "watchlist" -> Watchlist
                else -> null
            }
        }
    }
}
