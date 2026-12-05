package app.wary.data

import app.wary.core.SolanaAddress
import app.wary.core.TokenInputParser
import app.wary.data.cg.CoinGeckoApi
import app.wary.data.cg.ListedLookalike
import app.wary.data.cg.SearchHit
import app.wary.data.net.ApiException
import app.wary.risk.RiskEngine
import app.wary.risk.TokenSnapshot
import app.wary.risk.Verdict
import app.wary.solana.SolanaRpc
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

sealed interface Resolution {
    data class Token(val mint: String, val via: String) : Resolution
    data class Wallet(val address: String) : Resolution
    data class Choices(val term: String, val hits: List<SearchHit>) : Resolution
    data class NotFound(val message: String) : Resolution
}

data class TokenReport(val snapshot: TokenSnapshot, val verdict: Verdict)

class TokenRepository(
    private val cg: CoinGeckoApi,
    private val rpc: SolanaRpc,
    private val engine: RiskEngine = RiskEngine(),
) {
    private val cache = LinkedHashMap<String, TokenReport>()
    private val cacheLock = Mutex()

    suspend fun resolve(parsed: TokenInputParser.Parsed): Resolution {
        parsed.coingeckoId?.let { id ->
            val mint = runCatching { cg.solanaAddressOfCoin(id) }.getOrNull()
            return if (mint != null && SolanaAddress.isValid(mint)) Resolution.Token(mint, "Coingecko link")
            else Resolution.NotFound("That Coingecko coin has no Solana token address.")
        }
        for (candidate in parsed.candidates) {
            when (candidate.kind) {
                TokenInputParser.Kind.TOKEN -> return Resolution.Token(candidate.address, candidate.source)
                TokenInputParser.Kind.POOL -> poolBaseToken(candidate.address)?.let { return Resolution.Token(it, candidate.source) }
                TokenInputParser.Kind.UNKNOWN -> classify(candidate.address)?.let { return it }
            }
        }
        if (parsed.candidates.isNotEmpty()) {
            return Resolution.NotFound("No Solana token found for that address.")
        }
        val term = parsed.searchTerm ?: return Resolution.NotFound("Paste a token address or a link to a token.")
        val hits = try {
            cg.searchPools(term)
        } catch (e: ApiException) {
            return Resolution.NotFound(e.userMessage)
        }
        val byToken = hits
            .filter { it.tokenAddress != SolanaAddress.WRAPPED_SOL || term.equals("sol", true) }
            .groupBy { it.tokenAddress }
            .map { (_, rows) -> rows.maxBy { it.reserveUsd ?: 0.0 } }
            .sortedByDescending { it.reserveUsd ?: 0.0 }
        return when {
            byToken.isEmpty() -> Resolution.NotFound("No Solana token matches \"$term\".")
            else -> Resolution.Choices(term, byToken.take(12))
        }
    }

    private suspend fun classify(address: String): Resolution? {
        val tokenExists = try {
            cg.tokenInfo(address) != null
        } catch (e: ApiException) {
            if (e.kind != ApiException.Kind.NOT_FOUND) return Resolution.Token(address, "address")
            false
        }
        if (tokenExists) return Resolution.Token(address, "address")
        poolBaseToken(address)?.let { return Resolution.Token(it, "pool address") }
        val account = runCatching { rpc.getMultipleAccounts(listOf(address))[address] }.getOrNull()
        return when (account?.second) {
            SolanaAddress.TOKEN_PROGRAM, SolanaAddress.TOKEN_2022_PROGRAM -> Resolution.Token(address, "address")
            SYSTEM_PROGRAM -> Resolution.Wallet(address)
            null -> null
            else -> null
        }
    }

    private suspend fun poolBaseToken(poolAddress: String): String? {
        val pool = runCatching { cg.pool(poolAddress) }.getOrNull() ?: return null
        val base = pool.baseTokenAddress
        val quote = pool.quoteTokenAddress
        return if (base in QUOTE_ASSETS && quote != null && quote !in QUOTE_ASSETS) quote else base
    }

    suspend fun report(mint: String, forceRefresh: Boolean = false): TokenReport {
        if (!forceRefresh) {
            cacheLock.withLock { cache[mint] }?.let { cached ->
                if (Duration.between(cached.snapshot.fetchedAt, Instant.now()) < CACHE_TTL) return cached
            }
        }
        val snapshot = snapshot(mint)
        val report = TokenReport(snapshot, engine.evaluate(snapshot, Instant.now()))
        if (snapshot.incomplete) return report
        cacheLock.withLock {
            cache[mint] = report
            while (cache.size > 30) cache.remove(cache.keys.first())
        }
        return report
    }

    fun cached(mint: String): TokenReport? = cache[mint]

    suspend fun snapshot(mint: String): TokenSnapshot = coroutineScope {
        val failures = ConcurrentHashMap<String, String>()
        val retryAfter = AtomicLong(-1)
        suspend fun <T> part(name: String, block: suspend () -> T): T? = try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            failures[name] = e.userMessage
            if (e.kind == ApiException.Kind.NOT_CONFIGURED) throw e
            if (e.kind in TRANSIENT) retryAfter.accumulateAndGet(e.retryAfterSeconds ?: 0, ::maxOf)
            null
        } catch (e: Exception) {
            failures[name] = e.message ?: e.javaClass.simpleName
            null
        }

        val info = async { part("info") { cg.tokenInfo(mint) } }
        val market = async { part("market") { cg.tokenMarket(mint) } }
        val holders = async { part("holders") { cg.topHolders(mint, 20) } }
        val trades = async { part("trades") { cg.tokenTrades(mint) } }
        val candles = async { part("candles") { cg.tokenCandles(mint, timeframe = "hour", aggregate = 4, limit = 42) } }
        val mintAccount = async { part("mint") { rpc.getMint(mint) } }

        val marketValue = market.await()
        // Coingecko tracks liquidity events only for PumpSwap and Meteora DAMM v2 pools; others answer 400.
        val eventPool = marketValue?.topPools
            ?.filter { it.dexId in CoinGeckoApi.LIQUIDITY_EVENT_DEXES }
            ?.maxByOrNull { it.volumeUsd["h24"] ?: 0.0 }
        val liquidity = eventPool?.let { pool -> async { part("liquidity") { cg.liquidityEvents(pool.address, perPage = 20) } } }
        val mainPool = TokenSnapshot(mint, Instant.now(), market = marketValue).topPool
        val mainPoolDetail = mainPool?.let { pool -> async { part("pool") { cg.pool(pool.address) } } }

        val infoValue = info.await()
        val symbol = infoValue?.symbol ?: marketValue?.symbol
        val lookalike = if (infoValue != null && infoValue.coingeckoCoinId == null && marketValue?.coingeckoCoinId == null && !symbol.isNullOrBlank()) {
            async { part("lookalike") { findLookalike(mint, symbol) } }
        } else null

        TokenSnapshot(
            mint = mint,
            fetchedAt = Instant.now(),
            info = infoValue,
            market = marketValue,
            topHolders = holders.await(),
            trades = trades.await(),
            liquidityEvents = liquidity?.await(),
            liquidityEventsPool = eventPool?.address,
            candles = candles.await(),
            mintAccount = mintAccount.await(),
            mainPoolDetail = mainPoolDetail?.await(),
            lookalike = lookalike?.await(),
            failures = failures.toMap(),
            retryAfterSeconds = retryAfter.get().takeIf { it >= 0 },
        )
    }

    private suspend fun findLookalike(mint: String, symbol: String): ListedLookalike? {
        val (id, name, rank) = cg.listedCoinsWithSymbol(symbol)
            .firstOrNull { (_, _, r) -> r != null && r <= LOOKALIKE_MAX_RANK } ?: return null
        val solanaMint = runCatching { cg.solanaAddressOfCoin(id) }.getOrNull()
        if (solanaMint == mint) return null
        return ListedLookalike(id, name, symbol, rank, solanaMint)
    }

    companion object {
        const val LOOKALIKE_MAX_RANK = 1_000
        private val TRANSIENT = setOf(
            ApiException.Kind.RATE_LIMITED, ApiException.Kind.TIMEOUT, ApiException.Kind.OFFLINE, ApiException.Kind.SERVER,
        )
        private val CACHE_TTL: Duration = Duration.ofMinutes(3)
        const val SYSTEM_PROGRAM = "11111111111111111111111111111111"
        private val QUOTE_ASSETS = setOf(
            SolanaAddress.WRAPPED_SOL,
            SolanaAddress.USDC,
            "Es9vMFrzaCERmJfrF4H2FYD4KCoNkY11McCe8BenwNYB",
        )
    }
}
