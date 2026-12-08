package app.wary.ui.report

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.wary.core.Format
import app.wary.core.SolanaAddress
import app.wary.data.TokenReport
import app.wary.data.cg.TradeKind
import app.wary.risk.CheckStatus
import app.wary.risk.TokenSnapshot
import app.wary.risk.VerdictLevel
import app.wary.swap.SwapSide
import app.wary.ui.components.AddressChip
import app.wary.ui.components.CheckRow
import app.wary.ui.components.CoinGeckoAttribution
import app.wary.ui.components.ErrorState
import app.wary.ui.components.Placeholder
import app.wary.ui.components.PriceChart
import app.wary.ui.components.SectionCard
import app.wary.ui.components.Stat
import app.wary.ui.components.TokenAvatar
import app.wary.ui.components.VerdictHero
import app.wary.ui.components.openUrl
import app.wary.ui.components.rememberNotificationPermission
import app.wary.ui.components.waryViewModel
import app.wary.ui.nav.Navigator
import app.wary.ui.swap.SwapSheet
import app.wary.ui.theme.WaryThemeExt
import java.time.Duration
import java.time.Instant
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportScreen(mint: String, swapSide: String?, navigator: Navigator) {
    val vm = waryViewModel(key = "report-$mint") { ReportViewModel(it, mint) }
    val state by vm.state.collectAsStateWithLifecycle()
    val watched by vm.watched.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showSwap by rememberSaveable { mutableStateOf(swapSide != null) }
    val initialSide = if (swapSide == "sell") SwapSide.SELL else SwapSide.BUY
    val report = state.report
    val askNotifications = rememberNotificationPermission()
    LifecycleResumeEffect(vm) {
        vm.onResume()
        onPauseOrDispose { }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        report?.snapshot?.symbol?.let { "\$$it" } ?: SolanaAddress.short(mint),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { navigator.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    IconButton(onClick = { vm.load(force = true) }, enabled = !state.loading && !state.refreshing) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh")
                    }
                    IconButton(
                        onClick = {
                            vm.shareText()?.let { text ->
                                context.startActivity(
                                    Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share verdict"),
                                )
                            }
                        },
                        enabled = report != null,
                    ) { Icon(Icons.Rounded.Share, contentDescription = "Share verdict") }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
            when {
                report != null -> ReportContent(
                    report = report,
                    watched = watched,
                    refreshing = state.refreshing,
                    onBuy = { showSwap = true },
                    onWatch = {
                        if (!watched) askNotifications()
                        vm.toggleWatch()
                    },
                    onOpen = { openUrl(context, it) },
                )
                state.loading -> LoadingReport()
                else -> ErrorState(state.error ?: "Could not load this token.", Modifier.padding(top = 48.dp)) { vm.load(force = true) }
            }
        }
    }

    if (showSwap && report != null) {
        SwapSheet(report = report, onDismiss = { showSwap = false }, initialSide = initialSide)
    }
}

