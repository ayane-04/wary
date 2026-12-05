package app.wary.ui.wallet

import androidx.activity.ComponentActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import app.wary.AppContainer
import app.wary.core.SolanaAddress
import app.wary.core.awaitForeground
import app.wary.data.Holding
import app.wary.data.WalletScan
import app.wary.data.net.ApiException
import app.wary.data.store.SeekerStatus
import app.wary.data.store.WatchItem
import app.wary.risk.Verdict
import app.wary.risk.VerdictLevel
import app.wary.wallet.WalletConnection
import app.wary.work.AlertScheduler
import app.wary.work.toStored
import com.solanamobile.seekerconnect.SeekerConnectException
import com.solanamobile.seekerconnect.WalletAvailability
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.Instant

data class HoldingRisk(
    val verdict: Verdict?,
    val error: String? = null,
    val imageUrl: String? = null,
    val symbol: String? = null,
)

data class WalletUiState(
    val busy: Boolean = false,
    val message: String? = null,
    val scanning: Boolean = false,
    val scan: WalletScan? = null,
    val scanError: String? = null,
    val risks: Map<String, HoldingRisk> = emptyMap(),
    val riskTotal: Int = 0,
)

class WalletViewModel(private val c: AppContainer, private val fixedAddress: String? = null) : ViewModel() {
    private val _state = MutableStateFlow(WalletUiState())
    val state: StateFlow<WalletUiState> = _state.asStateFlow()

    val session: StateFlow<WalletConnection.Session> = c.wallet.session

    val availability: WalletAvailability = c.wallet.availability()

    private var scanJob: Job? = null

    init {
        if (fixedAddress != null) {
            scan(fixedAddress)
        } else {
            viewModelScope.launch {
                c.wallet.session.map { if (it.signedIn) it.address else null }.distinctUntilChanged().collect { address ->
                    if (address != null) scan(address) else _state.update { WalletUiState() }
                }
            }
        }
    }

    fun connect(activity: ComponentActivity) {
        activity.lifecycleScope.launch {
            _state.update { it.copy(busy = true, message = null) }
            val result = c.wallet.signIn(activity)
            result.onFailure { error ->
                val walletError = error as? WalletConnection.WalletError
                if (walletError?.isCancellation == true) {
                    _state.update { it.copy(busy = false) }
                    return@launch
                }
                if (walletError?.code == SeekerConnectException.Code.WALLET_ERROR) {
                    val fallback = c.wallet.connect(activity).mapCatching {
                        c.wallet.signMessage(activity, WalletConnection.SIGN_IN_STATEMENT + "\nNonce: " + WalletConnection.randomNonce()).getOrThrow()
                    }
                    if (fallback.isSuccess) {
                        _state.update { it.copy(busy = false) }
                        return@launch
                    }
                }
                _state.update { it.copy(busy = false, message = error.message) }
            }
            result.onSuccess { _state.update { it.copy(busy = false, message = null) } }
        }
    }

    fun disconnect() {
        viewModelScope.launch {
            c.wallet.disconnect()
            c.store.setSeekerStatus(null)
            _state.update { WalletUiState() }
        }
    }

    fun rescan() {
        val address = fixedAddress ?: session.value.address ?: return
        scan(address, force = true)
    }

    private fun scan(address: String, force: Boolean = false) {
        if (!SolanaAddress.isValid(address)) {
            _state.update { it.copy(scanError = "Not a valid Solana address.") }
            return
        }
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            _state.update { it.copy(scanning = true, scanError = null, risks = if (force) emptyMap() else it.risks) }
            awaitForeground()
            val scan = try {
                c.wallets.scan(address)
            } catch (e: ApiException) {
                _state.update { it.copy(scanning = false, scanError = e.userMessage) }
                return@launch
            }
            _state.update { it.copy(scanning = false, scan = scan) }
            if (fixedAddress == null) {
                c.store.setSeekerStatus(SeekerStatus(address, scan.seekerGenesisMints, Instant.now().epochSecond))
            }
            riskScan(scan.holdings, force)
        }
    }

    private suspend fun riskScan(holdings: List<Holding>, force: Boolean) {
        val targets = holdings.filter { !it.isNative }
            .sortedByDescending { it.valueUsd ?: 0.0 }
            .take(MAX_RISK_CHECKS)
        _state.update { it.copy(riskTotal = targets.size) }
        val gate = Semaphore(2)
        targets.map { holding ->
            viewModelScope.launch {
                gate.withPermit {
                    val risk = try {
                        var report = c.tokens.report(holding.mint, forceRefresh = force)
                        if (report.snapshot.incomplete) {
                            delay((report.snapshot.retryAfterSeconds ?: 0).coerceIn(5, 60) * 1_000)
                            report = c.tokens.report(holding.mint, forceRefresh = true)
                        }
                        if (report.snapshot.incomplete) {
                            HoldingRisk(null, "Coingecko didn't answer in time. Rescan to check it.")
                        } else {
                            HoldingRisk(report.verdict, imageUrl = report.snapshot.imageUrl, symbol = report.snapshot.symbol)
                        }
                    } catch (e: ApiException) {
                        HoldingRisk(null, e.userMessage)
                    }
                    _state.update { it.copy(risks = it.risks + (holding.mint to risk)) }
                }
            }
        }.forEach { it.join() }
    }

    fun watchFlagged() {
        val scan = _state.value.scan ?: return
        viewModelScope.launch {
            val now = Instant.now().epochSecond
            scan.holdings.filter { !it.isNative }.forEach { h ->
                val verdict = _state.value.risks[h.mint]?.verdict ?: return@forEach
                if (verdict.level != VerdictLevel.DANGER && verdict.level != VerdictLevel.CAUTION) return@forEach
                val report = c.tokens.cached(h.mint)
                c.store.upsertWatch(
                    WatchItem(
                        mint = h.mint,
                        symbol = h.symbol ?: report?.snapshot?.symbol,
                        name = h.name ?: report?.snapshot?.name,
                        imageUrl = report?.snapshot?.imageUrl,
                        addedAtEpochSec = now,
                        refPriceUsd = h.priceUsd,
                        refLiquidityUsd = h.liquidityUsd ?: report?.snapshot?.market?.totalReserveUsd,
                        level = verdict.level.toStored(),
                        lastPriceUsd = h.priceUsd,
                        lastLiquidityUsd = h.liquidityUsd,
                        lastChange24h = h.change24hPercent,
                        lastCheckedEpochSec = now,
                        lastVerdictEpochSec = report?.snapshot?.fetchedAt?.epochSecond ?: now,
                        topPool = report?.snapshot?.liquidityEventsPool,
                        fromWallet = true,
                    ),
                )
            }
            AlertScheduler.ensureScheduled(c.app)
            _state.update { it.copy(message = "Flagged tokens added to Alerts.") }
        }
    }

    companion object {
        const val MAX_RISK_CHECKS = 15
    }
}
