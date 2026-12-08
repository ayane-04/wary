package app.wary.ui.watch

import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.NotificationAdd
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.wary.AppContainer
import app.wary.core.Format
import app.wary.core.SampleTokens
import app.wary.data.store.AlertEvent
import app.wary.data.store.AlertRules
import app.wary.data.store.WatchItem
import app.wary.ui.components.CoinGeckoAttribution
import app.wary.ui.components.EmptyState
import app.wary.ui.components.TokenAvatar
import app.wary.ui.components.VerdictPill
import app.wary.ui.components.rememberNotificationPermission
import app.wary.ui.components.waryViewModel
import app.wary.ui.nav.Navigator
import app.wary.ui.theme.WaryThemeExt
import app.wary.work.AlertScheduler
import app.wary.work.Notifications
import app.wary.work.toLevel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant

class WatchlistViewModel(private val c: AppContainer) : ViewModel() {
    val items = c.store.watchlist.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val alerts = c.store.alertLog.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val enabled = c.store.alertsEnabled.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    fun setEnabled(on: Boolean) = viewModelScope.launch {
        c.store.setAlertsEnabled(on)
        if (on) AlertScheduler.ensureScheduled(c.app)
    }

    fun checkNow() = AlertScheduler.runNow(c.app)

    fun remove(mint: String) = viewModelScope.launch { c.store.removeWatch(mint) }

    fun updateRules(mint: String, rules: AlertRules) = viewModelScope.launch {
        c.store.updateWatchlist { list -> list.map { if (it.mint == mint) it.copy(rules = rules) else it } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchlistScreen(navigator: Navigator) {
    val vm = waryViewModel { WatchlistViewModel(it) }
    val items by vm.items.collectAsStateWithLifecycle()
    val alerts by vm.alerts.collectAsStateWithLifecycle()
    val enabled by vm.enabled.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var permissionGranted by remember { mutableStateOf(Notifications.canPost(context)) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionGranted = granted
    }
    val sendTestAlert = rememberNotificationPermission { granted ->
        permissionGranted = granted
        val manager = NotificationManagerCompat.from(context)
        if (granted && manager.areNotificationsEnabled()) {
            val item = items.firstOrNull()
            if (item != null) {
                Notifications.postTest(context, item.mint, item.symbol ?: "the token")
            } else {
                Notifications.postTest(context, SampleTokens.BONK, "BONK")
            }
        } else {
            Toast.makeText(context, "Notifications are off for Wary. Turn them on in Android settings.", Toast.LENGTH_LONG).show()
        }
    }
    var editing by remember { mutableStateOf<WatchItem?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Alerts") },
                actions = { IconButton(onClick = vm::checkNow, enabled = items.isNotEmpty()) { Icon(Icons.Rounded.Refresh, contentDescription = "Check now") } },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding(), bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.large) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Rug alarm & price alerts", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Checked about every 15 minutes, even when Wary is closed: liquidity pulled, liquidity drained, price moves, verdict turning worse.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(checked = enabled, onCheckedChange = vm::setEnabled)
                        }
                        if (!permissionGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            Spacer(Modifier.padding(top = 8.dp))
                            Button(onClick = { permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }, modifier = Modifier.fillMaxWidth()) {
                                Text("Allow notifications")
                            }
                        }
                        TextButton(onClick = sendTestAlert, modifier = Modifier.padding(top = 4.dp)) {
                            Icon(Icons.Rounded.NotificationAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Send test alert")
                        }
                    }
                }
            }
            if (items.isEmpty()) {
                item {
                    EmptyState(
                        Icons.Rounded.NotificationsActive,
                        "Nothing watched yet",
                        "Open any token and tap “Watch & alert”, or scan your wallet and let Wary watch the risky ones.",
                    )
                }
            } else {
                items(items, key = { it.mint }) { item ->
                    WatchRow(item, onOpen = { navigator.report(item.mint) }, onEdit = { editing = item })
                }
                item { CoinGeckoAttribution() }
            }
            if (alerts.isNotEmpty()) {
                item { Text("Recent alerts", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp)) }
                items(alerts.take(15), key = { "alert-${it.atEpochSec}-${it.mint}-${it.title.hashCode()}" }) { AlertRow(it) { navigator.report(it.mint) } }
            }
        }
    }

    editing?.let { item ->
        RulesSheet(
            item,
            onDismiss = { editing = null },
            onSave = { rules -> vm.updateRules(item.mint, rules); editing = null },
            onRemove = { vm.remove(item.mint); editing = null },
        )
    }
}

