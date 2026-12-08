package app.wary.ui.wallet

import app.wary.core.SolanaAddress
import app.wary.data.Holding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WalletChecksTest {
    private fun token(n: Int, valueUsd: Double?) = Holding(
        mint = "Mint$n", symbol = "T$n", name = null, imageUrl = null, balance = 1.0, priceUsd = valueUsd,
        valueUsd = valueUsd, change24hPercent = null, liquidityUsd = null, isNative = false, priced = valueUsd != null,
    )

    private val sol = Holding(SolanaAddress.WRAPPED_SOL, "SOL", "Solana", null, 2.0, null, null, null, null, isNative = true, priced = false)

    private val wallet = listOf(sol) + (1..20).map { token(it, it.toDouble()) } + token(21, null)

    @Test
    fun `the fifteen largest tokens are checked without a tap`() {
        val targets = WalletViewModel.autoCheckTargets(wallet)
        assertEquals(WalletViewModel.MAX_RISK_CHECKS, targets.size)
        assertEquals("Mint20", targets.first())
        assertFalse(SolanaAddress.WRAPPED_SOL in targets)
        assertFalse("Mint21" in targets)
    }

    @Test
    fun `a token past the largest fifteen waits for a tap instead of spinning`() {
        val state = WalletUiState(riskTargets = WalletViewModel.autoCheckTargets(wallet).toSet())
        val small = wallet.first { it.mint == "Mint1" }
        assertFalse(state.isChecking(small.mint))
        assertTrue(state.canCheck(small))
        assertFalse(state.canCheck(sol))
    }

    @Test
    fun `a tapped token spins only until its result arrives`() {
        val tapped = WalletUiState(riskTargets = setOf("Mint1"))
        assertTrue(tapped.isChecking("Mint1"))
        assertFalse(tapped.canCheck(token(1, 1.0)))

        val failed = tapped.copy(risks = mapOf("Mint1" to HoldingRisk(null, "Too many requests right now. Try again in a minute.")))
        assertFalse(failed.isChecking("Mint1"))
        assertFalse(failed.canCheck(token(1, 1.0)))
    }

    @Test
    fun `nothing offers a check while the wallet is still loading`() {
        assertFalse(WalletUiState(scanning = true).canCheck(token(1, 1.0)))
    }
}
