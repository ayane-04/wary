package app.wary.wallet

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.wary.ui.components.openUrl
import com.solanamobile.seekerconnect.SeekerConnectException
import com.solanamobile.seekerconnect.SeekerConnectException.Code
import com.solanamobile.seekerconnect.SeekerConnectPresenter
import com.solanamobile.seekerconnect.compose.SeekerConnectDialogs

// Seeker Connect's own cards say "Continue in your Seeker Wallet" and "We can't find your Seeker", which is wrong on
// any other phone, so other phones get the same prompts in Mobile Wallet Adapter's wording.
class WalletPromptState : SeekerConnectPresenter {
    sealed interface Shown {
        class Progress(val cancel: () -> Unit) : Shown

        class Failed(val code: Code) : Shown
    }

    var shown: Shown? by mutableStateOf(null)
        private set

    override fun interactionStarted(cancel: () -> Unit): () -> Unit {
        val progress = Shown.Progress(cancel)
        shown = progress
        return { if (shown === progress) shown = null }
    }

    override fun interactionFailed(error: SeekerConnectException) {
        shown = if (error.code == Code.CANCELLED) null else Shown.Failed(error.code)
    }

    fun dismiss() {
        (shown as? Shown.Progress)?.cancel?.invoke()
        shown = null
    }
}

class WalletPromptCopy(val title: String, val body: String)

fun walletPromptCopy(code: Code): WalletPromptCopy = when (code) {
    Code.NO_WALLET_FOUND -> WalletPromptCopy(
        "We can't find a wallet",
        "To use Mobile Wallet Adapter, you need a compatible wallet app installed on this device.",
    )
    Code.ASSOCIATION_FAILED -> WalletPromptCopy(
        "The wallet didn't connect",
        "The wallet app closed or didn't answer in time. Open it once, then try again.",
    )
    Code.AUTHORIZATION_DECLINED -> WalletPromptCopy("Connection declined", "You declined the connection in your wallet.")
    Code.REQUEST_DECLINED -> WalletPromptCopy("Request declined", "You declined the request in your wallet.")
    Code.SESSION_CLOSED -> WalletPromptCopy("Connection lost", "The connection to your wallet was interrupted.")
    Code.CANCELLED, Code.WALLET_ERROR -> WalletPromptCopy("Something went wrong", "Your wallet ran into an unexpected error.")
}

@Composable
fun WalletPrompts(connection: WalletConnection) {
    val seeker = connection.seekerDialogs
    if (seeker != null) {
        SeekerConnectDialogs(seeker)
        return
    }
    val state = connection.prompts
    val context = LocalContext.current
    when (val shown = state.shown) {
        is WalletPromptState.Shown.Progress -> AlertDialog(
            onDismissRequest = state::dismiss,
            title = { Text("Connecting to wallet") },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text("Approve the request in your wallet app.")
                }
            },
            confirmButton = { TextButton(onClick = state::dismiss) { Text("Cancel") } },
        )
        is WalletPromptState.Shown.Failed -> {
            val copy = walletPromptCopy(shown.code)
            val findWallet = shown.code == Code.NO_WALLET_FOUND
            AlertDialog(
                onDismissRequest = state::dismiss,
                title = { Text(copy.title) },
                text = { Text(copy.body) },
                confirmButton = {
                    if (findWallet) {
                        TextButton(onClick = { openUrl(context, FIND_A_WALLET_URL); state.dismiss() }) { Text("Find a wallet") }
                    } else {
                        TextButton(onClick = state::dismiss) { Text("Close") }
                    }
                },
                dismissButton = if (findWallet) {
                    { TextButton(onClick = state::dismiss) { Text("Close") } }
                } else {
                    null
                },
            )
        }
        null -> Unit
    }
}

private const val FIND_A_WALLET_URL = "https://solanamobile.com/wallets"
