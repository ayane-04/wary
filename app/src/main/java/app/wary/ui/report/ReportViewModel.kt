package app.wary.ui.report

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.wary.AppContainer
import app.wary.core.Format
import app.wary.data.TokenReport
import app.wary.data.TokenRepository
import app.wary.data.net.ApiException
import app.wary.data.store.RecentCheck
import app.wary.data.store.WatchItem
import app.wary.risk.CheckStatus
import app.wary.work.AlertScheduler
import app.wary.work.toStored
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant

// A report that comes back on screen (the same token opened again, or Wary reopened) picks up a newer report the
// quick check already fetched, or reloads once its data is older than the repository cache.
internal fun shouldRefresh(shownAt: Instant, cachedAt: Instant?, now: Instant): Boolean =
    (cachedAt != null && cachedAt.isAfter(shownAt)) || Duration.between(shownAt, now) > TokenRepository.CACHE_TTL

data class ReportState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val report: TokenReport? = null,
    val error: String? = null,
)

class ReportViewModel(private val c: AppContainer, val mint: String) : ViewModel() {
    private val _state = MutableStateFlow(ReportState(report = c.tokens.cached(mint), loading = c.tokens.cached(mint) == null))
    val state: StateFlow<ReportState> = _state.asStateFlow()

    val watched: StateFlow<Boolean> = c.store.watchlist.map { list -> list.any { it.mint == mint } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private var loadJob: Job? = null

    init {
        load(force = false)
    }

    fun onResume() {
        if (loadJob?.isActive == true) return
        val shown = _state.value.report ?: return
        if (shouldRefresh(shown.snapshot.fetchedAt, c.tokens.cached(mint)?.snapshot?.fetchedAt, Instant.now())) load(force = false)
    }

    fun load(force: Boolean) {
        loadJob = viewModelScope.launch {
            _state.update { it.copy(loading = it.report == null, refreshing = it.report != null, error = null) }
            try {
                val report = c.tokens.report(mint, forceRefresh = force)
                _state.update { ReportState(loading = false, refreshing = false, report = report) }
                record(report)
            } catch (e: ApiException) {
                _state.update { it.copy(loading = false, refreshing = false, error = e.userMessage) }
            }
        }
    }

    private suspend fun record(report: TokenReport) {
        val s = report.snapshot
        c.store.addRecent(
            RecentCheck(
                mint = mint,
                symbol = s.symbol,
                name = s.name,
                imageUrl = s.imageUrl,
                level = report.verdict.level.toStored(),
                headline = report.verdict.reasons.firstOrNull() ?: report.verdict.headline,
                checkedAtEpochSec = Instant.now().epochSecond,
            ),
        )
        c.store.updateWatchlist { list ->
            list.map {
                if (it.mint != mint) it
                else it.copy(
                    level = report.verdict.level.toStored(),
                    topPool = s.liquidityEventsPool ?: it.topPool,
                    lastVerdictEpochSec = if (s.incomplete) it.lastVerdictEpochSec else s.fetchedAt.epochSecond,
                )
            }
        }
    }

    fun toggleWatch() {
        val report = _state.value.report ?: return
        viewModelScope.launch {
            if (watched.value) {
                c.store.removeWatch(mint)
            } else {
                val s = report.snapshot
                c.store.upsertWatch(
                    WatchItem(
                        mint = mint,
                        symbol = s.symbol,
                        name = s.name,
                        imageUrl = s.imageUrl,
                        addedAtEpochSec = Instant.now().epochSecond,
                        refPriceUsd = s.priceUsd,
                        refLiquidityUsd = s.market?.totalReserveUsd,
                        level = report.verdict.level.toStored(),
                        lastPriceUsd = s.priceUsd,
                        lastLiquidityUsd = s.market?.totalReserveUsd,
                        lastChange24h = s.topPool?.priceChange?.get("h24"),
                        lastCheckedEpochSec = Instant.now().epochSecond,
                        lastVerdictEpochSec = s.fetchedAt.epochSecond,
                        topPool = s.liquidityEventsPool,
                        lastRemovalSeenEpochSec = s.liquidityEvents?.maxOfOrNull { it.timestamp.epochSecond },
                    ),
                )
                AlertScheduler.ensureScheduled(c.app)
            }
        }
    }

    fun shareText(): String? {
        val report = _state.value.report ?: return null
        val s = report.snapshot
        val v = report.verdict
        val name = s.symbol?.let { "\$$it" } ?: s.name ?: "this token"
        return buildString {
            append("Wary check on $name: ${v.title.uppercase()} (${v.headline})\n")
            v.checks.filter { it.status == CheckStatus.FAIL || it.status == CheckStatus.WARN }.take(4).forEach {
                append("• ${it.summary}\n")
            }
            s.priceUsd?.let { append("Price ${Format.usdPrice(it)} · liquidity ${Format.usdCompact(s.market?.poolLiquidityUsd)}\n") }
            append("Mint: $mint\n")
            append("Data by Coingecko API · not financial advice")
        }
    }
}
