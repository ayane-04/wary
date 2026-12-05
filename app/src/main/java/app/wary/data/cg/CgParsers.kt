package app.wary.data.cg

import app.wary.data.net.arr
import app.wary.data.net.asArray
import app.wary.data.net.asObject
import app.wary.data.net.bool
import app.wary.data.net.dbl
import app.wary.data.net.instant
import app.wary.data.net.int
import app.wary.data.net.label
import app.wary.data.net.lng
import app.wary.data.net.obj
import app.wary.data.net.objects
import app.wary.data.net.str
import app.wary.data.net.strings
import app.wary.data.net.toDoubleOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant

object CgParsers {
    fun stripNetwork(id: String?): String? = id?.substringAfter('_', id)

    fun tokenInfo(root: JsonElement): TokenInfo? {
        val data = root.asObject().obj("data") ?: return null
        val a = data.obj("attributes") ?: return null
        val address = a.str("address") ?: stripNetwork(data.str("id")) ?: return null
        val holders = a.obj("holders")
        val distribution = holders.obj("distribution_percentage")?.mapNotNull { (k, v) ->
            v.toDoubleOrNull()?.let { k to it }
        }?.toMap().orEmpty()
        val honeypot = (a["is_honeypot"] as? JsonPrimitive)?.content
        return TokenInfo(
            address = address,
            name = a.label("name"),
            symbol = a.label("symbol"),
            decimals = a.int("decimals"),
            imageUrl = a.str("image_url")?.takeUnless { it == "missing.png" },
            coingeckoCoinId = a.str("coingecko_coin_id"),
            gtScore = a.dbl("gt_score"),
            gtVerified = a.bool("gt_verified"),
            holdersCount = holders.lng("count"),
            holderDistribution = distribution,
            holdersUpdatedAt = holders.instant("last_updated"),
            mintAuthority = YesNo.parse(a.str("mint_authority")),
            freezeAuthority = YesNo.parse(a.str("freeze_authority")),
            isHoneypot = YesNo.parse(honeypot),
            developerHoldingPercent = a.dbl("developer_holding_percentage"),
            launchpad = launchpad(a.obj("launchpad_details")),
            gtCategoryIds = a.arr("gt_category_ids").strings(),
        )
    }

    private fun launchpad(o: JsonObject?): Launchpad? {
        if (o == null) return null
        return Launchpad(
            graduationPercent = o.dbl("graduation_percentage")?.takeIf { it in 0.0..100.0 },
            completed = o.bool("completed"),
            completedAt = o.instant("completed_at"),
            migratedPoolAddress = o.str("migrated_destination_pool_address"),
        )
    }

    fun tokenMarket(root: JsonElement): TokenMarket? {
        val obj = root.asObject() ?: return null
        val data = obj.obj("data") ?: return null
        return tokenMarketFrom(data, poolsById(obj))
    }

    private fun poolsById(root: JsonObject): Map<String, Pool> =
        root.arr("included").objects()
            .filter { it.str("type") == "pool" }
            .mapNotNull { inc -> pool(inc)?.let { (inc.str("id") ?: it.address) to it } }
            .toMap()

    private fun tokenMarketFrom(data: JsonObject, poolsById: Map<String, Pool>): TokenMarket? {
        val a = data.obj("attributes") ?: return null
        val address = a.str("address") ?: stripNetwork(data.str("id")) ?: return null
        val poolRefs = data.obj("relationships").obj("top_pools").arr("data").objects().mapNotNull { it.str("id") }
        return TokenMarket(
            address = address,
            name = a.label("name"),
            symbol = a.label("symbol"),
            decimals = a.int("decimals"),
            imageUrl = a.str("image_url")?.takeUnless { it == "missing.png" },
            coingeckoCoinId = a.str("coingecko_coin_id"),
            priceUsd = a.dbl("price_usd"),
            fdvUsd = a.dbl("fdv_usd"),
            marketCapUsd = a.dbl("market_cap_usd"),
            totalReserveUsd = a.dbl("total_reserve_in_usd"),
            volume24hUsd = a.obj("volume_usd").dbl("h24"),
            totalSupply = a.dbl("normalized_total_supply") ?: a.dbl("total_supply"),
            lastTradeAt = a.instant("last_trade_timestamp"),
            launchpad = launchpad(a.obj("launchpad_details")),
            topPools = poolRefs.mapNotNull { poolsById[it] },
        )
    }

