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
import kotlinx.coroutines.coroutineScope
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
    val riskTargets: Set<String> = emptySet(),
) {
    val riskTotal: Int get() = riskTargets.size

    fun isChecking(mint: String): Boolean = mint in riskTargets && mint !in risks

    fun canCheck(holding: Holding): Boolean = !scanning && !holding.isNative && holding.mint !in riskTargets
}

class WalletViewModel(private val c: AppContainer, private val fixedAddress: String? = null) : ViewModel() {
    private val _state = MutableStateFlow(WalletUiState())
    val state: StateFlow<WalletUiState> = _state.asStateFlow()

    val session: StateFlow<WalletConnection.Session> = c.wallet.session

    val availability: WalletAvailability = c.wallet.availability()

    private var scanJob: Job? = null
    private val checkJobs = mutableListOf<Job>()
    private val gate = Semaphore(2)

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
        checkJobs.forEach { it.cancel() }
        checkJobs.clear()
        scanJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    scanning = true,
                    scanError = null,
                    risks = if (force) emptyMap() else it.risks,
                    riskTargets = if (force) emptySet() else it.risks.keys,
                )
            }
            awaitForeground()
            val scan = try {
                c.wallets.scan(address)
            } catch (e: ApiException) {
                _state.update { it.copy(scanning = false, scanError = e.userMessage) }
                return@launch
            }
            val targets = autoCheckTargets(scan.holdings)
            val held = scan.holdings.filter { !it.isNative }.map { it.mint }.toSet()
            _state.update { s ->
                s.copy(
                    scanning = false,
                    scan = scan,
                    risks = s.risks.filterKeys { it in held },
                    riskTargets = s.riskTargets.filterTo(mutableSetOf()) { it in held } + targets,
                )
            }
            if (fixedAddress == null) {
                c.store.setSeekerStatus(SeekerStatus(address, scan.seekerGenesisMints, Instant.now().epochSecond))
            }
            coroutineScope {
                targets.forEach { mint -> launch { checkHolding(mint, force) } }
            }
        }
    }

    fun checkToken(mint: String) {
        val current = _state.value
        if (current.scan?.holdings?.any { it.mint == mint && current.canCheck(it) } != true) return
        _state.update { it.copy(riskTargets = it.riskTargets + mint) }
        checkJobs += viewModelScope.launch { checkHolding(mint, force = false) }
    }

    private suspend fun checkHolding(mint: String, force: Boolean) {
        gate.withPermit {
            val risk = try {
                var report = c.tokens.report(mint, forceRefresh = force)
                if (report.snapshot.incomplete) {
                    delay((report.snapshot.retryAfterSeconds ?: 0).coerceIn(5, 60) * 1_000)
                    report = c.tokens.report(mint, forceRefresh = true)
                }
                if (report.snapshot.incomplete) {
                    HoldingRisk(null, "Coingecko didn't answer in time. Rescan to check it.")
                } else {
                    HoldingRisk(report.verdict, imageUrl = report.snapshot.imageUrl, symbol = report.snapshot.symbol)
                }
            } catch (e: ApiException) {
                HoldingRisk(null, e.userMessage)
            }
            _state.update { if (mint in it.riskTargets) it.copy(risks = it.risks + (mint to risk)) else it }
        }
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
        // A check costs about six Coingecko calls, so beyond the largest holdings a token is checked when tapped.
        const val MAX_RISK_CHECKS = 15

        internal fun autoCheckTargets(holdings: List<Holding>): List<String> =
            holdings.filter { !it.isNative }
                .sortedByDescending { it.valueUsd ?: 0.0 }
                .take(MAX_RISK_CHECKS)
                .map { it.mint }
    }
}
