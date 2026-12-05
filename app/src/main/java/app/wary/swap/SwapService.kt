package app.wary.swap

import androidx.activity.ComponentActivity
import app.wary.core.Format
import app.wary.core.SolanaAddress
import app.wary.core.awaitForeground
import app.wary.data.cg.CoinGeckoApi
import app.wary.data.net.ApiException
import app.wary.risk.CheckStatus
import app.wary.solana.SolanaRpc
import app.wary.wallet.WalletConnection
import kotlinx.coroutines.delay
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import java.time.Instant
import java.util.Base64
import kotlin.math.abs

enum class SwapSide { BUY, SELL }

data class PriceCheck(
    val valueInUsd: Double?,
    val valueOutUsd: Double?,
    val gapPercent: Double?,
    val status: CheckStatus,
    val message: String,
)

data class SwapQuote(
    val side: SwapSide,
    val tokenMint: String,
    val tokenSymbol: String,
    val inputMint: String,
    val outputMint: String,
    val inAmountRaw: BigInteger,
    val outAmountRaw: BigInteger,
    val inUi: Double,
    val outUi: Double,
    val minOutUi: Double?,
    val priceImpactPercent: Double?,
    val routeLabels: List<String>,
    val router: String?,
    val feeBps: Int?,
    val priceCheck: PriceCheck,
    val fetchedAt: Instant,
)

sealed interface SwapOutcome {
    val signature: String

    data class Landed(override val signature: String, val outUi: Double?) : SwapOutcome

    data class Confirmed(override val signature: String) : SwapOutcome

    data class Pending(override val signature: String) : SwapOutcome
}

class SwapException(message: String, val cancelled: Boolean = false) : Exception(message)

