package app.wary.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.wary.container
import app.wary.core.Format
import app.wary.data.cg.LiquidityKind
import app.wary.data.net.ApiException
import app.wary.data.store.AlertEvent
import app.wary.data.store.StoredLevel
import app.wary.data.store.WatchItem
import app.wary.risk.VerdictLevel
import app.wary.widget.WatchWidget
import kotlinx.coroutines.flow.first
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit

class AlertWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = applicationContext.container
        if (!c.store.alertsEnabled.first()) return Result.success()
        val items = c.store.watchlistNow()
        if (items.isEmpty()) {
            WatchWidget.refresh(applicationContext)
            return Result.success()
        }
        // Each alert re-arms its reference value, so one move is reported once.
        val now = Instant.now()
        val prices = try {
            c.coinGecko.simplePrices(items.map { it.mint })
        } catch (e: ApiException) {
            return if (e.kind == ApiException.Kind.RATE_LIMITED || e.kind == ApiException.Kind.OFFLINE) Result.retry() else Result.success()
        }

        val updated = items.map { item ->
            var next = item
            val price = prices[item.mint]
            val currentPrice = price?.priceUsd
            val currentLiquidity = price?.totalReserveUsd
            val label = item.symbol ?: item.name ?: "Token"

            val ref = item.refPriceUsd
            if (currentPrice != null && ref != null && ref > 0) {
                val change = (currentPrice / ref - 1) * 100
                item.rules.priceDownPercent?.let { limit ->
                    if (change <= -limit) {
                        alert(item, "$label fell ${Format.percent(-change, 0)}", "${Format.usdPrice(ref)} → ${Format.usdPrice(currentPrice)} since your alert was set.", danger = change <= -50)
                        next = next.copy(refPriceUsd = currentPrice)
                    }
                }
                item.rules.priceUpPercent?.let { limit ->
                    if (change >= limit) {
                        alert(item, "$label rose ${Format.percent(change, 0)}", "${Format.usdPrice(ref)} → ${Format.usdPrice(currentPrice)} since your alert was set.", danger = false)
                        next = next.copy(refPriceUsd = currentPrice)
                    }
                }
            }

            val refLiq = item.refLiquidityUsd
            if (currentLiquidity != null && refLiq != null && refLiq > 0) {
                val drop = (1 - currentLiquidity / refLiq) * 100
                item.rules.liquidityDropPercent?.let { limit ->
                    if (drop >= limit) {
                        alert(item, "Liquidity drained from $label", "Total liquidity fell ${Format.percent(drop, 0)}: ${Format.usdCompact(refLiq)} → ${Format.usdCompact(currentLiquidity)}. Selling may get much harder.", danger = true)
                        next = next.copy(refLiquidityUsd = currentLiquidity)
                    }
                }
            }

            next.copy(
                lastPriceUsd = currentPrice ?: item.lastPriceUsd,
                lastLiquidityUsd = currentLiquidity ?: item.lastLiquidityUsd,
                lastChange24h = price?.change24hPercent ?: item.lastChange24h,
                lastCheckedEpochSec = now.epochSecond,
                refPriceUsd = next.refPriceUsd ?: currentPrice,
                refLiquidityUsd = next.refLiquidityUsd ?: currentLiquidity,
            )
        }.toMutableList()

        updated.withIndex().filter { it.value.topPool != null && it.value.rules.liquidityRemovalUsd != null }
            .take(MAX_POOL_CHECKS)
            .forEach { (index, item) ->
                val events = runCatching { c.coinGecko.liquidityEvents(item.topPool!!, kind = "remove", perPage = 10) }.getOrNull()
                    ?: return@forEach
                val seen = item.lastRemovalSeenEpochSec ?: item.addedAtEpochSec
                val fresh = events.filter {
                    it.kind == LiquidityKind.REMOVE && it.timestamp.epochSecond > seen &&
                        (it.volumeUsd ?: 0.0) >= (item.rules.liquidityRemovalUsd ?: Double.MAX_VALUE)
                }
                if (fresh.isNotEmpty()) {
                    val total = fresh.sumOf { it.volumeUsd ?: 0.0 }
                    val label = item.symbol ?: "Token"
                    alert(item, "Liquidity pulled from $label", "${Format.usdCompact(total)} removed from its main pool ${Format.ago(fresh.maxOf { it.timestamp })}. This is how rug pulls start.", danger = true)
                }
                val newest = events.maxOfOrNull { it.timestamp.epochSecond }
                if (newest != null) updated[index] = item.copy(lastRemovalSeenEpochSec = maxOf(newest, seen))
            }

        updated.withIndex()
            .filter { it.value.rules.verdictWorsens }
            .filter { it.value.verdictRefreshDue(now) }
            .take(MAX_VERDICT_REFRESH)
            .forEach { (index, item) ->
                val report = runCatching { c.tokens.report(item.mint, forceRefresh = true) }.getOrNull() ?: return@forEach
                if (report.snapshot.incomplete) return@forEach
                val newLevel = report.verdict.level.toStored()
                if (newLevel.rank() > item.level.rank() && item.level != StoredLevel.UNKNOWN) {
                    alert(item, "${item.symbol ?: "Token"} is now ${report.verdict.title.lowercase()}", report.verdict.reasons.firstOrNull() ?: report.verdict.headline, danger = newLevel == StoredLevel.DANGER)
                }
                updated[index] = updated[index].copy(
                    level = newLevel,
                    topPool = report.snapshot.liquidityEventsPool ?: item.topPool,
                    lastVerdictEpochSec = now.epochSecond,
                )
            }

        c.store.updateWatchlist { current ->
            current.map { existing -> updated.firstOrNull { it.mint == existing.mint } ?: existing }
        }
        WatchWidget.refresh(applicationContext)
        return Result.success()
    }

    private suspend fun alert(item: WatchItem, title: String, body: String, danger: Boolean) {
        val c = applicationContext.container
        c.store.logAlert(AlertEvent(item.mint, item.symbol, title, body, Instant.now().epochSecond))
        Notifications.post(applicationContext, notificationId(item.mint, title), item.mint, title, body, danger)
    }

    private fun notificationId(mint: String, title: String): Int = (mint.hashCode() * 31 + title.take(12).hashCode()) and 0x7FFFFFF0

    companion object {
        const val UNIQUE_PERIODIC = "wary-alerts"
        const val UNIQUE_NOW = "wary-alerts-now"
        private const val MAX_POOL_CHECKS = 10
        private const val MAX_VERDICT_REFRESH = 3
    }
}