    fun pool(resource: JsonObject): Pool? {
        val a = resource.obj("attributes") ?: return null
        val address = a.str("address") ?: stripNetwork(resource.str("id")) ?: return null
        val rel = resource.obj("relationships")
        val txns = a.obj("transactions")?.mapNotNull { (window, v) ->
            val o = v.asObject() ?: return@mapNotNull null
            window to TxnCounts(
                buys = o.int("buys") ?: 0,
                sells = o.int("sells") ?: 0,
                buyers = o.int("buyers"),
                sellers = o.int("sellers"),
            )
        }?.toMap().orEmpty()
        return Pool(
            address = address,
            name = a.label("name"),
            dexId = rel.obj("dex").obj("data").str("id"),
            createdAt = a.instant("pool_created_at"),
            reserveUsd = a.dbl("reserve_in_usd"),
            baseTokenAddress = stripNetwork(rel.obj("base_token").obj("data").str("id")),
            quoteTokenAddress = stripNetwork(rel.obj("quote_token").obj("data").str("id")),
            baseTokenPriceUsd = a.dbl("base_token_price_usd"),
            quoteTokenPriceUsd = a.dbl("quote_token_price_usd"),
            priceChange = numberMap(a.obj("price_change_percentage")),
            transactions = txns,
            volumeUsd = numberMap(a.obj("volume_usd")),
            fdvUsd = a.dbl("fdv_usd"),
            marketCapUsd = a.dbl("market_cap_usd"),
            lastTradeAt = a.instant("last_trade_timestamp"),
            baseTokenLiquidityUsd = a.dbl("base_token_liquidity_usd"),
            quoteTokenLiquidityUsd = a.dbl("quote_token_liquidity_usd"),
            lockedLiquidityPercent = a.dbl("locked_liquidity_percentage"),
            buyVolumeUsd = numberMap(a.obj("buy_volume_usd")),
            sellVolumeUsd = numberMap(a.obj("sell_volume_usd")),
        )
    }

    fun searchCoinsBySymbol(root: JsonElement, symbol: String): List<Triple<String, String, Int?>> =
        root.asObject().arr("coins").objects()
            .filter { it.label("symbol")?.equals(symbol, ignoreCase = true) == true }
            .mapNotNull { c ->
                val id = c.str("id") ?: return@mapNotNull null
                Triple(id, c.label("name") ?: id, c.int("market_cap_rank"))
            }
            .sortedBy { it.third ?: Int.MAX_VALUE }

    fun poolFromResponse(root: JsonElement): Pool? = root.asObject().obj("data")?.let { pool(it) }

    fun pools(root: JsonElement): List<Pool> = root.asObject().arr("data").objects().mapNotNull { pool(it) }

    private fun numberMap(o: JsonObject?): Map<String, Double> =
        o?.mapNotNull { (k, v) -> v.toDoubleOrNull()?.let { k to it } }?.toMap().orEmpty()

    fun topHolders(root: JsonElement): TopHolders? {
        val a = root.asObject().obj("data").obj("attributes") ?: return null
        val holders = a.arr("holders").objects().mapIndexedNotNull { index, h ->
            val address = h.str("address") ?: return@mapIndexedNotNull null
            Holder(
                rank = h.int("rank") ?: (index + 1),
                address = address,
                label = h.str("label"),
                amount = h.dbl("amount"),
                percent = h.dbl("percentage"),
                valueUsd = h.dbl("value"),
            )
        }
        return TopHolders(a.instant("last_updated_at"), holders)
    }

    fun trades(root: JsonElement): List<Trade> =
        root.asObject().arr("data").objects().mapNotNull { item ->
            val a = item.obj("attributes") ?: return@mapNotNull null
            val kind = when (a.str("kind")?.lowercase()) {
                "buy" -> TradeKind.BUY
                "sell" -> TradeKind.SELL
                else -> return@mapNotNull null
            }
            if (a.bool("is_anomalous") == true) return@mapNotNull null
            Trade(
                kind = kind,
                volumeUsd = a.dbl("volume_in_usd") ?: return@mapNotNull null,
                timestamp = a.instant("block_timestamp") ?: return@mapNotNull null,
                txHash = a.str("tx_hash"),
                trader = a.str("tx_from_address"),
                poolAddress = a.str("pool_address"),
            )
        }

