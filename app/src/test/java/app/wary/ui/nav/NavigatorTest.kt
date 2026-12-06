package app.wary.ui.nav

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigatorTest {
    @Test
    fun `a report for another token gets its own entry`() {
        assertFalse(reusesTopReport(topMint = BONK, mint = FEPE, swap = null))
        assertFalse(reusesTopReport(topMint = null, mint = FEPE, swap = null))
    }

    @Test
    fun `the same token reuses the report on top unless a swap is asked for`() {
        assertTrue(reusesTopReport(topMint = FEPE, mint = FEPE, swap = null))
        assertFalse(reusesTopReport(topMint = FEPE, mint = FEPE, swap = "sell"))
    }

    private companion object {
        const val BONK = "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263"
        const val FEPE = "5pw5jABqGauY2eM34yij1UxvX2r1HGtkqyWRuZF9pump"
    }
}
