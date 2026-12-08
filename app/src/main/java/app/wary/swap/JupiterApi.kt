package app.wary.swap

import app.wary.data.net.ApiException
import app.wary.data.net.AppJson
import app.wary.data.net.Http
import app.wary.data.net.arr
import app.wary.data.net.asObject
import app.wary.data.net.bool
import app.wary.data.net.dbl
import app.wary.data.net.int
import app.wary.data.net.lng
import app.wary.data.net.obj
import app.wary.data.net.objects
import app.wary.data.net.str
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.math.BigInteger

class JupiterApi(private val http: Http, private val base: String = "https://api.jup.ag") {
    data class Order(
        val inputMint: String,
        val outputMint: String,
        val inAmount: BigInteger,
        val outAmount: BigInteger,
        val otherAmountThreshold: BigInteger?,
        val slippageBps: Int?,
        val priceImpactPercent: Double?,
        val routeLabels: List<String>,
        val router: String?,
        val feeBps: Int?,
        val inUsdValue: Double?,
        val outUsdValue: Double?,
        val requestId: String?,
        val transaction: String?,
        val lastValidBlockHeight: Long?,
        val gasless: Boolean,
        val signatureFeeLamports: Long?,
        val prioritizationFeeLamports: Long?,
        val rentFeeLamports: Long?,
        val errorCode: Int?,
        val errorMessage: String?,
    )

    data class ExecuteResult(
        val status: String?,
        val signature: String?,
        val code: Int?,
        val error: String?,
        val inputAmountResult: BigInteger?,
        val outputAmountResult: BigInteger?,
        val transportError: ApiException.Kind? = null,
    ) {
        val success: Boolean get() = status.equals("Success", ignoreCase = true) && signature != null
    }

    data class LegacySwap(val transaction: String, val lastValidBlockHeight: Long?, val quote: JsonObject)

    suspend fun order(inputMint: String, outputMint: String, amount: BigInteger, taker: String?): Order {
        val url = "$base/swap/v2/order".toHttpUrl().newBuilder()
            .addQueryParameter("inputMint", inputMint)
            .addQueryParameter("outputMint", outputMint)
            .addQueryParameter("amount", amount.toString())
            .apply { if (taker != null) addQueryParameter("taker", taker) }
            .build()
        val o = http.getJson(url.toString()).asObject() ?: throw ApiException(ApiException.Kind.BAD_RESPONSE, message = "Empty Jupiter order")
        return Order(
            inputMint = o.str("inputMint") ?: inputMint,
            outputMint = o.str("outputMint") ?: outputMint,
            inAmount = o.str("inAmount")?.toBigIntegerOrNull() ?: BigInteger.ZERO,
            outAmount = o.str("outAmount")?.toBigIntegerOrNull() ?: BigInteger.ZERO,
            otherAmountThreshold = o.str("otherAmountThreshold")?.toBigIntegerOrNull(),
            slippageBps = o.int("slippageBps"),
            priceImpactPercent = o.dbl("priceImpact") ?: o.dbl("priceImpactPct")?.let { it * 100 },
            routeLabels = o.arr("routePlan").objects().mapNotNull { it.obj("swapInfo").str("label") }.distinct(),
            router = o.str("router"),
            feeBps = o.int("feeBps"),
            inUsdValue = o.dbl("inUsdValue"),
            outUsdValue = o.dbl("outUsdValue"),
            requestId = o.str("requestId"),
            transaction = o.str("transaction")?.takeIf { it.isNotBlank() },
            lastValidBlockHeight = o.lng("lastValidBlockHeight"),
            gasless = o.bool("gasless") ?: false,
            signatureFeeLamports = o.lng("signatureFeeLamports"),
            prioritizationFeeLamports = o.lng("prioritizationFeeLamports"),
            rentFeeLamports = o.lng("rentFeeLamports"),
            errorCode = o.int("errorCode"),
            errorMessage = o.str("errorMessage") ?: o.str("error"),
        )
    }

    suspend fun execute(signedTransactionBase64: String, requestId: String): ExecuteResult {
        val body = buildJsonObject {
            put("signedTransaction", signedTransactionBase64)
            put("requestId", requestId)
        }
        val o = try {
            http.postJson("$base/swap/v2/execute", AppJson.encodeToString(JsonObject.serializer(), body)).asObject()
        } catch (e: ApiException) {
            val error = e.body?.let { runCatching { AppJson.parseToJsonElement(it) }.getOrNull() }.asObject()
            return ExecuteResult(
                status = "Failed",
                signature = error.str("signature"),
                code = error.int("code"),
                error = error.str("error"),
                inputAmountResult = null,
                outputAmountResult = null,
                transportError = e.kind,
            )
        } ?: return ExecuteResult("Failed", null, null, null, null, null, ApiException.Kind.BAD_RESPONSE)
        return ExecuteResult(
            status = o.str("status"),
            signature = o.str("signature"),
            code = o.int("code"),
            error = o.str("error"),
            inputAmountResult = o.str("inputAmountResult")?.toBigIntegerOrNull() ?: o.str("totalInputAmount")?.toBigIntegerOrNull(),
            outputAmountResult = o.str("outputAmountResult")?.toBigIntegerOrNull() ?: o.str("totalOutputAmount")?.toBigIntegerOrNull(),
        )
    }

    suspend fun legacySwap(inputMint: String, outputMint: String, amount: BigInteger, userPublicKey: String): LegacySwap {
        val quoteUrl = "$base/swap/v1/quote".toHttpUrl().newBuilder()
            .addQueryParameter("inputMint", inputMint)
            .addQueryParameter("outputMint", outputMint)
            .addQueryParameter("amount", amount.toString())
            .addQueryParameter("slippageBps", "100")
            .addQueryParameter("restrictIntermediateTokens", "true")
            .build()
        val quote = http.getJson(quoteUrl.toString()).asObject()
            ?: throw ApiException(ApiException.Kind.BAD_RESPONSE, message = "Empty Jupiter quote")
        quote.str("error")?.let { throw ApiException(ApiException.Kind.CLIENT, 400, it) }
        val body = buildJsonObject {
            put("quoteResponse", quote)
            put("userPublicKey", userPublicKey)
            put("wrapAndUnwrapSol", true)
            put("dynamicComputeUnitLimit", true)
            putJsonObject("prioritizationFeeLamports") {
                putJsonObject("priorityLevelWithMaxLamports") {
                    put("maxLamports", 1_000_000)
                    put("priorityLevel", "high")
                }
            }
        }
        val swap = http.postJson("$base/swap/v1/swap", AppJson.encodeToString(JsonObject.serializer(), body)).asObject()
            ?: throw ApiException(ApiException.Kind.BAD_RESPONSE, message = "Empty Jupiter swap")
        val tx = swap.str("swapTransaction") ?: throw ApiException(ApiException.Kind.BAD_RESPONSE, message = swap.str("error") ?: "No swap transaction")
        return LegacySwap(tx, swap.lng("lastValidBlockHeight"), quote)
    }
}