@Composable
private fun LoadingReport() {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(56.dp).clip(MaterialTheme.shapes.extraLarge).background(MaterialTheme.colorScheme.surfaceContainerHighest))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Placeholder(height = 18.dp, widthFraction = 0.6f)
                Placeholder(height = 14.dp, widthFraction = 0.4f)
            }
        }
        Placeholder(height = 120.dp)
        Placeholder(height = 110.dp)
        Text(
            "Checking liquidity, holders, authorities and recent trades…",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        repeat(5) { Placeholder(height = 44.dp) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReportContent(
    report: TokenReport,
    watched: Boolean,
    refreshing: Boolean,
    onBuy: () -> Unit,
    onWatch: () -> Unit,
    onOpen: (String) -> Unit,
) {
    val s = report.snapshot
    val v = report.verdict
    val verdictColors = WaryThemeExt.verdict
    val change24 = s.topPool?.priceChange?.get("h24")
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (refreshing) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TokenAvatar(s.imageUrl, s.symbol, size = 56.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(s.name ?: "Unknown token", style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(Format.usdPrice(s.priceUsd), style = MaterialTheme.typography.headlineSmall)
                        Spacer(Modifier.width(8.dp))
                        if (change24 != null) {
                            Text(
                                Format.percentSigned(change24) + " 24h",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (change24 >= 0) verdictColors.gain else verdictColors.loss,
                                modifier = Modifier.padding(bottom = 3.dp),
                            )
                        }
                    }
                }
            }
        }
        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                AddressChip(s.mint, label = "Mint")
                if (s.mintAccount?.isToken2022 == true) InfoChip("Token-2022")
                s.info?.coingeckoCoinId?.let { InfoChip("Listed on Coingecko") }
                if (s.onLaunchpadCurve) {
                    InfoChip(s.launchpad?.graduationPercent?.let { "Bonding curve ${Format.percent(it, 0)}" } ?: "Bonding curve")
                }
            }
        }
        // A line through a few 4-hour closes hides an intraday crash (a young token can show a rising line
        // while sitting 85% below its high), so the chart waits for a day of candles.
        s.candles?.takeIf { it.size >= MIN_CHART_CANDLES }?.let { candles ->
            item {
                Column {
                    PriceChart(candles.map { it.close })
                    Text(
                        "Last ${Format.age(Duration.between(candles.first().time, Instant.now()))} · 4-hour candles",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                VerdictHero(v)
                if (s.incomplete) IncompleteNote()
                CoinGeckoAttribution(asOf = s.fetchedAt)
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (v.level == VerdictLevel.DANGER) {
                    OutlinedButton(onClick = onBuy, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Swap anyway")
                    }
                } else {
                    Button(onClick = onBuy, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Buy")
                    }
                }
                FilledTonalButton(
                    onClick = onWatch,
                    modifier = Modifier.weight(1f),
                    colors = if (watched) ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.secondaryContainer) else ButtonDefaults.filledTonalButtonColors(),
                ) {
                    Icon(if (watched) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (watched) "Watching" else "Watch & alert")
                }
            }
        }
        val groups = listOf(
            "Red flags" to CheckStatus.FAIL,
            "Warnings" to CheckStatus.WARN,
            "Looks fine" to CheckStatus.PASS,
            "Good to know" to CheckStatus.INFO,
            "Not enough data" to CheckStatus.UNKNOWN,
        )
        groups.forEach { (title, status) ->
            val checks = v.checks.filter { it.status == status }
            if (checks.isNotEmpty()) {
                item(key = "group-$title") {
                    SectionCard(title = "$title (${checks.size})") {
                        checks.forEach { CheckRow(it, Modifier.padding(horizontal = 4.dp)) }
                    }
                }
            }
        }
        item { MarketCard(report) }
        s.topHolders?.holders?.takeIf { it.isNotEmpty() }?.let { holders ->
            item {
                SectionCard(title = "Top holders") {
                    holders.take(10).forEach { h ->
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("${h.rank}", style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Column(Modifier.weight(1f)) {
                                Text(h.label ?: SolanaAddress.short(h.address, 5, 5), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                ShareBar(((h.percent ?: 0.0) / 100.0).toFloat())
                            }
                            Spacer(Modifier.width(10.dp))
                            Text(Format.percent(h.percent, 2), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
        tradingSummary(s)?.let { t ->
            item {
                val buyUsd = t.buyUsd
                val sellUsd = t.sellUsd
                SectionCard(title = t.title) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Row {
                            Stat("Bought", Format.usdCompact(buyUsd), Modifier.weight(1f), verdictColors.gain)
                            Stat("Sold", Format.usdCompact(sellUsd), Modifier.weight(1f), verdictColors.loss)
                            Stat(t.countLabel, t.countValue, Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(8.dp))
                        val total = (buyUsd + sellUsd).takeIf { it > 0 } ?: 1.0
                        Row(Modifier.fillMaxWidth().height(8.dp).clip(MaterialTheme.shapes.small)) {
                            Box(Modifier.fillMaxHeight().weight((buyUsd / total).toFloat().coerceAtLeast(0.001f)).background(verdictColors.gain))
                            Box(Modifier.fillMaxHeight().weight((sellUsd / total).toFloat().coerceAtLeast(0.001f)).background(verdictColors.loss))
                        }
                    }
                }
            }
        }
        if (s.failures.isNotEmpty()) {
            item {
                Text(
                    "Some data could not be loaded (${s.failures.keys.joinToString()}). Checks that need it are marked “Not enough data”.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            Column(Modifier.fillMaxWidth().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    "Onchain data via Coingecko API (GeckoTerminal) and Solana RPC. Wary's verdict is an automated summary, not financial advice. Data can lag by minutes.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
                Row {
                    TextButton(onClick = { onOpen("https://www.geckoterminal.com/solana/tokens/${s.mint}") }) {
                        Text("GeckoTerminal")
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.padding(start = 4.dp).size(14.dp))
                    }
                    s.info?.coingeckoCoinId?.let { id ->
                        TextButton(onClick = { onOpen("https://www.coingecko.com/en/coins/$id") }) {
                            Text("Coingecko")
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.padding(start = 4.dp).size(14.dp))
                        }
                    }
                    TextButton(onClick = { onOpen("https://solscan.io/token/${s.mint}") }) {
                        Text("Explorer")
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.padding(start = 4.dp).size(14.dp))
                    }
                }
            }
        }
    }
}

private class TradingSummary(val title: String, val buyUsd: Double, val sellUsd: Double, val countLabel: String, val countValue: String)

private fun tradingSummary(s: TokenSnapshot): TradingSummary? {
    val pool = s.mainPoolDetail
    val buy = pool?.buyVolumeUsd?.get("h24")
    val sell = pool?.sellVolumeUsd?.get("h24")
    if (pool != null && buy != null && sell != null) {
        val tx = pool.transactions["h24"]
        return TradingSummary(
            "24h trading · ${pool.name ?: "main pool"}", buy, sell,
            "Buyers / sellers", tx?.let { "${it.buyers ?: it.buys} / ${it.sellers ?: it.sells}" } ?: "—",
        )
    }
    val trades = s.trades?.takeIf { it.isNotEmpty() } ?: return null
    val span = Duration.between(trades.minOf { it.timestamp }, s.fetchedAt)
    return TradingSummary(
        "Latest ${trades.size} trades · ${Format.age(span)}",
        trades.filter { it.kind == TradeKind.BUY }.sumOf { it.volumeUsd },
        trades.filter { it.kind == TradeKind.SELL }.sumOf { it.volumeUsd },
        "Buys / sells", "${trades.count { it.kind == TradeKind.BUY }} / ${trades.count { it.kind == TradeKind.SELL }}",
    )
}

@Composable
private fun MarketCard(report: TokenReport) {
    val s = report.snapshot
    val m = s.market
    val info = s.info
    val oldestPool = m?.topPools?.mapNotNull { it.createdAt }?.minOrNull()
    SectionCard(title = "Market") {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row {
                Stat("Liquidity", Format.usdCompact(m?.poolLiquidityUsd), Modifier.weight(1f))
                Stat(if (m?.marketCapUsd != null) "Market cap" else "FDV", Format.usdCompact(m?.marketCapUsd ?: m?.fdvUsd), Modifier.weight(1f))
            }
            Row {
                Stat("Volume 24h", Format.usdCompact(m?.volume24hUsd), Modifier.weight(1f))
                Stat("Holders", Format.count(info?.holdersCount), Modifier.weight(1f))
            }
            Row {
                Stat("Oldest pool", oldestPool?.let { Format.age(Duration.between(it, Instant.now())) } ?: "—", Modifier.weight(1f))
                Stat("GT score", info?.gtScore?.let { String.format(Locale.US, "%.0f / 100", it) } ?: "—", Modifier.weight(1f))
            }
        }
    }
}

private const val MIN_CHART_CANDLES = 6

@Composable
private fun IncompleteNote() {
    Text(
        "Some data didn't load in time, so this verdict may change. Tap refresh to try again.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.padding(horizontal = 6.dp),
    )
}

@Composable
private fun InfoChip(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    )
}

@Composable
private fun ShareBar(fraction: Float) {
    Box(
        Modifier
            .padding(top = 3.dp)
            .fillMaxWidth()
            .height(4.dp)
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.primary),
        )
    }
}
