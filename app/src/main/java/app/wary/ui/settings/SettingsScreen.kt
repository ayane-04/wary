package app.wary.ui.settings

import android.app.StatusBarManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon as TileIcon
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.wary.BuildConfig
import app.wary.R
import app.wary.container
import app.wary.seeker.Skr
import app.wary.ui.components.COINGECKO_API_URL
import app.wary.ui.components.SectionCard
import app.wary.ui.components.openUrl
import app.wary.ui.nav.Navigator
import app.wary.tile.CheckClipboardTileService
import app.wary.widget.WatchWidgetReceiver
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(navigator: Navigator) {
    val context = LocalContext.current
    val c = context.container
    val scope = rememberCoroutineScope()
    val seeker by c.store.seekerStatus.collectAsStateWithLifecycle(initialValue = null)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("About Wary") },
                navigationIcon = { IconButton(onClick = { navigator.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding(), bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                SectionCard(title = "Data sources") {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Image(
                            painterResource(R.drawable.coingecko_attribution),
                            contentDescription = "Coingecko",
                            modifier = Modifier.height(36.dp).clickable { openUrl(context, COINGECKO_API_URL) },
                        )
                        Text(
                            "Data by Coingecko API: prices, liquidity, pools, holders, trades, token security and wallet balances (onchain data from GeckoTerminal).",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        TextButton(onClick = { openUrl(context, COINGECKO_API_URL) }) {
                            Text("coingecko.com/en/api")
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.padding(start = 4.dp))
                        }
                        HorizontalDivider()
                        Text("Solana RPC: mint accounts (authorities, Token-2022 extensions), token balances, Seeker Genesis Token check.", style = MaterialTheme.typography.bodyMedium)
                        Text("Swaps: Powered by Jupiter (Swap API). Wallet signing: Mobile Wallet Adapter via Solana Mobile's Seeker Connect.", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            item {
                SectionCard(title = "How the verdict works") {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "Wary runs a fixed list of checks on live data. One red flag, or three warnings together, makes the verdict “High risk”. " +
                                "One or two warnings make it “Caution”. “No red flags” means every check that had data passed. " +
                                "Tap any line to see the figure, the API field it came from and when it was updated.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            "A clean verdict is not a guarantee: rug pulls can happen to tokens that pass. Wary is not financial advice.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item {
                SectionCard(title = "Check what you copied") {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text(
                            "Copy a token address in any app, then tap “Check copied token” in Quick Settings or on the " +
                                "home-screen widget. The widget also shows your watchlist.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { requestTile(context) }) { Text("Add tile") }
                            OutlinedButton(onClick = {
                                val manager = context.getSystemService(AppWidgetManager::class.java)
                                if (manager?.isRequestPinAppWidgetSupported == true) {
                                    manager.requestPinAppWidget(ComponentName(context, WatchWidgetReceiver::class.java), null, null)
                                } else {
                                    Toast.makeText(context, "Long-press your home screen → Widgets → Wary", Toast.LENGTH_LONG).show()
                                }
                            }) {
                                Icon(Icons.Rounded.Widgets, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Add widget")
                            }
                        }
                    }
                }
            }
            item {
                SectionCard(title = "Seeker") {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val status = seeker
                        Text(
                            when {
                                status == null -> "Connect your wallet to check for a Seeker Genesis Token."
                                status.sgtMints.isEmpty() -> "No Seeker Genesis Token in the connected wallet."
                                status.sgtMints.size == 1 -> "This wallet holds a Seeker Genesis Token."
                                else -> "This wallet holds ${status.sgtMints.size} Seeker Genesis Tokens."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Row {
                            TextButton(onClick = { openUrl(context, Skr.DOCS_URL) }) { Text("About SKR") }
                            TextButton(onClick = { openUrl(context, Skr.STAKE_URL) }) { Text("Stake SKR") }
                        }
                    }
                }
            }
            item {
                SectionCard(title = "Legal") {
                    Column(Modifier.padding(horizontal = 8.dp)) {
                        TextButton(onClick = navigator::legal) { Text("Privacy policy and terms of use") }
                        Text(
                            "Wary ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                    }
                }
            }
            if (BuildConfig.DEBUG) {
                item {
                    var proxy by remember { mutableStateOf(c.proxyBase()) }
                    SectionCard(title = "Developer (debug builds only)") {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = proxy, onValueChange = { proxy = it }, label = { Text("Proxy base URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Button(onClick = {
                                    scope.launch {
                                        c.store.setProxyOverride(proxy)
                                        Toast.makeText(context, "Proxy set", Toast.LENGTH_SHORT).show()
                                    }
                                }) { Text("Save") }
                                TextButton(onClick = {
                                    scope.launch {
                                        c.store.setProxyOverride(null)
                                        proxy = BuildConfig.PROXY_BASE
                                    }
                                }) { Text("Reset") }
                            }
                            Text("Emulator: http://10.0.2.2:8787 · USB phone with adb reverse: http://127.0.0.1:8787", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

private fun requestTile(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        context.getSystemService(StatusBarManager::class.java).requestAddTileService(
            ComponentName(context, CheckClipboardTileService::class.java),
            context.getString(R.string.tile_label),
            TileIcon.createWithResource(context, R.drawable.ic_stat_wary),
            context.mainExecutor,
        ) {}
    } else {
        Toast.makeText(context, "Open Quick Settings, tap the pencil and drag in “Check copied token”.", Toast.LENGTH_LONG).show()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LegalScreen(navigator: Navigator) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Privacy & terms") },
                navigationIcon = { IconButton(onClick = { navigator.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = padding.calculateTopPadding(), bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { Text("Privacy policy", style = MaterialTheme.typography.titleLarge) }
            item { Text(LegalText.PRIVACY, style = MaterialTheme.typography.bodyMedium) }
            item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
            item { Text("Terms of use", style = MaterialTheme.typography.titleLarge) }
            item { Text(LegalText.TERMS, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}
