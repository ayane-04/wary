package app.wary.ui.swap

import androidx.activity.ComponentActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import app.wary.AppContainer
import app.wary.core.awaitForeground
import app.wary.swap.SwapException
import app.wary.swap.SwapOutcome
import app.wary.swap.SwapQuote
import app.wary.swap.SwapService
import app.wary.swap.SwapSide
import app.wary.wallet.WalletConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode

data class SwapUiState(
    val side: SwapSide = SwapSide.BUY,
    val amountText: String = "0.1",
    val quoting: Boolean = false,
    val quote: SwapQuote? = null,
    val quoteError: String? = null,
    val solBalance: Double? = null,
    val tokenBalance: Double? = null,
    val riskAcknowledged: Boolean = false,
    val executing: Boolean = false,
    val outcome: SwapOutcome? = null,
    val error: String? = null,
    val requote: Boolean = false,
)

class SwapViewModel(
    private val c: AppContainer,
    val mint: String,
    val symbol: String,
    val decimals: Int?,
    initialSide: SwapSide,
) : ViewModel() {
    private val _state = MutableStateFlow(
        SwapUiState(side = initialSide, amountText = if (initialSide == SwapSide.BUY) "0.1" else ""),
    )
    val state: StateFlow<SwapUiState> = _state.asStateFlow()
    val session: StateFlow<WalletConnection.Session> = c.wallet.session

    private var quoteJob: Job? = null

    init {
        viewModelScope.launch {
            c.wallet.session.map { it.address }.distinctUntilChanged().collect { address ->
                if (address != null) loadBalances(address)
            }
        }
        requestQuote(immediate = true)
    }

    private suspend fun loadBalances(owner: String) {
        awaitForeground()
        val sol = runCatching { c.swaps.solBalance(owner) }.getOrNull()
        val token = runCatching { c.swaps.tokenBalance(owner, mint) }.getOrNull()
        _state.update { it.copy(solBalance = sol, tokenBalance = token) }
        if (_state.value.side == SwapSide.SELL && _state.value.amountText.isBlank() && (token ?: 0.0) > 0) {
            setAmount(trimAmount(token!!))
        }
    }

    fun setSide(side: SwapSide) {
        if (side == _state.value.side) return
        val defaultAmount = if (side == SwapSide.BUY) "0.1" else _state.value.tokenBalance?.takeIf { it > 0 }?.let(::trimAmount).orEmpty()
        _state.update { it.copy(side = side, amountText = defaultAmount, quote = null, quoteError = null, outcome = null, error = null) }
        requestQuote(immediate = true)
    }

    fun setAmount(text: String) {
        val clean = text.replace(',', '.').filter { it.isDigit() || it == '.' }
        _state.update { it.copy(amountText = clean, outcome = null, error = null) }
        requestQuote(immediate = false)
    }

    fun setFraction(fraction: Double) {
        val balance = _state.value.tokenBalance ?: return
        setAmount(trimAmount(balance * fraction))
    }

    fun acknowledgeRisk(value: Boolean) = _state.update { it.copy(riskAcknowledged = value) }

    fun requestQuote(immediate: Boolean) {
        quoteJob?.cancel()
        val amount = _state.value.amountText.toDoubleOrNull()
        if (amount == null || amount <= 0) {
            _state.update { it.copy(quote = null, quoting = false, quoteError = null) }
            return
        }
        val dec = decimals
        if (dec == null) {
            _state.update { it.copy(quoteError = "Token decimals unknown; can't build a swap.") }
            return
        }
        quoteJob = viewModelScope.launch {
            if (!immediate) delay(450)
            _state.update { it.copy(quoting = true, quoteError = null) }
            try {
                val quote = c.swaps.quote(_state.value.side, mint, symbol, dec, amount)
                _state.update { it.copy(quoting = false, quote = quote) }
            } catch (e: SwapException) {
                _state.update { it.copy(quoting = false, quote = null, quoteError = e.message) }
            } catch (e: IllegalArgumentException) {
                _state.update { it.copy(quoting = false, quote = null, quoteError = e.message) }
            }
        }
    }

    fun connect(activity: ComponentActivity) {
        activity.lifecycleScope.launch {
            c.wallet.signIn(activity).onFailure { error ->
                if ((error as? WalletConnection.WalletError)?.isCancellation != true) {
                    _state.update { it.copy(error = error.message) }
                }
            }
        }
    }

    fun swap(activity: ComponentActivity) {
        val quote = _state.value.quote ?: return
        activity.lifecycleScope.launch {
            _state.update { it.copy(executing = true, error = null, requote = false, outcome = null) }
            try {
                val outcome = c.swaps.execute(activity, c.wallet, quote)
                _state.update { it.copy(executing = false, outcome = outcome) }
                c.wallet.session.value.address?.let { loadBalances(it) }
            } catch (e: SwapException) {
                _state.update { it.copy(executing = false, error = if (e.cancelled) null else e.message, requote = e.requote) }
            } catch (e: CancellationException) {
                // The screen went away mid-swap (rotation, for one); the view model outlives it, and the transaction
                // may already be on its way.
                _state.update { it.copy(executing = false, error = SwapService.UNCONFIRMED) }
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(executing = false, error = SwapService.NOT_SWAPPED, requote = true) }
            }
        }
    }

    fun refreshQuote() {
        _state.update { it.copy(error = null, requote = false, quote = null) }
        requestQuote(immediate = true)
    }

    private fun trimAmount(value: Double): String =
        BigDecimal(value).setScale(6, RoundingMode.DOWN).stripTrailingZeros().toPlainString()
}