@Composable
private fun WatchRow(item: WatchItem, onOpen: () -> Unit, onEdit: () -> Unit) {
    val v = WaryThemeExt.verdict
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.medium) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TokenAvatar(item.imageUrl, item.symbol, size = 42.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        item.symbol ?: item.mint.take(6),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(8.dp))
                    VerdictPill(item.level.toLevel(), compact = true)
                }
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(Format.usdPrice(item.lastPriceUsd), style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        Format.percentSigned(item.lastChange24h) + " 24h",
                        style = MaterialTheme.typography.labelMedium,
                        color = if ((item.lastChange24h ?: 0.0) >= 0) v.gain else v.loss,
                    )
                }
                Text(
                    "Checked ${Format.ago(item.lastCheckedEpochSec?.let(Instant::ofEpochSecond))}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    rulesSummary(item),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onEdit) { Icon(Icons.Rounded.Tune, contentDescription = "Alert settings for ${item.symbol ?: "token"}") }
        }
    }
}

private fun rulesSummary(item: WatchItem): String = rulesSummary(item.rules, liquidityEventsTracked = item.topPool != null)

private fun rulesSummary(r: AlertRules, liquidityEventsTracked: Boolean): String = listOfNotNull(
    r.liquidityRemovalUsd?.takeIf { liquidityEventsTracked }?.let { "LP pull ≥ ${Format.usdCompact(it)}" },
    r.liquidityDropPercent?.let { "liq −${it.toInt()}%" },
    r.priceDownPercent?.let { "price −${it.toInt()}%" },
    r.priceUpPercent?.let { "price +${it.toInt()}%" },
    if (r.verdictWorsens) "verdict worse" else null,
).joinToString(" · ").ifEmpty { "No alerts set" }

@Composable
private fun AlertRow(event: AlertEvent, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp)) {
        Text(event.title, style = MaterialTheme.typography.bodyLarge)
        Text(event.body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(Format.ago(Instant.ofEpochSecond(event.atEpochSec)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun RulesSheet(item: WatchItem, onDismiss: () -> Unit, onSave: (AlertRules) -> Unit, onRemove: () -> Unit) {
    var rules by remember(item.mint) { mutableStateOf(item.rules) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Alerts for ${item.symbol ?: "token"}", style = MaterialTheme.typography.titleLarge)
            if (item.topPool != null) {
                Choice("Liquidity pulled from its pool", listOf(null, 500.0, 1_000.0, 5_000.0), rules.liquidityRemovalUsd, { it?.let { v -> "≥ ${Format.usdCompact(v)}" } ?: "Off" }) {
                    rules = rules.copy(liquidityRemovalUsd = it)
                }
            }
            Choice("Liquidity drops", listOf(null, 20.0, 30.0, 50.0), rules.liquidityDropPercent, { it?.let { v -> "−${v.toInt()}%" } ?: "Off" }) {
                rules = rules.copy(liquidityDropPercent = it)
            }
            Choice("Price falls", listOf(null, 10.0, 20.0, 30.0, 50.0), rules.priceDownPercent, { it?.let { v -> "−${v.toInt()}%" } ?: "Off" }) {
                rules = rules.copy(priceDownPercent = it)
            }
            Choice("Price rises", listOf(null, 25.0, 50.0, 100.0), rules.priceUpPercent, { it?.let { v -> "+${v.toInt()}%" } ?: "Off" }) {
                rules = rules.copy(priceUpPercent = it)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Verdict gets worse", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Switch(checked = rules.verdictWorsens, onCheckedChange = { rules = rules.copy(verdictWorsens = it) })
            }
            Text(
                "Price and liquidity alerts compare against the values when you started watching (or the last alert).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onRemove) {
                    Icon(Icons.Rounded.Delete, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Stop watching")
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Button(onClick = { onSave(rules) }) { Text("Save") }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choice(title: String, options: List<Double?>, selected: Double?, label: (Double?) -> String, onSelect: (Double?) -> Unit) {
    Column {
        Text(title, style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { option ->
                FilterChip(selected = option == selected, onClick = { onSelect(option) }, label = { Text(label(option)) })
            }
        }
    }
}
