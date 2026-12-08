package app.wary.ui.quick

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.wary.AppContainer
import app.wary.core.Format
import app.wary.core.TokenInputParser
import app.wary.data.Resolution
import app.wary.data.TokenReport
import app.wary.data.cg.SearchHit
import app.wary.data.net.ApiException
import app.wary.data.store.RecentCheck
import app.wary.data.store.WatchItem
import app.wary.risk.CheckStatus
import app.wary.ui.components.CheckRow
import app.wary.ui.components.CoinGeckoAttribution
import app.wary.ui.components.TokenAvatar
import app.wary.ui.components.VerdictHero
import app.wary.ui.components.rememberNotificationPermission
import app.wary.ui.components.waryViewModel
import app.wary.work.AlertScheduler
import app.wary.work.toStored
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant

class QuickCheckViewModel(private val c: AppContainer) : ViewModel() {
    sealed interface UiState {
        data object Idle : UiState
        data class Resolving(val input: String) : UiState
        data class Loading(val mint: String) : UiState
        data class Ready(val report: TokenReport, val watched: Boolean) : UiState
        data class Choices(val term: String, val hits: List<SearchHit>) : UiState
        data class Wallet(val address: String) : UiState
        data class Failed(val message: String) : UiState
    }

    private val _state = MutableStateFlow<UiState>(UiState.Idle)
    val state = _state.asStateFlow()
    private var lastInput: String? = null

    fun check(input: String) {
        if (input == lastInput) return
        lastInput = input
        viewModelScope.launch {
            _state.value = UiState.Resolving(input)
            val parsed = TokenInputParser.parse(input)
            if (parsed.isEmpty) {
                _state.value = UiState.Failed("No Solana token address or token link found in that text.")
                return@launch
            }
            when (val result = runCatching { c.tokens.resolve(parsed) }.getOrElse { Resolution.NotFound((it as? ApiException)?.userMessage ?: "Lookup failed") }) {
                is Resolution.Token -> load(result.mint)
                is Resolution.Wallet -> _state.value = UiState.Wallet(result.address)
                is Resolution.Choices -> _state.value = UiState.Choices(result.term, result.hits)
                is Resolution.NotFound -> _state.value = UiState.Failed(result.message)
            }
        }
    }

    fun load(mint: String) {
        viewModelScope.launch {
            _state.value = UiState.Loading(mint)
            try {
                val report = c.tokens.report(mint)
                val watched = c.store.watchlist.first().any { it.mint == mint }
                _state.value = UiState.Ready(report, watched)
                val s = report.snapshot
                c.store.addRecent(
                    RecentCheck(mint, s.symbol, s.name, s.imageUrl, report.verdict.level.toStored(), report.verdict.reasons.firstOrNull() ?: report.verdict.headline, Instant.now().epochSecond),
                )
            } catch (e: ApiException) {
                _state.value = UiState.Failed(e.userMessage)
            }
        }
    }

