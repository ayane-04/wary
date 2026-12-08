package app.wary.ui.wallet

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.wary.core.Format
import app.wary.core.SolanaAddress
import app.wary.data.Holding
import app.wary.risk.VerdictLevel
import app.wary.seeker.Skr
import app.wary.ui.components.AddressChip
import app.wary.ui.components.CoinGeckoAttribution
import app.wary.ui.components.EmptyState
import app.wary.ui.components.ErrorState
import app.wary.ui.components.FlagCounts
import app.wary.ui.components.Placeholder
import app.wary.ui.components.TokenAvatar
import app.wary.ui.components.VerdictPill
import app.wary.ui.components.openUrl
import app.wary.ui.components.rememberNotificationPermission
import app.wary.ui.components.waryViewModel
import app.wary.ui.nav.Navigator
import app.wary.ui.theme.WaryThemeExt
import com.solanamobile.seekerconnect.WalletAvailability
import com.solanamobile.seekerconnect.compose.SeekerConnectButton
import com.solanamobile.seekerconnect.compose.SeekerConnectButtonVariant

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalletScreen(navigator: Navigator) {
    val vm = waryViewModel(key = "wallet-tab") { WalletViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val session by vm.session.collectAsStateWithLifecycle()
    val activity = LocalActivity.current as? ComponentActivity
    val askNotifications = rememberNotificationPermission()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Wallet") },
                actions = {
                    if (session.signedIn) {
                        IconButton(onClick = vm::rescan, enabled = !state.scanning) { Icon(Icons.Rounded.Refresh, contentDescription = "Rescan") }
                        IconButton(onClick = vm::disconnect) { Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = "Disconnect") }
                    }
                },
            )
        },
    ) { padding ->
        if (!session.signedIn) {
            ConnectContent(
                modifier = Modifier.padding(top = padding.calculateTopPadding()),
                availability = vm.availability,
                busy = state.busy,
                message = state.message,
                onConnect = { activity?.let(vm::connect) },
            )
        } else {
            HoldingsContent(
                state = state,
                owner = session.address,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding(), bottom = 24.dp),
                onOpen = { navigator.report(it) },
                onCheck = vm::checkToken,
                onWatchFlagged = {
                    askNotifications()
                    vm.watchFlagged()
                },
                onRetry = vm::rescan,
                signedIn = true,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalletViewScreen(address: String, navigator: Navigator) {
    val vm = waryViewModel(key = "wallet-view-$address") { WalletViewModel(it, fixedAddress = address) }
    val state by vm.state.collectAsStateWithLifecycle()
    val askNotifications = rememberNotificationPermission()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Wallet ${SolanaAddress.short(address)}") },
                navigationIcon = { IconButton(onClick = { navigator.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") } },
                actions = { IconButton(onClick = vm::rescan, enabled = !state.scanning) { Icon(Icons.Rounded.Refresh, contentDescription = "Rescan") } },
            )
        },
    ) { padding ->
        HoldingsContent(
            state = state,
            owner = address,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding(), bottom = 24.dp),
            onOpen = { navigator.report(it) },
            onCheck = vm::checkToken,
            onWatchFlagged = {
                askNotifications()
                vm.watchFlagged()
            },
            onRetry = vm::rescan,
            signedIn = false,
        )
    }
}

@Composable
private fun ConnectContent(
    modifier: Modifier,
    availability: WalletAvailability,
    busy: Boolean,
    message: String?,
    onConnect: () -> Unit,
) {
    val context = LocalContext.current
    Column(modifier.fillMaxSize().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        EmptyState(
            icon = Icons.Rounded.AccountBalanceWallet,
            title = "Scan your wallet for risky tokens",
            body = "Wary checks every token you hold, flags rugs and scam airdrops, and can alert you if liquidity is pulled. " +
                "Connecting asks your wallet to sign a free Sign-In With Solana message: no transaction, no fees.",
        )
        when (availability) {
            WalletAvailability.CERTIFIED -> SeekerConnectButton(
                onClick = onConnect,
                variant = SeekerConnectButtonVariant.SIGN_IN,
                enabled = !busy,
            )
            else -> Button(onClick = onConnect, enabled = !busy, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                }
                Text("Connect & sign in with wallet")
            }
        }
        if (availability == WalletAvailability.NONE) {
            Spacer(Modifier.height(12.dp))
            Text(
                "No Solana wallet app found on this phone. Install a Mobile Wallet Adapter wallet such as Phantom or Solflare, or Solana Mobile's Fake Wallet for testing.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { openUrl(context, "https://docs.solanamobile.com/get-started/mobile-wallet-adapter") }) { Text("Which wallets work?") }
        }
        message?.let {
            Spacer(Modifier.height(12.dp))
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }
        Spacer(Modifier.height(16.dp))
        Text(
            "Works with any Mobile Wallet Adapter wallet; on Seeker it uses the built-in Seeker wallet via Seeker Connect.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun HoldingsContent(
    state: WalletUiState,
    owner: String?,
    contentPadding: PaddingValues,
    onOpen: (String) -> Unit,
    onCheck: (String) -> Unit,
    onWatchFlagged: () -> Unit,
    onRetry: () -> Unit,
    signedIn: Boolean,
) {
    val context = LocalContext.current
    val scan = state.scan
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.extraLarge) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        owner?.let { AddressChip(it, label = if (signedIn) "You" else "Wallet") }
                        Spacer(Modifier.weight(1f))
                        if (signedIn) {
                            Icon(Icons.Rounded.Verified, contentDescription = null, tint = WaryThemeExt.verdict.clear, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Signed in", style = MaterialTheme.typography.labelMedium, color = WaryThemeExt.verdict.clear)
                        }
                    }
                    Text(Format.usdCompact(scan?.totalValueUsd), style = MaterialTheme.typography.headlineMedium)
                    if (scan != null && scan.seekerGenesisMints.isNotEmpty()) {
                        SeekerBadge(scan.seekerGenesisMints.size)
                    }
                    RiskSummary(state)
                    val flaggedCount = state.risks.values.count { it.verdict?.level == VerdictLevel.DANGER || it.verdict?.level == VerdictLevel.CAUTION }
                    if (flaggedCount > 0) {
                        FilledTonalButton(onClick = onWatchFlagged, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Alert me about the $flaggedCount flagged tokens")
                        }
                    }
                    state.message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                }
            }
        }
        when {
            scan == null && state.scanning -> items(5) { Placeholder(height = 56.dp) }
            scan == null && state.scanError != null -> item { ErrorState(state.scanError, onRetry = onRetry) }
            scan != null -> {
                scan.holdings.firstOrNull { it.mint == Skr.MINT }?.let { skr ->
                    item { SkrCard(skr) { openUrl(context, Skr.STAKE_URL) } }
                }
                if (scan.holdings.isEmpty()) {
                    item { EmptyState(Icons.Rounded.AccountBalanceWallet, "No tokens yet", "This wallet holds no SOL or SPL tokens.") }
                }
                items(scan.holdings, key = { it.mint }) { holding ->
                    val canCheck = state.canCheck(holding)
                    HoldingRow(
                        holding,
                        state.risks[holding.mint],
                        checking = state.isChecking(holding.mint),
                        canCheck = canCheck,
                        onClick = { if (canCheck) onCheck(holding.mint) else onOpen(holding.mint) },
                    )
                }
                if (scan.unpricedCount > 0) {
                    item {
                        Text(
                            "${scan.unpricedCount} token(s) have no market price. Unknown tokens that appear in a wallet unasked are often scam airdrops: don't open their links or try to sell them.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                scan.notes.forEach { note -> item { Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
                if (scan.usesCoingecko) item { CoinGeckoAttribution(asOf = scan.fetchedAt) }
            }
        }
    }
}

@Composable
private fun RiskSummary(state: WalletUiState) {
    if (state.riskTotal == 0) return
    val done = state.risks.size
    val failed = state.risks.values.count { it.verdict == null }
    val checked = done - failed
    val tokens = state.scan?.holdings?.count { !it.isNative } ?: state.riskTotal
    val danger = state.risks.values.count { it.verdict?.level == VerdictLevel.DANGER }
    val caution = state.risks.values.count { it.verdict?.level == VerdictLevel.CAUTION }
    Column {
        Text(
            when {
                done < state.riskTotal -> "Checking tokens… $done of ${state.riskTotal}"
                tokens > checked -> "Checked $checked of $tokens tokens: $danger high risk, $caution caution"
                else -> "Checked $checked tokens: $danger high risk, $caution caution"
            },
            style = MaterialTheme.typography.bodyMedium,
        )
        if (done < state.riskTotal) {
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(progress = { done.toFloat() / state.riskTotal }, modifier = Modifier.fillMaxWidth())
        } else if (failed > 0) {
            Text(
                "$failed couldn't be checked. Rescan to try again.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        if (tokens > state.riskTotal) {
            Text(
                "Wary checks the ${WalletViewModel.MAX_RISK_CHECKS} largest on its own. Tap any other token to check it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun SeekerBadge(count: Int) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.small) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Verified, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                if (count == 1) "Seeker Genesis holder" else "Seeker Genesis holder ($count devices)",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

@Composable
private fun SkrCard(holding: Holding, onStake: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f), shape = MaterialTheme.shapes.large) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("SKR · Seeker", style = MaterialTheme.typography.titleSmall)
                Text(
                    "${Format.amount(holding.balance)} SKR · ${Format.usdCompact(holding.valueUsd)}" +
                        (holding.change24hPercent?.let { " · ${Format.percentSigned(it)} 24h" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text("Stake SKR to a Guardian to earn rewards.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = onStake) { Text("Stake") }
        }
    }
}

@Composable
private fun HoldingRow(holding: Holding, risk: HoldingRisk?, checking: Boolean, canCheck: Boolean, onClick: () -> Unit) {
    val v = WaryThemeExt.verdict
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = !holding.isNative, onClickLabel = if (canCheck) "Check token" else "Open report", onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TokenAvatar(holding.imageUrl ?: risk?.imageUrl, holding.symbol ?: risk?.symbol, size = 42.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                holding.symbol ?: risk?.symbol ?: SolanaAddress.short(holding.mint),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${Format.amount(holding.balance)} · ${Format.usdCompact(holding.valueUsd)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            when {
                holding.isNative -> Text("Native SOL", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                risk?.verdict != null -> {
                    VerdictPill(risk.verdict.level, compact = true)
                    FlagCounts(risk.verdict.failCount, risk.verdict.warnCount, Modifier.padding(top = 2.dp))
                }
                checking -> CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                risk?.error != null -> Text("Check failed", style = MaterialTheme.typography.labelSmall, color = v.unknown)
                canCheck -> Text("Tap to check", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                else -> Text(
                    holding.change24hPercent?.let { Format.percentSigned(it) } ?: "",
                    style = MaterialTheme.typography.labelMedium,
                    color = if ((holding.change24hPercent ?: 0.0) >= 0) v.gain else v.loss,
                )
            }
        }
    }
}