internal val VERDICT_REFRESH: Duration = Duration.ofHours(6)

internal fun WatchItem.verdictRefreshDue(now: Instant): Boolean =
    Duration.between(Instant.ofEpochSecond(lastVerdictEpochSec ?: 0L), now) > VERDICT_REFRESH

fun VerdictLevel.toStored(): StoredLevel = when (this) {
    VerdictLevel.DANGER -> StoredLevel.DANGER
    VerdictLevel.CAUTION -> StoredLevel.CAUTION
    VerdictLevel.CLEAR -> StoredLevel.CLEAR
    VerdictLevel.UNKNOWN -> StoredLevel.UNKNOWN
}

fun StoredLevel.toLevel(): VerdictLevel = when (this) {
    StoredLevel.DANGER -> VerdictLevel.DANGER
    StoredLevel.CAUTION -> VerdictLevel.CAUTION
    StoredLevel.CLEAR -> VerdictLevel.CLEAR
    StoredLevel.UNKNOWN -> VerdictLevel.UNKNOWN
}

private fun StoredLevel.rank(): Int = when (this) {
    StoredLevel.UNKNOWN -> 0
    StoredLevel.CLEAR -> 1
    StoredLevel.CAUTION -> 2
    StoredLevel.DANGER -> 3
}

object AlertScheduler {
    private val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun ensureScheduled(context: Context) {
        val request = PeriodicWorkRequestBuilder<AlertWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(AlertWorker.UNIQUE_PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun runNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<AlertWorker>().setConstraints(constraints).build()
        WorkManager.getInstance(context).enqueueUniqueWork(AlertWorker.UNIQUE_NOW, ExistingWorkPolicy.REPLACE, request)
    }
}