    fun liquidityEvents(root: JsonElement): List<LiquidityEvent> =
        root.asObject().arr("data").objects().mapNotNull { item ->
            val a = item.obj("attributes") ?: return@mapNotNull null
            val kind = when (a.str("kind")?.lowercase()) {
                "add" -> LiquidityKind.ADD
                "remove" -> LiquidityKind.REMOVE
                else -> return@mapNotNull null
            }
            LiquidityEvent(
                kind = kind,
                volumeUsd = a.dbl("volume_in_usd"),
                timestamp = a.instant("block_timestamp") ?: return@mapNotNull null,
                txHash = a.str("tx_hash"),
                from = a.str("tx_from_address"),
            )
        }

    fun candles(root: JsonElement): List<Candle> =
        root.asObject().obj("data").obj("attributes").arr("ohlcv_list")
            ?.mapNotNull { row ->
                val r = row.asArray() ?: return@mapNotNull null
                if (r.size < 6) return@mapNotNull null
                val t = r[0].toDoubleOrNull()?.toLong() ?: return@mapNotNull null
                Candle(
                    time = Instant.ofEpochSecond(t),
                    open = r[1].toDoubleOrNull() ?: return@mapNotNull null,
                    high = r[2].toDoubleOrNull() ?: return@mapNotNull null,
                    low = r[3].toDoubleOrNull() ?: return@mapNotNull null,
                    close = r[4].toDoubleOrNull() ?: return@mapNotNull null,
                    volume = r[5].toDoubleOrNull() ?: 0.0,
                )
            }
            ?.sortedBy { it.time }
            .orEmpty()

    fun walletBalances(root: JsonElement): WalletBalances? {
        val a = root.asObject().obj("data").obj("attributes") ?: return null
        val holdings = a.arr("balances").objects().mapNotNull { b ->
            val mint = b.str("address") ?: return@mapNotNull null
            WalletHolding(
                mint = mint,
                tokenType = b.str("token_type"),
                name = b.label("name"),
                symbol = b.label("symbol"),
                decimals = b.int("decimals"),
                coingeckoCoinId = b.str("coingecko_coin_id"),
                balance = b.dbl("balance"),
                priceUsd = b.dbl("price_usd"),
                valueUsd = b.dbl("value_usd"),
                change24hPercent = b.dbl("h24_price_change_percentage"),
                totalReserveUsd = b.dbl("total_reserve_in_usd"),
            )
        }
        val updated = a.arr("networks").objects().firstOrNull { it.str("network") == "solana" }.instant("last_updated_at")
        return WalletBalances(a.dbl("total_value_usd"), holdings, updated)
    }

    fun simplePrices(root: JsonElement): Map<String, SimplePrice> {
        val a = root.asObject().obj("data").obj("attributes") ?: return emptyMap()
        val prices = a.obj("token_prices") ?: return emptyMap()
        val mcap = a.obj("market_cap_usd")
        val vol = a.obj("h24_volume_usd")
        val change = a.obj("h24_price_change_percentage")
        val reserve = a.obj("total_reserve_in_usd")
        val lastTrade = a.obj("last_trade_timestamp")
        return prices.keys.associateWith { key ->
            SimplePrice(
                priceUsd = prices.dbl(key),
                marketCapUsd = mcap.dbl(key),
                volume24hUsd = vol.dbl(key),
                change24hPercent = change.dbl(key),
                totalReserveUsd = reserve.dbl(key),
                lastTradeAt = lastTrade.instant(key),
            )
        }
    }

    fun searchHits(root: JsonElement): List<SearchHit> =
        root.asObject().arr("data").objects().mapNotNull { resource ->
            val p = pool(resource) ?: return@mapNotNull null
            val token = p.baseTokenAddress ?: return@mapNotNull null
            SearchHit(
                tokenAddress = token,
                poolAddress = p.address,
                poolName = p.name,
                reserveUsd = p.reserveUsd,
                volume24hUsd = p.volumeUsd["h24"],
                createdAt = p.createdAt,
                priceUsd = p.baseTokenPriceUsd,
            )
        }

    fun solanaAddressOfCoin(root: JsonElement): String? =
        root.asObject().obj("platforms").str("solana")
            ?: root.asObject().obj("detail_platforms").obj("solana").str("contract_address")
}