    fun watch() {
        val ready = _state.value as? UiState.Ready ?: return
        if (ready.watched) return
        viewModelScope.launch {
            val s = ready.report.snapshot
            c.store.upsertWatch(
                WatchItem(
                    mint = s.mint, symbol = s.symbol, name = s.name, imageUrl = s.imageUrl,
                    addedAtEpochSec = Instant.now().epochSecond,
                    refPriceUsd = s.priceUsd, refLiquidityUsd = s.market?.totalReserveUsd,
                    level = ready.report.verdict.level.toStored(),
                    lastPriceUsd = s.priceUsd, lastLiquidityUsd = s.market?.totalReserveUsd,
                    lastChange24h = s.topPool?.priceChange?.get("h24"),
                    lastCheckedEpochSec = Instant.now().epochSecond,
                    lastVerdictEpochSec = s.fetchedAt.epochSecond,
                    topPool = s.liquidityEventsPool,
                    lastRemovalSeenEpochSec = s.liquidityEvents?.maxOfOrNull { it.timestamp.epochSecond },
                ),
            )
            AlertScheduler.ensureScheduled(c.app)
            _state.update { if (it is UiState.Ready) it.copy(watched = true) else it }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickCheckSheet(
    input: String?,
    waitingForClipboard: Boolean,
    clipboardEmpty: Boolean,
    onClose: () -> Unit,
    onWindowFocused: () -> Unit,
    onOpenToken: (mint: String, swap: Boolean) -> Unit,
    onOpenWallet: (String) -> Unit,
    onOpenApp: () -> Unit,
) {
    val vm = waryViewModel { QuickCheckViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val askNotifications = rememberNotificationPermission()
    LaunchedEffect(input) { input?.let(vm::check) }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet) {
        val focused = LocalWindowInfo.current.isWindowFocused
        LaunchedEffect(focused, waitingForClipboard) { if (focused) onWindowFocused() }
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text("Wary quick check", style = MaterialTheme.typography.titleMedium)
            }
            when (val s = state) {
                QuickCheckViewModel.UiState.Idle -> when {
                    clipboardEmpty -> Message("Your clipboard is empty. Copy a token address or link, then try again.", onOpenApp)
                    waitingForClipboard -> Busy("Reading the copied text…")
                    else -> Busy("Waiting for input…")
                }
                is QuickCheckViewModel.UiState.Resolving -> Busy("Finding the token in “${s.input.take(60)}”…")
                is QuickCheckViewModel.UiState.Loading -> Busy("Checking liquidity, holders, authorities and selling…")
                is QuickCheckViewModel.UiState.Failed -> Message(s.message, onOpenApp)
                is QuickCheckViewModel.UiState.Wallet -> {
                    Text("That's a wallet address, not a token.", style = MaterialTheme.typography.bodyLarge)
                    Button(onClick = { onOpenWallet(s.address) }, modifier = Modifier.fillMaxWidth()) { Text("Check this wallet's tokens") }
                }
                is QuickCheckViewModel.UiState.Choices -> {
                    Text("Several tokens match “${s.term}”. Copycats share names; pick by liquidity:", style = MaterialTheme.typography.bodyMedium)
                    s.hits.take(6).forEach { hit ->
                        Row(
                            Modifier.fillMaxWidth().clickable { vm.load(hit.tokenAddress) }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(hit.poolName ?: hit.tokenAddress, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("liq ${Format.usdCompact(hit.reserveUsd)}", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    CoinGeckoAttribution()
                }
                is QuickCheckViewModel.UiState.Ready -> ReadyContent(s, onOpenToken) {
                    askNotifications()
                    vm.watch()
                }
            }
        }
    }
}

@Composable
private fun ReadyContent(s: QuickCheckViewModel.UiState.Ready, onOpenToken: (String, Boolean) -> Unit, onWatch: () -> Unit) {
    val snap = s.report.snapshot
    val v = s.report.verdict
    Row(verticalAlignment = Alignment.CenterVertically) {
        TokenAvatar(snap.imageUrl, snap.symbol, size = 44.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(snap.name ?: "Unknown token", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${snap.symbol?.let { "\$$it · " } ?: ""}${Format.usdPrice(snap.priceUsd)} · liquidity ${Format.usdCompact(snap.market?.poolLiquidityUsd)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    VerdictHero(v, showReasons = false)
    if (snap.incomplete) {
        Text(
            "Some data didn't load in time, so this verdict may change. Open the full report to refresh.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
    v.checks.filter { it.status == CheckStatus.FAIL || it.status == CheckStatus.WARN }.take(4).forEach { CheckRow(it) }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(onClick = { onOpenToken(snap.mint, false) }, modifier = Modifier.weight(1f)) { Text("Full report") }
        FilledTonalButton(onClick = onWatch, enabled = !s.watched, modifier = Modifier.weight(1f)) {
            Icon(if (s.watched) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (s.watched) "Watching" else "Watch")
        }
    }
    OutlinedButton(onClick = { onOpenToken(snap.mint, true) }, modifier = Modifier.fillMaxWidth()) {
        Text("Swap with price check")
    }
    CoinGeckoAttribution(asOf = snap.fetchedAt)
}

@Composable
private fun Busy(text: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 24.dp), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.5.dp)
        Spacer(Modifier.width(14.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Message(text: String, onOpenApp: () -> Unit) {
    Text(text, style = MaterialTheme.typography.bodyLarge)
    Spacer(Modifier.height(4.dp))
    OutlinedButton(onClick = onOpenApp, modifier = Modifier.fillMaxWidth()) { Text("Open Wary") }
}
