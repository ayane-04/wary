package app.wary.core

import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.withStarted

// Wallet results arrive while the wallet app is still in front. Since Android 15, requests started outside a valid
// process lifecycle fail with an IOException ("Background network access restrictions", Android 15 behavior changes
// for all apps), so work that follows a wallet round-trip waits until Wary is visible again.
suspend fun awaitForeground() {
    ProcessLifecycleOwner.get().lifecycle.withStarted { }
}
