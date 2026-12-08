package app.wary.wallet

import com.solanamobile.seekerconnect.SeekerConnectException
import com.solanamobile.seekerconnect.SeekerConnectException.Code
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WalletPromptsTest {
    private val state = WalletPromptState()

    @Test
    fun `no prompt off a Seeker names the Seeker`() {
        Code.entries.forEach { code ->
            val copy = walletPromptCopy(code)
            assertFalse(code.name, copy.title.contains("Seeker") || copy.body.contains("Seeker"))
        }
        assertEquals("We can't find a wallet", walletPromptCopy(Code.NO_WALLET_FOUND).title)
    }

    @Test
    fun `progress shows until the wallet interaction settles`() {
        val settle = state.interactionStarted {}
        assertTrue(state.shown is WalletPromptState.Shown.Progress)
        settle()
        assertNull(state.shown)
    }

    @Test
    fun `a failure replaces the progress and stays after it settles`() {
        val settle = state.interactionStarted {}
        state.interactionFailed(SeekerConnectException(Code.SESSION_CLOSED, "closed"))
        settle()
        assertEquals(Code.SESSION_CLOSED, (state.shown as WalletPromptState.Shown.Failed).code)
    }

    @Test
    fun `closing the progress cancels the interaction`() {
        var cancelled = 0
        state.interactionStarted { cancelled++ }
        state.dismiss()
        assertEquals(1, cancelled)
        assertNull(state.shown)
    }
}
