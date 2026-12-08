package app.wary.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.wary.core.Format
import app.wary.core.SampleTokens
import app.wary.data.cg.Pool
import app.wary.data.cg.SearchHit
import app.wary.data.store.RecentCheck
import app.wary.ui.components.CoinGeckoAttribution
import app.wary.ui.components.ErrorState
import app.wary.ui.components.Placeholder
import app.wary.ui.components.TokenAvatar
import app.wary.ui.components.VerdictPill
import app.wary.ui.components.waryViewModel
import app.wary.ui.nav.Navigator
import app.wary.work.toLevel
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(navigator: Navigator) {
    val vm = waryViewModel { HomeViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val recents by vm.recents.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current

    LaunchedEffect(Unit) {
        navigator.pendingQuery?.let { query ->
            navigator.pendingQuery = null
            vm.submit(query)
        }
        vm.events.collect { event ->
            when (event) {
                is HomeEvent.OpenToken -> navigator.report(event.mint)
                is HomeEvent.OpenWallet -> navigator.wallet(event.address)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text("Wary")
                    }
                },
                actions = {
                    IconButton(onClick = navigator::settings) { Icon(Icons.Rounded.Settings, contentDescription = "Settings") }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                SearchCard(
                    input = state.input,
                    resolving = state.resolving,
                    error = state.error,
                    onInput = vm::onInput,
                    onSubmit = { focus.clearFocus(); vm.submit() },
                    onPasted = { text -> focus.clearFocus(); vm.submit(text) },
                    onScan = navigator::scan,
                    onSample = { mint -> focus.clearFocus(); navigator.report(mint) },
                )
            }
            if (state.choices.isNotEmpty()) {
                item {
                    ChoicesCard(
                        term = state.choicesTerm.orEmpty(),
                        hits = state.choices,
                        onPick = { navigator.report(it.tokenAddress) },
                        onClose = vm::clearChoices,
                    )
                }
            }
            if (recents.isEmpty()) {
                item { HowItWorksCard() }
            } else {
                item { SectionTitle("Recent checks") }
                items(recents, key = { "recent-" + it.mint }) { recent ->
                    RecentRow(recent) { navigator.report(recent.mint) }
                }
            }
            item {
                SectionTitle(
                    "Just launched on Solana",
                    subtitle = "The newest pools, live from Coingecko. Tap one to check it.",
                )
            }
            when {
                state.freshLoading && state.fresh.isEmpty() -> items(4) { Placeholder(height = 52.dp) }
                state.freshError != null && state.fresh.isEmpty() -> item { ErrorState(state.freshError!!, onRetry = vm::loadFresh) }
                else -> {
                    items(state.fresh, key = { "fresh-" + it.address }) { pool ->
                        FreshRow(pool) { pool.baseTokenAddress?.let(navigator::report) }
                    }
                }
            }
            if (state.fresh.isNotEmpty() || state.choices.isNotEmpty()) {
                item { CoinGeckoAttribution(asOf = state.freshAt) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchCard(
    input: String,
    resolving: Boolean,
    error: String?,
    onInput: (String) -> Unit,
    onSubmit: () -> Unit,
    onPasted: (String) -> Unit,
    onScan: () -> Unit,
    onSample: (String) -> Unit,
) {
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.extraLarge) {
        Column(Modifier.padding(18.dp)) {
            Text("Check a token before you buy", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(4.dp))
            Text(
                "Liquidity, holders, authorities and recent selling, read from live onchain data.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(
                value = input,
                onValueChange = onInput,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Token address, link or \$TICKER") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (resolving) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else if (input.isNotEmpty()) IconButton(onClick = { onInput("") }) { Icon(Icons.Rounded.Close, contentDescription = "Clear") }
                },
                singleLine = true,
                isError = error != null,
                supportingText = error?.let { { Text(it) } },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                shape = MaterialTheme.shapes.large,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilledTonalButton(
                    onClick = {
                        scope.launch {
                            val text = clipboard.getClipEntry()?.clipData?.takeIf { it.itemCount > 0 }
                                ?.getItemAt(0)?.coerceToText(context)?.toString()
                            if (!text.isNullOrBlank()) onPasted(text)
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Paste & check")
                }
                FilledTonalButton(onClick = onScan, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Scan QR")
                }
            }
            Spacer(Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Try", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SampleTokens.ALL.forEach { sample ->
                    SuggestionChip(onClick = { onSample(sample.mint) }, label = { Text(sample.symbol) })
                }
            }
        }
    }
}

@Composable
private fun HowItWorksCard() {
    Surface(color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f), shape = MaterialTheme.shapes.large) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.TouchApp, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text("Check from other apps", style = MaterialTheme.typography.titleSmall)
            }
            Spacer(Modifier.height(8.dp))
            listOf(
                "Copy a token address in Telegram or X, then tap “Check copied token” in Quick Settings or on the Wary widget. Settings adds both.",
                "In Chrome, select an address and tap “Check with Wary”.",
                "Or share a pump.fun, DEX Screener, Birdeye or Jupiter link to Wary.",
            ).forEachIndexed { i, line ->
                Text("${i + 1}. $line", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 2.dp))
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String, subtitle: String? = null) {
    Column(Modifier.padding(top = 4.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        subtitle?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun RecentRow(recent: RecentCheck, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TokenAvatar(recent.imageUrl, recent.symbol, size = 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(recent.symbol ?: recent.mint.take(6), style = MaterialTheme.typography.titleSmall, maxLines = 1)
            Text(
                recent.headline ?: (recent.name ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        VerdictPill(recent.level.toLevel(), compact = true)
    }
}

@Composable
private fun FreshRow(pool: Pool, onClick: () -> Unit) {
    val age = pool.createdAt?.let { Duration.between(it, Instant.now()) }
    val txns = pool.transactions["h1"]
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TokenAvatar(null, pool.name?.substringBefore(" "), size = 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(pool.name ?: pool.address.take(8), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${Format.age(age)} old · liquidity ${Format.usdCompact(pool.reserveUsd)}" +
                    (txns?.let { " · ${plural(it.buys, "buy")} / ${plural(it.sells, "sell")} 1h" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        TextButton(onClick = onClick) { Text("Check") }
    }
}

@Composable
private fun ChoicesCard(term: String, hits: List<SearchHit>, onPick: (SearchHit) -> Unit, onClose: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.large) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Tokens matching “$term”", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Copycats share names. Pick by liquidity and age, then check it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, contentDescription = "Close results") }
            }
            hits.forEachIndexed { index, hit ->
                if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onPick(hit) }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(hit.poolName ?: hit.tokenAddress, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "Liquidity ${Format.usdCompact(hit.reserveUsd)} · ${Format.age(hit.createdAt?.let { Duration.between(it, Instant.now()) })} old · ${hit.tokenAddress.take(4)}…${hit.tokenAddress.takeLast(4)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(Format.usdPrice(hit.priceUsd), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

private fun plural(count: Int, noun: String) = "$count $noun" + if (count == 1) "" else "s"
