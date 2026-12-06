package app.wary.risk

import app.wary.Fixtures
import app.wary.Fixtures.CAPTURED_AT
import app.wary.data.cg.CgParsers
import app.wary.data.cg.ListedLookalike
import app.wary.data.cg.TokenMarket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RiskEngineTest {
    private val engine = RiskEngine()

    private fun snapshot(
        dir: String,
        mint: String,
        market: String? = "token_top_pools.json",
        trades: String? = "trades_top_pool.json",
        candles: String? = null,
        rpc: String? = null,
        holders: String? = null,
        poolDetail: String? = null,
    ) = TokenSnapshot(
        mint = mint,
        fetchedAt = CAPTURED_AT,
        info = CgParsers.tokenInfo(Fixtures.json("cg/$dir/info.json")),
        market = market?.let { CgParsers.tokenMarket(Fixtures.json("cg/$dir/$it")) },
        topHolders = holders?.let { CgParsers.topHolders(Fixtures.json("cg/$dir/$it")) },
        trades = trades?.let { CgParsers.trades(Fixtures.json("cg/$dir/$it")) },
        candles = candles?.let { CgParsers.candles(Fixtures.json("cg/$dir/$it")) },
        mintAccount = rpc?.let { Fixtures.mint("rpc/$it") },
        mainPoolDetail = poolDetail?.let { CgParsers.poolFromResponse(Fixtures.json("cg/$dir/$it")) },
    )

    private fun Verdict.status(id: String) = checks.firstOrNull { it.id == id }?.status

    @Test
    fun `BONK - established memecoin, nothing to flag`() {
        val v = engine.evaluate(
            snapshot("bonk", BONK, market = "token_top_pools_composition.json", candles = "ohlcv_day_top_pool.json", rpc = "mint_bonk.json"),
            CAPTURED_AT,
        )
        assertEquals(VerdictLevel.CLEAR, v.level)
        assertEquals(CheckStatus.PASS, v.status("mint-authority"))
        assertEquals(CheckStatus.PASS, v.status("freeze-authority"))
        assertEquals(CheckStatus.PASS, v.status("token-extensions"))
        val exit = v.checks.first { it.id == "exit-liquidity" }
        assertEquals(CheckStatus.PASS, exit.status)
        assertTrue(exit.evidence.first().label.startsWith("Exit liquidity (other side"))
        assertEquals(CheckStatus.PASS, v.status("holder-concentration"))
        assertEquals(CheckStatus.INFO, v.status("gt-score"))
        assertEquals(CheckStatus.PASS, v.status("price-crash"))
        assertEquals(0, v.failCount)
        assertEquals(0, v.warnCount)
    }

    @Test
    fun `BONK - 24h buy and sell split of the main pool, not a few minutes of trades`() {
        val v = engine.evaluate(
            snapshot(
                "bonk", BONK, market = "token_top_pools_composition.json", rpc = "mint_bonk.json",
                poolDetail = "pool_detail.json",
            ),
            CAPTURED_AT,
        )
        val trades = v.checks.first { it.id == "trade-pattern" }
        assertEquals(CheckStatus.PASS, trades.status)
        assertTrue(trades.summary.contains("24h"))
        assertNull(v.status("lp-lock"))
        assertEquals(VerdictLevel.CLEAR, v.level)
    }

    @Test
    fun `a few minutes of trades are not enough to call heavy selling`() {
        val v = engine.evaluate(snapshot("bonk", BONK, market = "token_top_pools_composition.json", rpc = "mint_bonk.json"), CAPTURED_AT)
        assertTrue(v.status("trade-pattern") != CheckStatus.WARN)
    }

    @Test
    fun `USDC - issuer authorities are context, not red flags`() {
        val v = engine.evaluate(snapshot("usdc", USDC, rpc = "mint_usdc.json"), CAPTURED_AT)
        assertEquals(VerdictLevel.CLEAR, v.level)
        assertEquals(CheckStatus.INFO, v.status("mint-authority"))
        assertEquals(CheckStatus.INFO, v.status("freeze-authority"))
        assertTrue(v.checks.first { it.id == "mint-authority" }.summary.startsWith("Circle"))
    }

    @Test
    fun `PYUSD - Token-2022 compliance controls held by Paxos`() {
        val v = engine.evaluate(snapshot("pyusd", PYUSD, rpc = "mint_pyusd_skrjs.json"), CAPTURED_AT)
        assertEquals(VerdictLevel.CLEAR, v.level)
        assertEquals(CheckStatus.INFO, v.status("token-extensions"))
        assertEquals(CheckStatus.INFO, v.status("mint-authority"))
        assertTrue(v.status("trade-pattern") != CheckStatus.WARN)
    }

    @Test
    fun `PYUSD without an allowlist entry would be dangerous`() {
        val snap = snapshot("pyusd", PYUSD, rpc = "mint_pyusd_skrjs.json").copy(mint = "7xKXtg2CW87d97TXJSDpbD5jBkheTqA83TZRuJosgAsU")
        val v = engine.evaluate(snap, CAPTURED_AT)
        assertEquals(VerdictLevel.DANGER, v.level)
        assertEquals(CheckStatus.FAIL, v.status("token-extensions"))
        assertEquals(CheckStatus.FAIL, v.status("mint-authority"))
    }

    @Test
    fun `SKR - Solana Mobile's token with staking inflation`() {
        val v = engine.evaluate(
            snapshot(
                "skr", SKR, market = "token_top_pools_composition.json", trades = "token_trades.json",
                candles = "token_ohlcv_hour.json", rpc = "mint_skr.json", holders = "top_holders.json",
            ),
            CAPTURED_AT,
        )
        assertEquals(VerdictLevel.CLEAR, v.level)
        assertEquals(CheckStatus.INFO, v.status("mint-authority"))
        assertEquals(CheckStatus.PASS, v.status("freeze-authority"))
        assertEquals(CheckStatus.INFO, v.status("holder-concentration"))
        assertNull(v.status("largest-holder"))
    }

    @Test
    fun `CHIMP - minutes-old pump fun coin on its bonding curve`() {
        val v = engine.evaluate(snapshot("chimp", CHIMP, rpc = "mint_chimp.json"), CAPTURED_AT)
        assertEquals(VerdictLevel.DANGER, v.level)
        assertEquals(0, v.failCount)
        assertEquals(CheckStatus.WARN, v.status("launchpad"))
        assertEquals(CheckStatus.WARN, v.status("gt-score"))
        assertEquals(CheckStatus.WARN, v.status("price-crash"))
        assertEquals("3 warnings together", v.headline)
        assertNull(v.status("exit-liquidity"))
        assertNull(v.status("pool-age"))
        assertEquals(CheckStatus.PASS, v.status("mint-authority"))
    }

    @Test
    fun `Daffil - liquidity gone and price down 99 percent`() {
        val v = engine.evaluate(snapshot("daffil", DAFFIL), CAPTURED_AT)
        assertEquals(VerdictLevel.DANGER, v.level)
        assertEquals(CheckStatus.FAIL, v.status("price-crash"))
        assertEquals(CheckStatus.FAIL, v.status("exit-liquidity"))
        assertEquals(CheckStatus.WARN, v.status("pool-age"))
        assertEquals(CheckStatus.UNKNOWN, v.status("mint-authority"))
    }

    @Test
    fun `EMERGENC - crash in one pool is caught even when the busiest pool looks fine`() {
        val v = engine.evaluate(snapshot("emergenc", EMERGENC), CAPTURED_AT)
        assertEquals(VerdictLevel.DANGER, v.level)
        val crash = v.checks.first { it.id == "price-crash" }
        assertEquals(CheckStatus.FAIL, crash.status)
        assertEquals(CheckStatus.INFO, v.status("launchpad"))
    }

    @Test
    fun `QRL - one wallet (the developer) holds 88 percent`() {
        val pools = CgParsers.pools(Fixtures.json("cg/qrl/pools.json"))
        val market = TokenMarket(
            address = QRL, name = "QRL", symbol = "QRL", decimals = 6, imageUrl = null, coingeckoCoinId = null,
            priceUsd = pools.first().baseTokenPriceUsd, fdvUsd = pools.first().fdvUsd, marketCapUsd = null,
            totalReserveUsd = pools.sumOf { it.reserveUsd ?: 0.0 }, volume24hUsd = pools.first().volumeUsd["h24"],
            totalSupply = null, lastTradeAt = null, launchpad = null, topPools = pools.take(3),
        )
        val snap = TokenSnapshot(
            mint = QRL,
            fetchedAt = CAPTURED_AT,
            info = CgParsers.tokenInfo(Fixtures.json("cg/qrl/info.json")),
            market = market,
            topHolders = CgParsers.topHolders(Fixtures.json("cg/qrl/top_holders.json")),
        )
        val v = engine.evaluate(snap, CAPTURED_AT)
        assertEquals(VerdictLevel.DANGER, v.level)
        assertEquals(CheckStatus.FAIL, v.status("developer-holding"))
        assertEquals(CheckStatus.FAIL, v.status("largest-holder"))
        assertEquals(CheckStatus.FAIL, v.status("holder-concentration"))
        assertEquals(CheckStatus.WARN, v.status("holder-count"))
        assertEquals(CheckStatus.WARN, v.status("trade-pattern"))
        assertEquals(CheckStatus.FAIL, v.status("price-crash"))
    }

    @Test
    fun `Tokenized stock - issuer controls recognised from Coingecko's category`() {
        val snap = TokenSnapshot(mint = TSLAX, fetchedAt = CAPTURED_AT, info = CgParsers.tokenInfo(Fixtures.json("cg/tslax/info.json")))
        val v = engine.evaluate(snap, CAPTURED_AT)
        assertEquals(CheckStatus.INFO, v.status("mint-authority"))
        assertEquals(CheckStatus.INFO, v.status("freeze-authority"))
        assertEquals(CheckStatus.INFO, v.status("holder-concentration"))
    }

    @Test
    fun `xStocks are recognised by their issuer keys even without the tokenized-stocks category`() {
        val info = CgParsers.tokenInfo(Fixtures.json("cg/spcxx/info.json"))!!
        assertTrue("tokenized-stocks" !in info.gtCategoryIds)
        val v = engine.evaluate(
            TokenSnapshot(mint = SPCXX, fetchedAt = CAPTURED_AT, info = info, mintAccount = Fixtures.mint("rpc/mint_spcxx.json")),
            CAPTURED_AT,
        )
        assertEquals(CheckStatus.INFO, v.status("mint-authority"))
        assertEquals(CheckStatus.INFO, v.status("freeze-authority"))
        assertEquals(CheckStatus.INFO, v.status("token-extensions"))
        assertTrue(v.checks.first { it.id == "mint-authority" }.summary.startsWith("Backed (xStocks) can mint new SPCXx"))
    }

    @Test
    fun `an empty launchpad record on a token with only regular pools is not a bonding curve`() {
        val snap = snapshot("nvdax", NVDAX, trades = null)
        assertEquals(false, snap.launchpad?.completed)
        assertFalse(snap.onLaunchpadCurve)
        assertNull(engine.evaluate(snap, CAPTURED_AT).status("launchpad"))
        assertTrue(snapshot("chimp", CHIMP).onLaunchpadCurve)
    }

    @Test
    fun `copycat of a listed coin is a red flag`() {
        val (id, name, rank) = CgParsers.searchCoinsBySymbol(Fixtures.json("cg/misc/search_skr.json"), "SKR").first()
        val lookalike = ListedLookalike(id, name, "SKR", rank, solanaMint = SKR)
        val snap = snapshot("chimp", CHIMP, rpc = "mint_chimp.json").copy(lookalike = lookalike)
        val v = engine.evaluate(snap, CAPTURED_AT)
        assertEquals(CheckStatus.FAIL, v.status("impersonation"))
        assertTrue(v.checks.first { it.id == "impersonation" }.summary.contains("copycat"))
    }

    @Test
    fun `liquidity pulled from a tracked pool`() {
        val events = CgParsers.liquidityEvents(Fixtures.json("cg/misc/liquidity_events.json"))
        val base = snapshot("bonk", BONK, market = "token_top_pools_composition.json", rpc = "mint_bonk.json")
        val market = base.market!!
        val pool = market.topPools.first()
        fun withReserve(reserve: Double) = base.copy(
            market = market.copy(topPools = listOf(pool.copy(reserveUsd = reserve)) + market.topPools.drop(1)),
            liquidityEvents = events,
            liquidityEventsPool = pool.address,
        )
        assertEquals(CheckStatus.PASS, engine.evaluate(withReserve(173_917.0), CAPTURED_AT).status("liquidity-removed"))
        val drained = engine.evaluate(withReserve(0.5), CAPTURED_AT)
        assertEquals(CheckStatus.FAIL, drained.status("liquidity-removed"))
        assertEquals(VerdictLevel.DANGER, drained.level)
    }

    @Test
    fun `a side pool's fall counts only when it has real volume`() {
        val base = snapshot("bonk", BONK, market = "token_top_pools_composition.json", rpc = "mint_bonk.json")
        val market = base.market!!
        val main = market.topPools.maxBy { it.volumeUsd["h24"] ?: 0.0 }
        val mainVolume = main.volumeUsd.getValue("h24")
        fun withSidePool(volume: Double) = base.copy(
            market = market.copy(
                topPools = market.topPools + main.copy(
                    address = "side-pool",
                    volumeUsd = mapOf("h24" to volume),
                    priceChange = mapOf("h24" to -87.0),
                ),
            ),
        )
        assertEquals(CheckStatus.PASS, engine.evaluate(withSidePool(mainVolume * 0.03), CAPTURED_AT).status("price-crash"))
        val crash = engine.evaluate(withSidePool(mainVolume * 0.5), CAPTURED_AT).checks.first { it.id == "price-crash" }
        assertEquals(CheckStatus.WARN, crash.status)
        assertTrue(crash.summary.startsWith("The price fell 87% in 24 hours in one of its pools (main pool "))
    }

    @Test
    fun `unknown token with no data at all`() {
        val v = engine.evaluate(TokenSnapshot(mint = BONK, fetchedAt = CAPTURED_AT), CAPTURED_AT)
        assertEquals(VerdictLevel.UNKNOWN, v.level)
    }

    @Test
    fun `verdict reasons list red flags before warnings`() {
        val v = engine.evaluate(snapshot("daffil", DAFFIL), CAPTURED_AT)
        val firstReason = v.reasons.first()
        val fail = v.checks.filter { it.status == CheckStatus.FAIL }.map { it.summary }
        assertTrue(firstReason in fail)
        assertTrue(v.reasons.size <= 3)
    }

    @Test
    fun `without pool composition, exit liquidity is the token's side, not half of it`() {
        val base = snapshot("bonk", BONK, rpc = "mint_bonk.json")
        val thin = base.copy(market = base.market!!.copy(totalReserveUsd = 2_800.0))
        val exit = engine.evaluate(thin, CAPTURED_AT).checks.first { it.id == "exit-liquidity" }
        assertEquals(CheckStatus.WARN, exit.status)
        assertTrue(exit.summary.contains("\$2.80K"))
        assertEquals("Exit liquidity (est. equal to the token's side)", exit.evidence.single().label)
    }

    @Test
    fun `total_reserve_in_usd is labelled as the token's side, never as a total`() {
        val v = engine.evaluate(snapshot("bonk", BONK, market = "token_top_pools_composition.json", rpc = "mint_bonk.json"), CAPTURED_AT)
        val exit = v.checks.first { it.id == "exit-liquidity" }
        assertFalse(exit.summary.contains("total"))
        assertEquals("This token's side of its pools", exit.evidence[1].label)
    }

    @Test
    fun `liquidity people see counts both sides of the token's pools`() {
        val market = CgParsers.tokenMarket(Fixtures.json("cg/bonk/token_top_pools_composition.json"))!!
        assertEquals(409_694.11, market.poolLiquidityUsd!!, 0.01)
        assertNull(market.copy(topPools = emptyList()).poolLiquidityUsd)
    }

    companion object {
        const val BONK = "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263"
        const val USDC = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
        const val PYUSD = "2b1kV6DkPAnxd5ixfnxCpjxmKwqjjaYmCZfHsFu24GXo"
        const val SKR = "SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3"
        const val SPCXX = "Xs3oZwbHvqis4NYcf4YKWmEia2eC84wSiVrcYcTqpH8"
        const val NVDAX = "Xsc9qvGR1efVDFGLrVsmkzv3qi45LTBjeUKSPmx9qEh"
        const val CHIMP = "DTGY2SrcJKSDiJzcaS6UCzwYwYGH75ftp7r2Dxj8pump"
        const val DAFFIL = "FpAfkxQj4t4ALHsf5i8eLgM8V45Gw9KXKk2KTFuWpump"
        const val EMERGENC = "CAFghTbJrFKj6X5VPjzk4DWoUAXzPFbNzX2yzebj8xMv"
        const val QRL = "5sMZS5hb99Z2k2dPQ2DgG3YdnxNytMwcfqz7YLhpgqsQ"
        const val TSLAX = "XsDoVfqeBukxuZHWhdvWHBhgEHjGNst4MLodqsJHzoB"
    }
}
