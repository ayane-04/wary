package app.wary.ui.swap

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.wary.core.Format
import app.wary.data.TokenReport
import app.wary.risk.VerdictLevel
import app.wary.swap.SwapOutcome
import app.wary.swap.SwapQuote
import app.wary.swap.SwapSide
import app.wary.ui.components.CoinGeckoAttribution
import app.wary.ui.components.openUrl
import app.wary.ui.components.toneFor
import app.wary.ui.components.waryViewModel
import app.wary.ui.theme.WaryThemeExt
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwapSheet(report: TokenReport, onDismiss: () -> Unit, initialSide: SwapSide = SwapSide.BUY) {
    val s = report.snapshot
    val symbol = s.symbol ?: "token"
    val decimals = s.mintAccount?.decimals ?: s.info?.decimals ?: s.market?.decimals
    val vm = waryViewModel(key = "swap-${s.mint}") { SwapViewModel(it, s.mint, symbol, decimals, initialSide) }
    val state by vm.state.collectAsStateWithLifecycle()
    val session by vm.session.collectAsStateWithLifecycle()
    val activity = LocalActivity.current as? ComponentActivity
    val context = LocalContext.current
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val flagged = report.verdict.level == VerdictLevel.DANGER || report.verdict.level == VerdictLevel.CAUTION

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(if (state.side == SwapSide.BUY) "Buy \$$symbol" else "Sell \$$symbol", style = MaterialTheme.typography.titleLarge)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = state.side == SwapSide.BUY,
                    onClick = { vm.setSide(SwapSide.BUY) },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                ) { Text("Buy with SOL") }
                SegmentedButton(
                    selected = state.side == SwapSide.SELL,
                    onClick = { vm.setSide(SwapSide.SELL) },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                ) { Text("Sell for SOL") }
            }

            if (flagged && state.side == SwapSide.BUY) {
                val tone = toneFor(report.verdict.level)
                Surface(color = tone.container, shape = MaterialTheme.shapes.medium) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(tone.icon, contentDescription = null, tint = tone.color)
                            Spacer(Modifier.width(8.dp))
                            Text("Wary verdict: ${report.verdict.title}", style = MaterialTheme.typography.titleSmall, color = tone.onContainer)
                        }
                        report.verdict.reasons.firstOrNull()?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = tone.onContainer, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
            }

            val unit = if (state.side == SwapSide.BUY) "SOL" else symbol
            OutlinedTextField(
                value = state.amountText,
                onValueChange = vm::setAmount,
                label = { Text("You pay ($unit)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
                supportingText = {
                    val balance = if (state.side == SwapSide.BUY) state.solBalance?.let { "${Format.amount(it)} SOL" } else state.tokenBalance?.let { "${Format.amount(it)} $symbol" }
                    if (balance != null) Text("In wallet: $balance")
                },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.side == SwapSide.BUY) {
                    listOf("0.05", "0.1", "0.25", "0.5").forEach { preset ->
                        SuggestionChip(onClick = { vm.setAmount(preset) }, label = { Text("$preset SOL") })
                    }
                } else {
                    listOf(0.25 to "25%", 0.5 to "50%", 1.0 to "All").forEach { (f, label) ->
                        SuggestionChip(onClick = { vm.setFraction(f) }, label = { Text(label) }, enabled = (state.tokenBalance ?: 0.0) > 0)
                    }
                }
            }

            QuoteCard(state.quote, state.quoting, state.quoteError, symbol)

            if (flagged && state.side == SwapSide.BUY) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = state.riskAcknowledged, onCheckedChange = vm::acknowledgeRisk)
                    Text("I understand the risks Wary flagged", style = MaterialTheme.typography.bodyMedium)
                }
            }

            state.outcome?.let { OutcomeCard(it) { sig -> openUrl(context, "https://solscan.io/tx/$sig") } }
            state.error?.let { message ->
                Column {
                    Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    if (state.requote) {
                        TextButton(onClick = vm::refreshQuote, enabled = !state.quoting) { Text("Get a fresh quote") }
                    }
                }
            }

            val canSwap = state.quote != null && !state.executing && !state.quoting &&
                (!flagged || state.side == SwapSide.SELL || state.riskAcknowledged)
            if (session.address == null) {
                Button(onClick = { activity?.let(vm::connect) }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Text("Connect wallet to swap")
                }
            } else {
                Button(
                    onClick = { activity?.let(vm::swap) },
                    enabled = canSwap,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    if (state.executing) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Confirm in your wallet…")
                    } else {
                        Text(if (state.side == SwapSide.BUY) "Swap with wallet" else "Sell with wallet")
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                CoinGeckoAttribution(Modifier.weight(1f))
                TextButton(onClick = { openUrl(context, "https://jup.ag") }) {
                    Text("Powered by Jupiter", style = MaterialTheme.typography.labelSmall)
                }
            }
            Text(
                "Swaps run on Solana mainnet with real funds. Wary never holds your keys; your wallet shows the transaction before you approve it. Not financial advice.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun QuoteCard(quote: SwapQuote?, quoting: Boolean, error: String?, symbol: String) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                quote == null && quoting -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Getting the best route from Jupiter…", style = MaterialTheme.typography.bodyMedium)
                }
                quote == null && error != null -> Text(error, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                quote == null -> Text("Enter an amount to get a quote.", style = MaterialTheme.typography.bodyMedium)
                else -> {
                    val outUnit = if (quote.side == SwapSide.BUY) symbol else "SOL"
                    QuoteLine("You receive", "≈ ${Format.amount(quote.outUi)} $outUnit")
                    quote.minOutUi?.takeIf { it < quote.outUi }?.let { QuoteLine("Minimum after slippage", "${Format.amount(it)} $outUnit") }
                    QuoteLine("Price impact", quote.priceImpactPercent?.let { Format.percent(abs(it), 2) } ?: "—")
                    QuoteLine("Route", quote.routeLabels.take(3).joinToString(" → ").ifEmpty { quote.router ?: "—" })
                    HorizontalDivider()
                    val pc = quote.priceCheck
                    val tone = toneFor(pc.status)
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(tone.icon, contentDescription = tone.label, tint = tone.color, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("Price check vs Coingecko", style = MaterialTheme.typography.labelLarge)
                            Text(pc.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (pc.valueInUsd != null && pc.valueOutUsd != null) {
                                Text(
                                    "Value in ${Format.usdCompact(pc.valueInUsd)} → value out ${Format.usdCompact(pc.valueOutUsd)} at Coingecko prices",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuoteLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun OutcomeCard(outcome: SwapOutcome, onOpen: (String) -> Unit) {
    val v = WaryThemeExt.verdict
    val (title, color) = when (outcome) {
        is SwapOutcome.Landed -> "Swap complete" to v.clear
        is SwapOutcome.Confirmed -> "Swap confirmed on chain" to v.clear
        is SwapOutcome.Pending -> "Submitted; confirmation pending" to v.caution
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.medium) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = color)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text("${outcome.signature.take(10)}…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { onOpen(outcome.signature) }) {
                Text("View")
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.padding(start = 4.dp).size(14.dp))
            }
        }
    }
}
