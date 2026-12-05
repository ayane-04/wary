package app.wary.data.cg

import app.wary.data.net.ApiException
import app.wary.data.net.Http
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

class CoinGeckoApi(
    private val http: Http,
    private val proxyBase: () -> String,
    private val appId: String = "",
) {
    private val network = "solana"

    suspend fun get(path: String, query: Map<String, Any?> = emptyMap()): JsonElement {
        val base = proxyBase().trim().trimEnd('/')
        val baseUrl = base.toHttpUrlOrNull()
            ?: throw ApiException(ApiException.Kind.NOT_CONFIGURED, message = "Proxy base URL is not configured")
        val url: HttpUrl = baseUrl.newBuilder()
            .addPathSegment("cg")
            .addPathSegments(path.trim('/'))
            .apply { query.forEach { (k, v) -> if (v != null) addQueryParameter(k, v.toString()) } }
            .build()
        return http.getJson(url.toString(), if (appId.isNotBlank()) mapOf(APP_HEADER to appId) else emptyMap())
    }

    suspend fun tokenInfo(mint: String): TokenInfo? =
        CgParsers.tokenInfo(get("onchain/networks/$network/tokens/$mint/info"))

    suspend fun tokenMarket(mint: String): TokenMarket? =
        CgParsers.tokenMarket(
            get("onchain/networks/$network/tokens/$mint", mapOf("include" to "top_pools", "include_composition" to true)),
        )

    suspend fun topHolders(mint: String, count: Int = 20): TopHolders? =
        CgParsers.topHolders(get("onchain/networks/$network/tokens/$mint/top_holders", mapOf("holders" to count)))

    suspend fun tokenTrades(mint: String, minUsd: Double? = null): List<Trade> =
        CgParsers.trades(
            get(
                "onchain/networks/$network/tokens/$mint/trades",
                mapOf("trading_period" to "1d", "trade_volume_in_usd_greater_than" to minUsd),
            ),
        )

    suspend fun tokenCandles(mint: String, timeframe: String, aggregate: Int = 1, limit: Int = 100): List<Candle> =
        CgParsers.candles(
            get(
                "onchain/networks/$network/tokens/$mint/ohlcv/$timeframe",
                mapOf("aggregate" to aggregate, "limit" to limit, "currency" to "usd"),
            ),
        )

    suspend fun pool(poolAddress: String): Pool? =
        CgParsers.poolFromResponse(get("onchain/networks/$network/pools/$poolAddress", mapOf("include_volume_breakdown" to true)))

    suspend fun liquidityEvents(poolAddress: String, kind: String? = null, perPage: Int = 20): List<LiquidityEvent> =
        CgParsers.liquidityEvents(
            get(
                "onchain/networks/$network/pools/$poolAddress/liquidity_events",
                mapOf("kind" to kind, "per_page" to perPage),
            ),
        )

    suspend fun simplePrices(mints: List<String>): Map<String, SimplePrice> {
        if (mints.isEmpty()) return emptyMap()
        return mints.distinct().chunked(MULTI_LIMIT).fold(emptyMap()) { acc, chunk ->
            acc + CgParsers.simplePrices(
                get(
                    "onchain/simple/networks/$network/token_price/${chunk.joinToString(",")}",
                    mapOf(
                        "include_market_cap" to true,
                        "include_24hr_vol" to true,
                        "include_24hr_price_change" to true,
                        "include_total_reserve_in_usd" to true,
                    ),
                ),
            )
        }
    }

    suspend fun walletBalances(owner: String): WalletBalances? =
        CgParsers.walletBalances(
            get(
                "onchain/wallets/$owner/balances",
                mapOf("networks" to network, "per_page" to 100, "sort" to "value_usd_desc"),
            ),
        )

    suspend fun newPools(): List<Pool> =
        CgParsers.pools(get("onchain/networks/$network/new_pools", mapOf("page" to 1)))

    suspend fun listedCoinsWithSymbol(symbol: String): List<Triple<String, String, Int?>> =
        CgParsers.searchCoinsBySymbol(get("search", mapOf("query" to symbol)), symbol)

    suspend fun searchPools(query: String): List<SearchHit> =
        CgParsers.searchHits(get("onchain/search/pools", mapOf("query" to query, "network" to network)))

    suspend fun solanaAddressOfCoin(coinId: String): String? =
        CgParsers.solanaAddressOfCoin(
            get(
                "coins/$coinId",
                mapOf(
                    "localization" to false, "tickers" to false, "market_data" to false,
                    "community_data" to false, "developer_data" to false, "sparkline" to false,
                ),
            ),
        )

    companion object {
        const val MULTI_LIMIT = 30

        const val APP_HEADER = "X-Longtail-App"

        val LIQUIDITY_EVENT_DEXES = setOf("pumpswap", "meteora-damm-v2")
    }
}
