package app.wary.data

import app.wary.Fixtures
import app.wary.data.cg.CoinGeckoApi
import app.wary.data.net.Http
import app.wary.solana.SolanaRpc
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class TokenRepositoryTest {
    private val server = MockWebServer()
    private val infoRequests = AtomicInteger()
    private var rateLimitInfo = 1

    @Before
    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                return when {
                    path == "/rpc" -> ok(Fixtures.text("rpc/mint_bonk.json"))
                    path.endsWith("/info") -> {
                        if (infoRequests.incrementAndGet() <= rateLimitInfo) {
                            MockResponse.Builder().code(429).setHeader("Retry-After", 7).body("""{"error":"rate_limited"}""").build()
                        } else {
                            ok(Fixtures.text("cg/bonk/info.json"))
                        }
                    }
                    path.endsWith("/tokens/$BONK") -> ok(Fixtures.text("cg/bonk/token_top_pools_composition.json"))
                    path.endsWith("/trades") -> ok(Fixtures.text("cg/bonk/trades_top_pool.json"))
                    path.contains("/ohlcv/") -> ok(Fixtures.text("cg/bonk/ohlcv_day_top_pool.json"))
                    path.contains("/pools/") -> ok(Fixtures.text("cg/bonk/pool_detail.json"))
                    else -> MockResponse.Builder().code(404).body("""{"error":"not_found"}""").build()
                }
            }
        }
        server.start()
    }

    @After
    fun stop() = server.close()

    private fun ok(body: String) = MockResponse.Builder().code(200).body(body).build()

    private fun repository(): TokenRepository {
        val http = Http(Http.defaultClient("wary-test"))
        val cg = CoinGeckoApi(http, { server.url("/").toString() }, appId = "test")
        return TokenRepository(cg, SolanaRpc(http, listOf(server.url("/rpc").toString())))
    }

    @Test
    fun `a rate-limited part marks the report incomplete and keeps it out of the cache`() = runBlocking {
        val repo = repository()
        val first = repo.report(BONK)
        assertTrue(first.snapshot.incomplete)
        assertEquals(7L, first.snapshot.retryAfterSeconds)
        assertTrue("info" in first.snapshot.failures)

        val second = repo.report(BONK)
        assertFalse(second.snapshot.incomplete)
        assertEquals(2, infoRequests.get())

        repo.report(BONK)
        assertEquals(2, infoRequests.get())
    }

    @Test
    fun `a missing part that will not come back does not make the report incomplete`() = runBlocking {
        rateLimitInfo = 0
        val report = repository().report(BONK)
        assertTrue("holders" in report.snapshot.failures)
        assertFalse(report.snapshot.incomplete)
    }

    companion object {
        const val BONK = "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263"
    }
}
