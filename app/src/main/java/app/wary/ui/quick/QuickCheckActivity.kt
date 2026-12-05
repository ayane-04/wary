package app.wary.ui.quick

import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.wary.DeepLink
import app.wary.MainActivity
import app.wary.ui.theme.WaryTheme

class QuickCheckActivity : ComponentActivity() {
    private var input by mutableStateOf<String?>(null)
    private var waitingForClipboard by mutableStateOf(false)
    private var clipboardEmpty by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        input = extractInput(intent)
        waitingForClipboard = input == null && intent?.action == ACTION_CHECK_CLIPBOARD
        setContent {
            WaryTheme {
                QuickCheckSheet(
                    input = input,
                    waitingForClipboard = waitingForClipboard && input == null && !clipboardEmpty,
                    clipboardEmpty = clipboardEmpty,
                    onClose = { finish() },
                    onWindowFocused = ::readClipboard,
                    onOpenToken = { mint, swap -> openInApp(Uri.parse("wary://token/$mint" + if (swap) "?swap=buy" else "")) },
                    onOpenWallet = { address -> openInApp(null, text = address) },
                    onOpenApp = { openInApp(null) },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val newInput = extractInput(intent)
        when {
            newInput != null -> input = newInput
            intent.action == ACTION_CHECK_CLIPBOARD -> {
                input = null
                clipboardEmpty = false
                waitingForClipboard = true
            }
        }
    }

    // Android 10+ lets only the app with input focus read the clipboard. The sheet is a window of its own and
    // takes focus from the activity, so the sheet reports when it has focus.
    private fun readClipboard() {
        if (!waitingForClipboard || input != null) return
        waitingForClipboard = false
        val clipboard = getSystemService(ClipboardManager::class.java)
        val text = runCatching {
            clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
        }.getOrNull()
        if (text.isNullOrBlank()) clipboardEmpty = true else input = text
    }

    private fun extractInput(intent: Intent?): String? = when (intent?.action) {
        Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT) ?: intent.getStringExtra(Intent.EXTRA_SUBJECT)
        Intent.ACTION_PROCESS_TEXT -> intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
        Intent.ACTION_VIEW -> intent.dataString
        else -> null
    }?.takeIf { it.isNotBlank() }

    private fun openInApp(uri: Uri?, text: String? = null) {
        val intent = Intent(this, MainActivity::class.java).apply {
            if (uri != null) {
                action = Intent.ACTION_VIEW
                data = uri
            }
            if (text != null) putExtra(DeepLink.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(intent)
        finish()
    }

    companion object {
        const val ACTION_CHECK_CLIPBOARD = "app.wary.action.CHECK_CLIPBOARD"
    }
}
