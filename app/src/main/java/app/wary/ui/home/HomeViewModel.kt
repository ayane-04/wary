package app.wary.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.wary.AppContainer
import app.wary.core.OffensiveNames
import app.wary.core.TokenInputParser
import app.wary.data.Resolution
import app.wary.data.cg.Pool
import app.wary.data.cg.SearchHit
import app.wary.data.net.ApiException
import app.wary.data.store.RecentCheck
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant

data class HomeState(
    val input: String = "",
    val resolving: Boolean = false,
    val error: String? = null,
    val choicesTerm: String? = null,
    val choices: List<SearchHit> = emptyList(),
    val fresh: List<Pool> = emptyList(),
    val freshLoading: Boolean = false,
    val freshError: String? = null,
    val freshAt: Instant? = null,
)

sealed interface HomeEvent {
    data class OpenToken(val mint: String) : HomeEvent
    data class OpenWallet(val address: String) : HomeEvent
}

class HomeViewModel(private val c: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(HomeState())
    val state: StateFlow<HomeState> = _state.asStateFlow()

    val recents: StateFlow<List<RecentCheck>> = c.store.recents.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _events = Channel<HomeEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private var resolveJob: Job? = null

    init {
        loadFresh()
    }

    fun onInput(text: String) = _state.update { it.copy(input = text, error = null) }

    fun submit(text: String = _state.value.input) {
        val parsed = TokenInputParser.parse(text)
        if (parsed.isEmpty) {
            _state.update { it.copy(error = "Paste a Solana token address, a link (pump.fun, DEX Screener, Birdeye, Jupiter…) or a \$TICKER.") }
            return
        }
        resolveJob?.cancel()
        resolveJob = viewModelScope.launch {
            _state.update { it.copy(input = text, resolving = true, error = null, choices = emptyList(), choicesTerm = null) }
            val result = try {
                c.tokens.resolve(parsed)
            } catch (e: ApiException) {
                Resolution.NotFound(e.userMessage)
            }
            _state.update { it.copy(resolving = false) }
            when (result) {
                is Resolution.Token -> _events.send(HomeEvent.OpenToken(result.mint))
                is Resolution.Wallet -> _events.send(HomeEvent.OpenWallet(result.address))
                is Resolution.Choices -> _state.update { it.copy(choices = result.hits, choicesTerm = result.term) }
                is Resolution.NotFound -> _state.update { it.copy(error = result.message) }
            }
        }
    }

    fun clearChoices() = _state.update { it.copy(choices = emptyList(), choicesTerm = null) }

    fun loadFresh() {
        viewModelScope.launch {
            _state.update { it.copy(freshLoading = true, freshError = null) }
            try {
                val pools = c.coinGecko.newPools()
                    .filter { it.baseTokenAddress != null && !OffensiveNames.isOffensive(it.name) }
                    .distinctBy { it.baseTokenAddress }
                    .take(8)
                _state.update { it.copy(fresh = pools, freshLoading = false, freshAt = Instant.now()) }
            } catch (e: ApiException) {
                _state.update { it.copy(freshLoading = false, freshError = e.userMessage) }
            }
        }
    }
}
