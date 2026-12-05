package app.wary.swap

import app.wary.risk.CheckStatus
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigInteger

class PriceCheckTest {
    private val solUsd = 57.48
    private val usdcUsd = 1.0

    @Test
    fun `real SOL to USDC quote is in line with Coingecko`() {
        val pc = SwapService.priceCheck(inUi = 0.01, outUi = 0.575176, inPrice = solUsd, outPrice = usdcUsd, impact = 0.0054)
        assertEquals(CheckStatus.PASS, pc.status)
        assertEquals(0.068, pc.gapPercent!!, 0.01)
    }

    @Test
    fun `losing 5 percent of value warns, 12 percent fails`() {
        assertEquals(CheckStatus.WARN, SwapService.priceCheck(1.0, 0.95 * solUsd, solUsd, 1.0, 0.5).status)
        assertEquals(CheckStatus.FAIL, SwapService.priceCheck(1.0, 0.88 * solUsd, solUsd, 1.0, 0.5).status)
    }

    @Test
    fun `high price impact fails even when Coingecko's price is stale`() {
        val pc = SwapService.priceCheck(1.0, solUsd, solUsd, 1.0, -99.99867130514926)
        assertEquals(CheckStatus.FAIL, pc.status)
        assertEquals("This swap moves the price 100.0%. Liquidity is too thin for this size.", pc.message)
    }

    @Test
    fun `price impact still counts when Coingecko has no price`() {
        assertEquals(CheckStatus.WARN, SwapService.priceCheck(1.0, 57.0, solUsd, null, 3.5).status)
    }

    @Test
    fun `missing price is unknown`() {
        assertEquals(CheckStatus.UNKNOWN, SwapService.priceCheck(1.0, 57.0, solUsd, null, 0.1).status)
    }

    @Test
    fun `raw amount conversions`() {
        assertEquals(BigInteger.valueOf(10_000_000), SwapService.toRaw(0.01, 9))
        assertEquals(0.575176, SwapService.fromRaw(BigInteger.valueOf(575_176), 6), 1e-12)
    }
}
