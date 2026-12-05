package app.wary.risk

import app.wary.data.cg.Candle
import app.wary.data.cg.Launchpad
import app.wary.data.cg.LiquidityEvent
import app.wary.data.cg.ListedLookalike
import app.wary.data.cg.Pool
import app.wary.data.cg.TokenInfo
import app.wary.data.cg.TokenMarket
import app.wary.data.cg.TopHolders
import app.wary.data.cg.Trade
import app.wary.solana.MintAccount
import java.time.Instant

data class TokenSnapshot(
    val mint: String,
    val fetchedAt: Instant,
    val info: TokenInfo? = null,
    val market: TokenMarket? = null,
    val topHolders: TopHolders? = null,
    val trades: List<Trade>? = null,
    val liquidityEvents: List<LiquidityEvent>? = null,
    val liquidityEventsPool: String? = null,
    val candles: List<Candle>? = null,
    val mintAccount: MintAccount? = null,
    val mainPoolDetail: Pool? = null,
    val lookalike: ListedLookalike? = null,
    val failures: Map<String, String> = emptyMap(),
    val retryAfterSeconds: Long? = null,
) {
    // Set when a part failed for a reason that may pass (rate limit, timeout, offline). Such a snapshot can
    // misjudge a token: without token info, a tokenized stock's issuer controls read as red flags.
    val incomplete: Boolean get() = retryAfterSeconds != null

    val launchpad: Launchpad? get() = info?.launchpad ?: market?.launchpad

    // Coingecko sends launchpad_details with completed=false and no progress for some tokens that never had a
    // curve (NVDAx on 2026-12-05), so a curve also needs reported progress or a pool on a launchpad.
    val onLaunchpadCurve: Boolean
        get() {
            val lp = launchpad ?: return false
            return lp.completed == false &&
                (lp.graduationPercent != null || market?.topPools.orEmpty().any { it.dexId in LAUNCHPAD_DEXES })
        }

    val symbol: String? get() = info?.symbol ?: market?.symbol
    val name: String? get() = info?.name ?: market?.name
    val imageUrl: String? get() = info?.imageUrl ?: market?.imageUrl
    val priceUsd: Double? get() = market?.priceUsd

    // By volume, not reserve: new pools can report implausible reserves (a 2-hour-old USDC pool showed $2.56B).
    val topPool get() = market?.topPools?.maxWithOrNull(
        compareBy<Pool>({ it.volumeUsd["h24"] ?: 0.0 }, { it.reserveUsd ?: 0.0 }),
    )
}

enum class CheckStatus { FAIL, WARN, PASS, INFO, UNKNOWN }

data class Evidence(
    val label: String,
    val value: String,
    val source: String,
    val endpoint: String,
    val field: String,
    val asOf: Instant?,
)

data class CheckResult(
    val id: String,
    val title: String,
    val status: CheckStatus,
    val summary: String,
    val evidence: List<Evidence> = emptyList(),
    val explainer: String? = null,
)

enum class VerdictLevel { DANGER, CAUTION, CLEAR, UNKNOWN }

data class Verdict(
    val level: VerdictLevel,
    val title: String,
    val headline: String,
    val reasons: List<String>,
    val checks: List<CheckResult>,
) {
    val failCount: Int get() = checks.count { it.status == CheckStatus.FAIL }
    val warnCount: Int get() = checks.count { it.status == CheckStatus.WARN }
}

private val LAUNCHPAD_DEXES = setOf(
    "pump-fun", "raydium-launchlab", "letsbonk-fun", "meteora-dbc", "moonshot", "moonit", "boop-fun", "bags-fm", "heaven",
)
