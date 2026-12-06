package app.wary.data.cg

import java.time.Instant

enum class YesNo {
    YES, NO, UNKNOWN;

    companion object {
        fun parse(value: String?): YesNo = when (value?.trim()?.lowercase()) {
            "yes", "true" -> YES
            "no", "false" -> NO
            else -> UNKNOWN
        }
    }
}

data class TokenInfo(
    val address: String,
    val name: String?,
    val symbol: String?,
    val decimals: Int?,
    val imageUrl: String?,
    val coingeckoCoinId: String?,
    val gtScore: Double?,
    val gtVerified: Boolean?,
    val holdersCount: Long?,
    val holderDistribution: Map<String, Double>,
    val holdersUpdatedAt: Instant?,
    val mintAuthority: YesNo,
    val freezeAuthority: YesNo,
    val isHoneypot: YesNo,
    val developerHoldingPercent: Double?,
    val launchpad: Launchpad?,
    val gtCategoryIds: List<String> = emptyList(),
) {
    val top10Percent: Double? get() = holderDistribution["top_10"]
}

data class Launchpad(
    val graduationPercent: Double?,
    val completed: Boolean?,
    val completedAt: Instant?,
    val migratedPoolAddress: String?,
)

data class TokenMarket(
    val address: String,
    val name: String?,
    val symbol: String?,
    val decimals: Int?,
    val imageUrl: String?,
    val coingeckoCoinId: String?,
    val priceUsd: Double?,
    val fdvUsd: Double?,
    val marketCapUsd: Double?,
    val totalReserveUsd: Double?,
    val volume24hUsd: Double?,
    val totalSupply: Double?,
    val lastTradeAt: Instant?,
    val launchpad: Launchpad?,
    val topPools: List<Pool>,
) {
    // total_reserve_in_usd covers only this token's side of its pools (Coingecko's token-data notes); a pool's
    // reserve_in_usd counts both sides, which is what GeckoTerminal shows as liquidity.
    val poolLiquidityUsd: Double?
        get() = topPools.mapNotNull { it.reserveUsd }.takeIf { it.isNotEmpty() }?.sum()
}

data class TxnCounts(val buys: Int, val sells: Int, val buyers: Int?, val sellers: Int?)

data class Pool(
    val address: String,
    val name: String?,
    val dexId: String?,
    val createdAt: Instant?,
    val reserveUsd: Double?,
    val baseTokenAddress: String?,
    val quoteTokenAddress: String?,
    val baseTokenPriceUsd: Double?,
    val quoteTokenPriceUsd: Double?,
    val priceChange: Map<String, Double>,
    val transactions: Map<String, TxnCounts>,
    val volumeUsd: Map<String, Double>,
    val fdvUsd: Double?,
    val marketCapUsd: Double?,
    val lastTradeAt: Instant?,
    val baseTokenLiquidityUsd: Double? = null,
    val quoteTokenLiquidityUsd: Double? = null,
    val lockedLiquidityPercent: Double? = null,
    val buyVolumeUsd: Map<String, Double> = emptyMap(),
    val sellVolumeUsd: Map<String, Double> = emptyMap(),
) {
    fun exitLiquidityUsd(mint: String): Double? = when (mint) {
        baseTokenAddress -> quoteTokenLiquidityUsd
        quoteTokenAddress -> baseTokenLiquidityUsd
        else -> null
    }
}

data class ListedLookalike(
    val coinId: String,
    val name: String,
    val symbol: String,
    val marketCapRank: Int?,
    val solanaMint: String?,
)

data class TopHolders(val updatedAt: Instant?, val holders: List<Holder>)

data class Holder(
    val rank: Int,
    val address: String,
    val label: String?,
    val amount: Double?,
    val percent: Double?,
    val valueUsd: Double?,
)

enum class TradeKind { BUY, SELL }

data class Trade(
    val kind: TradeKind,
    val volumeUsd: Double,
    val timestamp: Instant,
    val txHash: String?,
    val trader: String?,
    val poolAddress: String?,
)

enum class LiquidityKind { ADD, REMOVE }

data class LiquidityEvent(
    val kind: LiquidityKind,
    val volumeUsd: Double?,
    val timestamp: Instant,
    val txHash: String?,
    val from: String?,
)

data class Candle(val time: Instant, val open: Double, val high: Double, val low: Double, val close: Double, val volume: Double)

data class WalletHolding(
    val mint: String,
    val tokenType: String?,
    val name: String?,
    val symbol: String?,
    val decimals: Int?,
    val coingeckoCoinId: String?,
    val balance: Double?,
    val priceUsd: Double?,
    val valueUsd: Double?,
    val change24hPercent: Double?,
    val totalReserveUsd: Double?,
)

data class WalletBalances(val totalValueUsd: Double?, val holdings: List<WalletHolding>, val updatedAt: Instant?)

data class SimplePrice(
    val priceUsd: Double?,
    val marketCapUsd: Double?,
    val volume24hUsd: Double?,
    val change24hPercent: Double?,
    val totalReserveUsd: Double?,
    val lastTradeAt: Instant?,
)

data class SearchHit(
    val tokenAddress: String,
    val poolAddress: String,
    val poolName: String?,
    val reserveUsd: Double?,
    val volume24hUsd: Double?,
    val createdAt: Instant?,
    val priceUsd: Double?,
)
