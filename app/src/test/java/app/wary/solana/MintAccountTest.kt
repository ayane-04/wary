package app.wary.solana

import app.wary.Fixtures
import app.wary.core.SolanaAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MintAccountTest {
    @Test
    fun `classic SPL mint with revoked authorities - BONK`() {
        val m = Fixtures.mint("rpc/mint_bonk.json")
        assertEquals(SolanaAddress.TOKEN_PROGRAM, m.programId)
        assertFalse(m.isToken2022)
        assertNull(m.mintAuthority)
        assertNull(m.freezeAuthority)
        assertEquals(5, m.decimals)
        assertTrue(m.extensions.isEmpty())
    }

    @Test
    fun `issuer-held authorities - USDC`() {
        val m = Fixtures.mint("rpc/mint_usdc.json")
        assertEquals(6, m.decimals)
        assertEquals("BJE5MMbqXjVwjAF7oxwPYXnTXDyspzZyt4vwenNw5ruG", m.mintAuthority)
        assertEquals("7dGbd2QZcCKcTndnHcTL8q7SMVXAkp688NTQYwrRCrar", m.freezeAuthority)
    }

    @Test
    fun `SKR keeps a mint authority but no freeze authority`() {
        val m = Fixtures.mint("rpc/mint_skr.json")
        assertEquals(6, m.decimals)
        assertNotNull(m.mintAuthority)
        assertNull(m.freezeAuthority)
    }

    @Test
    fun `Token-2022 compliance extensions - PYUSD`() {
        val m = Fixtures.mint("rpc/mint_pyusd_skrjs.json")
        assertTrue(m.isToken2022)
        assertNotNull(m.permanentDelegate)
        assertNotNull(m.mintCloseAuthority)
        assertTrue(MintAccount.ExtensionType.TransferFeeConfig in m.extensions)
        assertEquals(0, m.transferFeeBps)
        assertNotNull(m.transferFeeConfigAuthority)
        assertTrue(MintAccount.ExtensionType.TransferHook in m.extensions)
        assertNull(m.transferHookProgram)
        assertNotNull(m.transferHookAuthority)
        assertEquals("2apBGMsS6ti9RyF5TwQTDswXBWskiJP2LD4cUEDqYJjk", m.freezeAuthority)
    }

    @Test
    fun `pump fun Token-2022 coin has only metadata extensions`() {
        val m = Fixtures.mint("rpc/mint_chimp.json")
        assertTrue(m.isToken2022)
        assertNull(m.permanentDelegate)
        assertNull(m.transferHookProgram)
        assertFalse(m.defaultAccountStateFrozen)
        assertFalse(m.nonTransferable)
        assertTrue(MintAccount.ExtensionType.MetadataPointer in m.extensions)
    }

    @Test
    fun `Seeker Genesis Token is recognised, PYUSD is not`() {
        val (sgtData, sgtOwner) = Fixtures.rawMintData("rpc/mint_sgt_skrjs.json")
        val decoded = SeekerGenesis.decode(sgtData)!!
        assertEquals(SeekerGenesis.SGT_GROUP_ADDRESS, decoded.group)
        assertEquals(SeekerGenesis.SGT_GROUP_ADDRESS, decoded.metadataAddress)
        assertTrue(SeekerGenesis.isSeekerGenesisMint(sgtData, sgtOwner))

        val (pyusdData, pyusdOwner) = Fixtures.rawMintData("rpc/mint_pyusd_skrjs.json")
        assertNull(SeekerGenesis.decode(pyusdData))
        assertFalse(SeekerGenesis.isSeekerGenesisMint(pyusdData, pyusdOwner))
    }

    @Test
    fun `wrong owner program is never an SGT`() {
        val (sgtData, _) = Fixtures.rawMintData("rpc/mint_sgt_skrjs.json")
        assertFalse(SeekerGenesis.isSeekerGenesisMint(sgtData, SolanaAddress.TOKEN_PROGRAM))
    }
}
