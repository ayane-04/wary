package app.wary.core

import app.wary.core.TokenInputParser.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TokenInputParserTest {
    private val bonk = "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263"
    private val chimp = "DTGY2SrcJKSDiJzcaS6UCzwYwYGH75ftp7r2Dxj8pump"
    private val orcaPool = "VY1ZQXjqBwvuWgVfTfhqanJe96GGoQrX7xZZDrWPGiT"

    private fun first(text: String) = TokenInputParser.parse(text).candidates.first()

    @Test
    fun `bare address inside a chat message`() {
        val c = first("new gem 🚀 CA: $chimp  dyor")
        assertEquals(chimp, c.address)
        assertEquals(Kind.UNKNOWN, c.kind)
    }

    @Test
    fun `pump fun link`() {
        val c = first("https://pump.fun/coin/$chimp?ref=abc")
        assertEquals(chimp, c.address)
        assertEquals(Kind.TOKEN, c.kind)
    }

    @Test
    fun `dex screener link is a pair or a token`() {
        val c = first("Check https://dexscreener.com/solana/$orcaPool")
        assertEquals(orcaPool, c.address)
        assertEquals(Kind.UNKNOWN, c.kind)
    }

    @Test
    fun `geckoterminal pool and token links`() {
        assertEquals(Kind.POOL, first("https://www.geckoterminal.com/solana/pools/$orcaPool").kind)
        assertEquals(Kind.TOKEN, first("https://www.geckoterminal.com/solana/tokens/$bonk").kind)
    }

    @Test
    fun `jupiter swap and birdeye and solscan`() {
        assertEquals(bonk, first("https://jup.ag/swap/SOL-$bonk").address)
        assertEquals(bonk, first("https://jup.ag/swap?sell=So11111111111111111111111111111111111111112&buy=$bonk").address)
        assertEquals(bonk, first("https://birdeye.so/token/$bonk?chain=solana").address)
        assertEquals(Kind.TOKEN, first("https://solscan.io/token/$bonk").kind)
    }

    @Test
    fun `solana pay uri carries the token in spl-token`() {
        val c = first("solana:9WzDXwBbmkg8ZTbNMqUxvQRAyrZzDsGYdLVL9zYtAWWM?amount=1&spl-token=$bonk&label=Shop")
        assertEquals(bonk, c.address)
        assertEquals(Kind.TOKEN, c.kind)
    }

    @Test
    fun `coingecko coin link yields a coin id`() {
        val parsed = TokenInputParser.parse("https://www.coingecko.com/en/coins/bonk")
        assertEquals("bonk", parsed.coingeckoId)
    }

    @Test
    fun `cashtag and plain ticker become a search`() {
        assertEquals("BONK", TokenInputParser.parse("is \$BONK still alive?").searchTerm)
        assertEquals("jupiter", TokenInputParser.parse("jupiter").searchTerm)
    }

    @Test
    fun `program ids and junk are ignored`() {
        assertTrue(TokenInputParser.parse("TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA").candidates.isEmpty())
        assertTrue(TokenInputParser.parse("hello world, nothing here!").isEmpty)
        assertTrue(TokenInputParser.parse("").isEmpty)
    }

    @Test
    fun `invalid base58 lookalike is rejected`() {
        assertTrue(TokenInputParser.parse("DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB0O0").candidates.isEmpty())
    }

    @Test
    fun `link hint wins over the same address found in text`() {
        val parsed = TokenInputParser.parse("$chimp https://pump.fun/coin/$chimp")
        assertEquals(1, parsed.candidates.size)
        assertEquals(Kind.TOKEN, parsed.candidates.first().kind)
        assertNull(parsed.searchTerm)
    }
}
