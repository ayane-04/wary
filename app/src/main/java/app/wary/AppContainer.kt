package app.wary

import android.app.Application
import app.wary.data.TokenRepository
import app.wary.data.WalletRepository
import app.wary.data.cg.CoinGeckoApi
import app.wary.data.net.Http
import app.wary.data.store.WaryStore
import app.wary.solana.SolanaRpc
import app.wary.swap.JupiterApi
import app.wary.swap.SwapService
import app.wary.wallet.WalletConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

class AppContainer(val app: Application) {
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val store = WaryStore(app)

    private val proxyOverride: StateFlow<String?> = store.proxyOverride.stateIn(appScope, SharingStarted.Eagerly, null)

    fun proxyBase(): String =
        (if (BuildConfig.DEBUG) proxyOverride.value else null) ?: BuildConfig.PROXY_BASE

    val http = Http(Http.defaultClient("Wary/${BuildConfig.VERSION_NAME} (Android)"))

    val coinGecko = CoinGeckoApi(http, proxyBase = { proxyBase() }, appId = BuildConfig.PROXY_APP_ID)

    val rpc = SolanaRpc(http, RPC_ENDPOINTS)

    val tokens = TokenRepository(coinGecko, rpc)

    val wallets = WalletRepository(coinGecko, rpc)

    val wallet = WalletConnection(app, store, appScope)

    val jupiter = JupiterApi(http)

    val swaps = SwapService(jupiter, coinGecko, rpc)

    companion object {
        // Keyless endpoints. Pocket rejects getTokenAccountsByOwner (-32010), so Solana's stays first.
        val RPC_ENDPOINTS = listOf(
            "https://api.mainnet-beta.solana.com",
            "https://solana.api.pocket.network",
        )
    }
}
