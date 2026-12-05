package app.wary.data

import app.wary.Fixtures
import app.wary.data.cg.CgParsers
import app.wary.data.cg.LiquidityKind
import app.wary.data.cg.TradeKind
import app.wary.data.cg.YesNo
import app.wary.data.net.AppJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CgParsersTest {
    @Test
    fun `token info - BONK`() {
        val info = CgParsers.tokenInfo(Fixtures.json("cg/bonk/info.json"))!!
        assertEquals("DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263", info.address)
        assertEquals("Bonk", info.symbol)
        assertEquals(5, info.decimals)
        assertEquals(YesNo.NO, info.mintAuthority)
        assertEquals(YesNo.NO, info.freezeAuthority)
        assertEquals("bonk", info.coingeckoCoinId)
        assertEquals(40.7519, info.top10Percent!!, 1e-6)
        assertTrue(info.holdersCount!! > 1_000_000)
        assertEquals(YesNo.UNKNOWN, info.isHoneypot)
        assertNotNull(info.gtScore)
    }

    @Test
    fun `token info - null authorities mean unknown, not revoked (PYUSD)`() {
        val info = CgParsers.tokenInfo(Fixtures.json("cg/pyusd/info.json"))!!
        assertEquals(YesNo.UNKNOWN, info.mintAuthority)
        assertEquals(YesNo.UNKNOWN, info.freezeAuthority)
    }

    @Test
    fun `token info - launchpad details and tokenized stock category`() {
        val chimp = CgParsers.tokenInfo(Fixtures.json("cg/chimp/info.json"))!!
        val launchpad = chimp.launchpad!!
        assertEquals(false, launchpad.completed)
        assertEquals(8.34, launchpad.graduationPercent!!, 1e-9)
        val tsla = CgParsers.tokenInfo(Fixtures.json("cg/tslax/info.json"))!!
        assertTrue("tokenized-stocks" in tsla.gtCategoryIds)
    }

    @Test
    fun `names lose hidden direction controls (EMERGENC hides its name behind U+202E)`() {
        val info = CgParsers.tokenInfo(Fixtures.json("cg/emergenc/info.json"))!!
        assertEquals("ycnegreme lanoitan", info.name)
    }

    @Test
    fun `graduation progress outside 0 to 100 is unknown`() {
        // Coingecko returned -126.09 for a pump.fun coin on 2026-12-05.
        val json = AppJson.parseToJsonElement(
            """{"data":{"id":"solana_x","attributes":{"address":"x","launchpad_details":{"graduation_percentage":-126.09,"completed":false}}}}""",
        )
        assertNull(CgParsers.tokenInfo(json)!!.launchpad!!.graduationPercent)
    }

    @Test
    fun `token market with top pools and per-side liquidity`() {
        val market = CgParsers.tokenMarket(Fixtures.json("cg/bonk/token_top_pools_composition.json"))!!
        assertEquals(3, market.topPools.size)
        assertTrue(market.priceUsd!! > 0)
        assertTrue(market.totalReserveUsd!! > 1_000_000)
        val pool = market.topPools.first()
        assertEquals("orca", pool.dexId)
        assertEquals("DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263", pool.baseTokenAddress)
        assertNotNull(pool.quoteTokenLiquidityUsd)
        assertEquals(pool.quoteTokenLiquidityUsd!!, pool.exitLiquidityUsd(market.address)!!, 1e-9)
        assertTrue(pool.transactions.getValue("h24").buyers!! > 0)
        assertNotNull(pool.createdAt)
    }

    @Test
    fun `pool trades and token trades`() {
        val trades = CgParsers.trades(Fixtures.json("cg/bonk/trades_top_pool.json"))
        assertEquals(300, trades.size)
        assertTrue(trades.any { it.kind == TradeKind.BUY } && trades.any { it.kind == TradeKind.SELL })
        val skr = CgParsers.trades(Fixtures.json("cg/skr/token_trades.json"))
        assertTrue(skr.isNotEmpty())
        assertTrue(skr.all { it.poolAddress != null })
    }

    @Test
    fun `ohlcv is returned oldest first`() {
        val candles = CgParsers.candles(Fixtures.json("cg/skr/token_ohlcv_hour.json"))
        assertEquals(8, candles.size)
        assertTrue(candles.zipWithNext().all { (a, b) -> a.time < b.time })
    }

    @Test
    fun `top holders`() {
        val holders = CgParsers.topHolders(Fixtures.json("cg/qrl/top_holders.json"))!!
        assertEquals(1, holders.holders.first().rank)
        assertEquals(87.8845, holders.holders.first().percent!!, 1e-6)
        assertNotNull(holders.updatedAt)
    }

    @Test
    fun `liquidity events`() {
        val events = CgParsers.liquidityEvents(Fixtures.json("cg/misc/liquidity_events.json"))
        assertTrue(events.isNotEmpty())
        assertTrue(events.all { it.kind == LiquidityKind.ADD || it.kind == LiquidityKind.REMOVE })
    }

    @Test
    fun `wallet balances`() {
        val wallet = CgParsers.walletBalances(Fixtures.json("cg/misc/wallet_balances.json"))!!
        assertTrue(wallet.totalValueUsd!! > 0)
        val usdc = wallet.holdings.first { it.mint == "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v" }
        assertEquals("spl", usdc.tokenType)
        assertEquals(971558.980682, usdc.balance!!, 1e-6)
        assertNotNull(usdc.totalReserveUsd)
        assertNotNull(wallet.updatedAt)
    }

    @Test
    fun `simple onchain prices keyed by mint`() {
        val prices = CgParsers.simplePrices(Fixtures.json("cg/misc/simple_price_skr_sol.json"))
        val skr = prices["SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3"]!!
        assertTrue(skr.priceUsd!! > 0)
        assertNotNull(skr.totalReserveUsd)
    }

    @Test
    fun `search pools resolve to base tokens`() {
        val hits = CgParsers.searchHits(Fixtures.json("cg/misc/search_pools_bonk.json"))
        assertTrue(hits.isNotEmpty())
        assertTrue(hits.any { it.tokenAddress == "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263" })
    }

    @Test
    fun `search coins by exact ticker`() {
        val coins = CgParsers.searchCoinsBySymbol(Fixtures.json("cg/misc/search_skr.json"), "skr")
        assertEquals("seeker", coins.first().first)
    }

    @Test
    fun `new pools list`() {
        val pools = CgParsers.pools(Fixtures.json("cg/misc/new_pools.json"))
        assertTrue(pools.size >= 10)
        assertTrue(pools.all { it.createdAt != null })
    }

    @Test
    fun `error bodies do not parse as tokens`() {
        assertNull(CgParsers.tokenInfo(Fixtures.json("cg/misc/not_found.json")))
        assertFalse(CgParsers.liquidityEvents(Fixtures.json("cg/misc/liquidity_events_unsupported_400.json")).isNotEmpty())
    }
}
