package app.wary.data

import app.wary.core.SolanaAddress
import app.wary.data.cg.CoinGeckoApi
import app.wary.data.net.ApiException
import app.wary.solana.SeekerGenesis
import app.wary.solana.SolanaRpc
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.math.BigInteger
import java.time.Instant

data class Holding(
    val mint: String,
    val symbol: String?,
    val name: String?,
    val imageUrl: String?,
    val balance: Double,
    val priceUsd: Double?,
    val valueUsd: Double?,
    val change24hPercent: Double?,
    val liquidityUsd: Double?,
    val isNative: Boolean,
    val priced: Boolean,
)

data class WalletScan(
    val owner: String,
    val holdings: List<Holding>,
    val totalValueUsd: Double?,
    val fetchedAt: Instant,
    val seekerGenesisMints: List<String>,
    val unpricedCount: Int,
    val notes: List<String>,
    val usesCoingecko: Boolean,
)

class WalletRepository(
    private val cg: CoinGeckoApi,
    private val rpc: SolanaRpc,
) {
    suspend fun scan(owner: String): WalletScan = coroutineScope {
        val notes = mutableListOf<String>()
        var cgError: ApiException? = null
        val cgBalances = async {
            try {
                cg.walletBalances(owner)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (e.kind == ApiException.Kind.NOT_CONFIGURED) throw e
                cgError = e
                null
            }
        }
        val chainBalances = async {
            try {
                rpc.getTokenBalances(owner)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }
        val solLamports = async { runCatching { rpc.getBalanceLamports(owner) }.getOrNull() }

        val cgResult = cgBalances.await()
        val chainRaw = chainBalances.await()
        if (cgResult == null && chainRaw == null) {
            throw cgError ?: ApiException(ApiException.Kind.SERVER, message = "Wallet data unavailable")
        }
        if (chainRaw == null) notes += "Couldn't cross-check with the Solana network right now; showing Coingecko's view of this wallet."
        val chain = chainRaw.orEmpty().filter { it.amountRaw > BigInteger.ZERO }

        val holdings = mutableMapOf<String, Holding>()
        cgResult?.holdings?.forEach { h ->
            val native = h.tokenType == "native"
            val mint = if (native) SolanaAddress.WRAPPED_SOL else h.mint
            holdings[mint] = Holding(
                mint = mint,
                symbol = h.symbol,
                name = h.name,
                imageUrl = null,
                balance = h.balance ?: 0.0,
                priceUsd = h.priceUsd,
                valueUsd = h.valueUsd,
                change24hPercent = h.change24hPercent,
                liquidityUsd = h.totalReserveUsd,
                isNative = native,
                priced = h.priceUsd != null,
            )
        }

        val lamports = solLamports.await()
        if (lamports != null && lamports > 0 && holdings.values.none { it.isNative }) {
            holdings[SolanaAddress.WRAPPED_SOL] = Holding(
                SolanaAddress.WRAPPED_SOL, "SOL", "Solana", null, lamports / 1e9, null, null, null, null,
                isNative = true, priced = false,
            )
        }

        val missing = chain.filter { it.mint !in holdings }
        var pricedByCoingecko = false
        if (missing.isNotEmpty()) {
            val prices = runCatching { cg.simplePrices(missing.map { it.mint }.take(60)) }.getOrDefault(emptyMap())
            pricedByCoingecko = prices.isNotEmpty()
            missing.forEach { b ->
                val p = prices[b.mint]
                val price = p?.priceUsd
                holdings[b.mint] = Holding(
                    mint = b.mint,
                    symbol = null,
                    name = null,
                    imageUrl = null,
                    balance = b.uiAmount,
                    priceUsd = price,
                    valueUsd = price?.let { it * b.uiAmount },
                    change24hPercent = p?.change24hPercent,
                    liquidityUsd = p?.totalReserveUsd,
                    isNative = false,
                    priced = price != null,
                )
            }
        }

        if (cgResult == null) {
            notes += if (pricedByCoingecko) {
                "Coingecko's wallet view is unavailable right now; showing on-chain balances priced by Coingecko."
            } else {
                "Coingecko is unavailable right now; showing on-chain balances without prices."
            }
        }

        val sgtMints = runCatching {
            val t22 = chain.filter { it.programId == SolanaAddress.TOKEN_2022_PROGRAM }.map { it.mint }
            if (t22.isEmpty()) emptyList()
            else rpc.getMultipleAccounts(t22).mapNotNull { (mint, account) ->
                mint.takeIf { SeekerGenesis.isSeekerGenesisMint(account.first, account.second) }
            }
        }.getOrDefault(emptyList())

        val sorted = holdings.values.sortedWith(
            compareByDescending<Holding> { it.isNative }.thenByDescending { it.valueUsd ?: -1.0 },
        )
        WalletScan(
            owner = owner,
            holdings = sorted,
            totalValueUsd = cgResult?.totalValueUsd ?: sorted.mapNotNull { it.valueUsd }.takeIf { it.isNotEmpty() }?.sum(),
            fetchedAt = Instant.now(),
            seekerGenesisMints = sgtMints,
            unpricedCount = sorted.count { !it.priced && !it.isNative },
            notes = notes,
            usesCoingecko = cgResult != null || pricedByCoingecko,
        )
    }
}