class SwapService(
    private val jupiter: JupiterApi,
    private val cg: CoinGeckoApi,
    private val rpc: SolanaRpc,
) {
    suspend fun quote(side: SwapSide, tokenMint: String, tokenSymbol: String, tokenDecimals: Int, amountUi: Double): SwapQuote {
        require(amountUi > 0) { "Enter an amount" }
        val (inputMint, outputMint) = mints(side, tokenMint)
        val inDecimals = if (side == SwapSide.BUY) SOL_DECIMALS else tokenDecimals
        val outDecimals = if (side == SwapSide.BUY) tokenDecimals else SOL_DECIMALS
        val amountRaw = toRaw(amountUi, inDecimals)
        val order = try {
            jupiter.order(inputMint, outputMint, amountRaw, taker = null)
        } catch (e: ApiException) {
            throw SwapException(jupiterMessage(e))
        }
        if (order.outAmount <= BigInteger.ZERO) throw SwapException(order.errorMessage ?: "Jupiter found no route for this token.")
        val inUi = fromRaw(order.inAmount, inDecimals)
        val outUi = fromRaw(order.outAmount, outDecimals)

        val prices = runCatching { cg.simplePrices(listOf(inputMint, outputMint)) }.getOrDefault(emptyMap())
        val inPrice = prices[inputMint]?.priceUsd
        val outPrice = prices[outputMint]?.priceUsd
        return SwapQuote(
            side = side,
            tokenMint = tokenMint,
            tokenSymbol = tokenSymbol,
            inputMint = inputMint,
            outputMint = outputMint,
            inAmountRaw = order.inAmount,
            outAmountRaw = order.outAmount,
            inUi = inUi,
            outUi = outUi,
            minOutUi = order.otherAmountThreshold?.let { fromRaw(it, outDecimals) },
            priceImpactPercent = order.priceImpactPercent,
            routeLabels = order.routeLabels,
            router = order.router,
            feeBps = order.feeBps,
            priceCheck = priceCheck(inUi, outUi, inPrice, outPrice, order.priceImpactPercent),
            fetchedAt = Instant.now(),
        )
    }

    suspend fun execute(activity: ComponentActivity, wallet: WalletConnection, quote: SwapQuote): SwapOutcome {
        val auth = wallet.authorization.value ?: throw SwapException("Connect a wallet first.")
        val owner = auth.accounts.first().address
        checkFunds(owner, quote)
        // MWA 2.0 makes signTransactions optional. Jupiter's V2 flow needs it (Jupiter lands the transaction via
        // /execute); otherwise use a V1 transaction the wallet can sign and send itself.
        val canSignOnly = auth.capabilities.features.any { it == "solana:signTransactions" }
        return if (canSignOnly) executeV2(activity, wallet, owner, quote) else executeV1(activity, wallet, owner, quote)
    }

    private suspend fun executeV2(activity: ComponentActivity, wallet: WalletConnection, owner: String, quote: SwapQuote): SwapOutcome {
        val order = try {
            jupiter.order(quote.inputMint, quote.outputMint, quote.inAmountRaw, taker = owner)
        } catch (e: ApiException) {
            throw SwapException(jupiterMessage(e))
        }
        val tx = order.transaction ?: throw SwapException(friendlyOrderError(order.errorMessage))
        val requestId = order.requestId ?: throw SwapException("Jupiter did not return a request id.")
        val signed = wallet.signOnly(activity, listOf(Base64.getDecoder().decode(tx))).getOrElse { throw walletFailure(it) }.single()
        awaitForeground()
        val result = jupiter.execute(Base64.getEncoder().encodeToString(signed), requestId)
        if (result.success) {
            val outDecimals = if (quote.side == SwapSide.BUY) null else SOL_DECIMALS
            return SwapOutcome.Landed(result.signature!!, result.outputAmountResult?.let { raw -> outDecimals?.let { fromRaw(raw, it) } })
        }
        throw SwapException("Swap failed: ${result.error ?: result.status ?: "unknown error"}${result.code?.let { " (code $it)" } ?: ""}")
    }

    private suspend fun executeV1(activity: ComponentActivity, wallet: WalletConnection, owner: String, quote: SwapQuote): SwapOutcome {
        val swap = try {
            jupiter.legacySwap(quote.inputMint, quote.outputMint, quote.inAmountRaw, owner)
        } catch (e: ApiException) {
            throw SwapException(jupiterMessage(e))
        }
        val signature = wallet.signAndSend(activity, listOf(Base64.getDecoder().decode(swap.transaction)))
            .getOrElse { throw walletFailure(it) }.single()
        awaitForeground()
        repeat(30) {
            delay(2_000)
            val status = runCatching { rpc.getSignatureStatus(signature) }.getOrNull()
            if (status?.err != null) throw SwapException("The transaction failed on chain. Signature: $signature")
            if (status?.confirmationStatus == "confirmed" || status?.confirmationStatus == "finalized") {
                return SwapOutcome.Confirmed(signature)
            }
        }
        return SwapOutcome.Pending(signature)
    }

    private suspend fun checkFunds(owner: String, quote: SwapQuote) {
        val lamports = runCatching { rpc.getBalanceLamports(owner) }.getOrNull() ?: return
        val sol = lamports / 1e9
        val needed = (if (quote.side == SwapSide.BUY) quote.inUi else 0.0) + FEE_BUFFER_SOL
        if (sol < needed) {
            throw SwapException(
                "Not enough SOL: this wallet has ${Format.amount(sol)} SOL; the swap needs about ${Format.amount(needed)} SOL including network fees.",
            )
        }
    }

    suspend fun tokenBalance(owner: String, mint: String): Double =
        rpc.getTokenBalances(owner).filter { it.mint == mint }.sumOf { it.uiAmount }

    suspend fun solBalance(owner: String): Double = rpc.getBalanceLamports(owner) / 1e9

    private fun walletFailure(error: Throwable): SwapException {
        val walletError = error as? WalletConnection.WalletError
        return SwapException(error.message ?: "Wallet error", cancelled = walletError?.isCancellation == true)
    }

    companion object {
        const val SOL_DECIMALS = 9

        // Network and priority fees plus rent for a new token account (about 0.00204 SOL).
        const val FEE_BUFFER_SOL = 0.006

        // Judgment bands (docs/verdict-rules.md). Jupiter's /order fee is 0-10 bps (50 bps for tokens under a day
        // old), so most of a larger gap is price impact or a stale price.
        const val GAP_OK = -2.0
        const val GAP_BAD = -8.0
        const val IMPACT_WARN = 2.0
        const val IMPACT_BAD = 10.0

        fun mints(side: SwapSide, tokenMint: String): Pair<String, String> =
            if (side == SwapSide.BUY) SolanaAddress.WRAPPED_SOL to tokenMint else tokenMint to SolanaAddress.WRAPPED_SOL

        fun toRaw(amount: Double, decimals: Int): BigInteger =
            BigDecimal(amount).movePointRight(decimals).setScale(0, RoundingMode.DOWN).toBigInteger()

        fun fromRaw(raw: BigInteger, decimals: Int): Double = BigDecimal(raw).movePointLeft(decimals).toDouble()

        fun priceCheck(inUi: Double, outUi: Double, inPrice: Double?, outPrice: Double?, impact: Double?): PriceCheck {
            val valueIn = inPrice?.let { it * inUi }
            val valueOut = outPrice?.let { it * outUi }
            val gap = if (valueIn != null && valueOut != null && valueIn > 0) (valueOut / valueIn - 1) * 100 else null
            val impactAbs = abs(impact ?: 0.0)
            val (status, message) = when {
                gap != null && gap <= GAP_BAD ->
                    CheckStatus.FAIL to "You'd receive ${Format.percent(-gap, 1)} less value than Coingecko's market price. Liquidity is too thin for this size, or the price is being moved."
                impactAbs >= IMPACT_BAD ->
                    CheckStatus.FAIL to "This swap moves the price ${Format.percent(impactAbs, 1)}. Liquidity is too thin for this size."
                gap != null && gap < GAP_OK ->
                    CheckStatus.WARN to "You'd receive ${Format.percent(-gap, 1)} less value than Coingecko's market price (fees and price impact). Consider a smaller amount."
                impactAbs >= IMPACT_WARN ->
                    CheckStatus.WARN to "This swap moves the price ${Format.percent(impactAbs, 1)}. Consider a smaller amount."
                gap == null -> CheckStatus.UNKNOWN to "Coingecko has no current price for one side of this swap, so the quote can't be cross-checked."
                gap > 5 -> CheckStatus.INFO to "The quote is ${Format.percent(gap, 1)} better than Coingecko's last price; the price may be moving fast."
                else -> CheckStatus.PASS to "In line with Coingecko's market price (${Format.percentSigned(gap, 1)})."
            }
            return PriceCheck(valueIn, valueOut, gap, status, message)
        }

        private fun friendlyOrderError(message: String?): String = when {
            message == null -> "Jupiter could not build this swap."
            message.contains("insufficient", ignoreCase = true) ->
                "Not enough balance in this wallet for this swap and its fees."
            else -> "Jupiter could not build this swap: $message"
        }

        private fun jupiterMessage(e: ApiException): String {
            val raw = e.message.orEmpty()
            return when {
                e.kind == ApiException.Kind.RATE_LIMITED -> "Jupiter is rate limiting requests. Wait a few seconds and try again."
                raw.contains("not tradable", true) || raw.contains("TOKEN_NOT_TRADABLE") -> "Jupiter can't trade this token."
                raw.contains("No routes", true) || raw.contains("NO_ROUTES") -> "No route found: this token has no liquid market on Jupiter."
                raw.contains("not a valid token mint", true) -> "Jupiter doesn't recognise this token."
                else -> e.userMessage
            }
        }
    }
}
