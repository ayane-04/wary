package app.wary.data.store

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.wary.data.net.AppJson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "wary")

@Serializable
enum class StoredLevel { DANGER, CAUTION, CLEAR, UNKNOWN }

@Serializable
data class AlertRules(
    val priceUpPercent: Double? = null,
    val priceDownPercent: Double? = 20.0,
    val liquidityDropPercent: Double? = 30.0,
    val liquidityRemovalUsd: Double? = 1_000.0,
    val verdictWorsens: Boolean = true,
)

@Serializable
data class WatchItem(
    val mint: String,
    val symbol: String? = null,
    val name: String? = null,
    val imageUrl: String? = null,
    val addedAtEpochSec: Long,
    val refPriceUsd: Double? = null,
    val refLiquidityUsd: Double? = null,
    val rules: AlertRules = AlertRules(),
    val level: StoredLevel = StoredLevel.UNKNOWN,
    val lastPriceUsd: Double? = null,
    val lastLiquidityUsd: Double? = null,
    val lastChange24h: Double? = null,
    val lastCheckedEpochSec: Long? = null,
    val lastVerdictEpochSec: Long? = null,
    val topPool: String? = null,
    val lastRemovalSeenEpochSec: Long? = null,
    val fromWallet: Boolean = false,
)

@Serializable
data class RecentCheck(
    val mint: String,
    val symbol: String? = null,
    val name: String? = null,
    val imageUrl: String? = null,
    val level: StoredLevel = StoredLevel.UNKNOWN,
    val headline: String? = null,
    val checkedAtEpochSec: Long,
)

@Serializable
data class AlertEvent(
    val mint: String,
    val symbol: String? = null,
    val title: String,
    val body: String,
    val atEpochSec: Long,
)

@Serializable
data class SeekerStatus(
    val wallet: String,
    val sgtMints: List<String> = emptyList(),
    val checkedAtEpochSec: Long,
)

class WaryStore(private val context: Context) {
    private object Keys {
        val watchlist = stringPreferencesKey("watchlist_v1")
        val recents = stringPreferencesKey("recents_v1")
        val alertLog = stringPreferencesKey("alert_log_v1")
        val seeker = stringPreferencesKey("seeker_v1")
        val proxyOverride = stringPreferencesKey("proxy_override")
        val alertsEnabled = booleanPreferencesKey("alerts_enabled")
        val signedInWallet = stringPreferencesKey("signed_in_wallet")
    }

    private val watchSerializer = ListSerializer(WatchItem.serializer())
    private val recentSerializer = ListSerializer(RecentCheck.serializer())
    private val alertSerializer = ListSerializer(AlertEvent.serializer())

    val watchlist: Flow<List<WatchItem>> = context.dataStore.data.map { decodeList(it[Keys.watchlist], watchSerializer) }
    val recents: Flow<List<RecentCheck>> = context.dataStore.data.map { decodeList(it[Keys.recents], recentSerializer) }
    val alertLog: Flow<List<AlertEvent>> = context.dataStore.data.map { decodeList(it[Keys.alertLog], alertSerializer) }
    val seekerStatus: Flow<SeekerStatus?> = context.dataStore.data.map { prefs ->
        prefs[Keys.seeker]?.let { runCatching { AppJson.decodeFromString(SeekerStatus.serializer(), it) }.getOrNull() }
    }
    val proxyOverride: Flow<String?> = context.dataStore.data.map { it[Keys.proxyOverride]?.takeIf(String::isNotBlank) }
    val alertsEnabled: Flow<Boolean> = context.dataStore.data.map { it[Keys.alertsEnabled] ?: true }

    val signedInWallet: Flow<String?> = context.dataStore.data.map { it[Keys.signedInWallet] }

    suspend fun watchlistNow(): List<WatchItem> = watchlist.first()

    suspend fun updateWatchlist(transform: (List<WatchItem>) -> List<WatchItem>) {
        context.dataStore.edit { prefs ->
            val current = decodeList(prefs[Keys.watchlist], watchSerializer)
            prefs[Keys.watchlist] = AppJson.encodeToString(watchSerializer, transform(current).take(MAX_WATCH))
        }
    }

    suspend fun upsertWatch(item: WatchItem) = updateWatchlist { list ->
        val existing = list.indexOfFirst { it.mint == item.mint }
        if (existing >= 0) list.toMutableList().also { it[existing] = item } else listOf(item) + list
    }

    suspend fun removeWatch(mint: String) = updateWatchlist { list -> list.filterNot { it.mint == mint } }

    suspend fun addRecent(check: RecentCheck) {
        context.dataStore.edit { prefs ->
            val current = decodeList(prefs[Keys.recents], recentSerializer).filterNot { it.mint == check.mint }
            prefs[Keys.recents] = AppJson.encodeToString(recentSerializer, (listOf(check) + current).take(MAX_RECENTS))
        }
    }

    suspend fun logAlert(event: AlertEvent) {
        context.dataStore.edit { prefs ->
            val current = decodeList(prefs[Keys.alertLog], alertSerializer)
            prefs[Keys.alertLog] = AppJson.encodeToString(alertSerializer, (listOf(event) + current).take(MAX_ALERTS))
        }
    }

    suspend fun setSeekerStatus(status: SeekerStatus?) {
        context.dataStore.edit { prefs ->
            if (status == null) prefs.remove(Keys.seeker)
            else prefs[Keys.seeker] = AppJson.encodeToString(SeekerStatus.serializer(), status)
        }
    }

    suspend fun setProxyOverride(url: String?) {
        context.dataStore.edit { prefs ->
            if (url.isNullOrBlank()) prefs.remove(Keys.proxyOverride) else prefs[Keys.proxyOverride] = url.trim()
        }
    }

    suspend fun setAlertsEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.alertsEnabled] = enabled }
    }

    suspend fun setSignedInWallet(address: String?) {
        context.dataStore.edit { prefs ->
            if (address == null) prefs.remove(Keys.signedInWallet) else prefs[Keys.signedInWallet] = address
        }
    }

    private fun <T> decodeList(raw: String?, serializer: KSerializer<List<T>>): List<T> =
        raw?.let { runCatching { AppJson.decodeFromString(serializer, it) }.getOrNull() }.orEmpty()

    companion object {
        const val MAX_WATCH = 50
        const val MAX_RECENTS = 20
        const val MAX_ALERTS = 50
    }
}
