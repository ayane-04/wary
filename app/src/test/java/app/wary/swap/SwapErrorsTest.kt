package app.wary.swap

import app.wary.data.net.ApiException
import app.wary.data.net.Http
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SwapErrorsTest {
    private val server = MockWebServer()

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.close()

    private fun jupiter() = JupiterApi(Http(Http.defaultClient("wary-test")), server.url("/").toString().trimEnd('/'))

    private fun respond(code: Int, body: String) = server.enqueue(MockResponse.Builder().code(code).body(body).build())

    private fun failure(code: Int?, transport: ApiException.Kind? = null, side: SwapSide = SwapSide.BUY) =
        SwapService.executeFailure(code, transport, side, "BONK")

    private fun failure(result: JupiterApi.ExecuteResult) = failure(result.code, result.transportError)

    @Test
    fun `an expired transaction asks for a fresh quote instead of showing Jupiter's answer`() = runBlocking {
        respond(200, """{"status":"Failed","slot":"0","signature":"sig","code":-1005,"error":"Transaction expired"}""")
        val result = jupiter().execute("dHg=", "request")
        assertFalse(SwapService.mayHaveLanded(result.code, result.transportError))
        val e = failure(result)
        assertEquals("The price changed. Get a fresh quote.", e.message)
        assertTrue(e.requote)
    }

    @Test
    fun `a rejected transaction reads Jupiter's code from the error body`() = runBlocking {
        respond(400, """{"code":-1003,"error":"Transaction not fully signed"}""")
        val result = jupiter().execute("dHg=", "request")
        assertEquals(-1003, result.code)
        assertEquals(ApiException.Kind.CLIENT, result.transportError)
        val e = failure(result)
        assertEquals(SwapService.NOT_SWAPPED, e.message)
        assertFalse(e.message!!.contains("{"))
    }

    @Test
    fun `a slippage failure says the price moved`() = runBlocking {
        respond(200, """{"status":"Failed","signature":"sig","slot":"368661931","code":6001,"error":"Slippage tolerance exceeded"}""")
        val result = jupiter().execute("dHg=", "request")
        assertFalse(SwapService.mayHaveLanded(result.code, result.transportError))
        assertEquals(SwapService.PRICE_MOVED, failure(result).message)
    }

    @Test
    fun `a server error after signing is never reported as a failed swap`() = runBlocking {
        respond(500, """{"signature":"sig","error":"Transaction expired"}""")
        val withSignature = jupiter().execute("dHg=", "request")
        assertEquals("sig", withSignature.signature)
        assertTrue(SwapService.mayHaveLanded(withSignature.code, withSignature.transportError))

        respond(502, "<html>Bad gateway</html>")
        val e = failure(jupiter().execute("dHg=", "request"))
        assertEquals(SwapService.UNCONFIRMED, e.message)
        assertFalse(e.requote)
    }

    @Test
    fun `codes that leave the outcome open ask to check the wallet`() {
        listOf(-1000, -1001, -1006, -2000, -2005, -4242).forEach { code ->
            assertTrue("$code", SwapService.mayHaveLanded(code, null))
            assertEquals("$code", SwapService.UNCONFIRMED, failure(code).message)
        }
        assertEquals(SwapService.UNCONFIRMED, failure(null, ApiException.Kind.TIMEOUT).message)
    }

    @Test
    fun `codes that end before landing get a short message`() {
        assertEquals(SwapService.PRICE_CHANGED, failure(-1).message)
        assertEquals(SwapService.PRICE_CHANGED, failure(-2003).message)
        assertEquals(SwapService.NOT_SWAPPED, failure(-2004).message)
        assertEquals(SwapService.BUSY, failure(429, ApiException.Kind.RATE_LIMITED).message)
        assertFalse(SwapService.mayHaveLanded(429, ApiException.Kind.RATE_LIMITED))
    }

    @Test
    fun `insufficient funds names what is missing`() {
        assertEquals("Not enough SOL for this swap and its network fees.", failure(6024).message)
        assertEquals("Not enough BONK in this wallet, or not enough SOL for the network fee.", failure(6024, side = SwapSide.SELL).message)
        assertEquals(SwapService.FAILED_ON_CHAIN, failure(6099).message)
    }

    @Test
    fun `order errors are read per router`() {
        assertEquals(
            "Not enough SOL for this swap and its network fees.",
            SwapService.orderFailure(1, "metis", "Insufficient funds", SwapSide.BUY, "BONK").message,
        )
        assertEquals(
            "Not enough SOL for network fees. Add about 0.0021 SOL and try again.",
            SwapService.orderFailure(2, "metis", "Top up 0.0021 SOL for gas", SwapSide.SELL, "BONK").message,
        )
        assertEquals(SwapService.NOT_SWAPPED, SwapService.orderFailure(2, "jupiterz", "Missing associated token account", SwapSide.BUY, "BONK").message)
    }

    @Test
    fun `an on chain failure names a lack of SOL`() {
        assertEquals("Not enough SOL for this swap and its network fees.", SwapService.chainFailure("\"InsufficientFundsForFee\"", SwapSide.BUY, "BONK").message)
        assertEquals(SwapService.FAILED_ON_CHAIN, SwapService.chainFailure("""{"InstructionError":[3,{"Custom":6001}]}""", SwapSide.BUY, "BONK").message)
    }
}
