package app.wary.solana

import app.wary.core.SolanaAddress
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
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.math.BigInteger
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger

class SolanaRpc(
    private val http: Http,
    private val endpoints: List<String>,
) {
    private val ids = AtomicInteger(1)

    data class TokenBalance(
        val mint: String,
        val tokenAccount: String,
        val programId: String,
        val amountRaw: BigInteger,
        val decimals: Int,
        val uiAmount: Double,
        val frozen: Boolean,
    )

    data class SignatureStatus(val confirmationStatus: String?, val err: JsonElement?, val slot: Long?)

    suspend fun call(method: String, params: JsonArray): JsonElement {
        require(endpoints.isNotEmpty()) { "No RPC endpoints configured" }
        var lastError: ApiException? = null
        for ((attempt, endpoint) in endpoints.withIndex()) {
            val body = buildJsonObject {
                put("jsonrpc", "2.0")
                put("id", ids.getAndIncrement())
                put("method", method)
                put("params", params)
            }
            try {
                val response = http.postJson(endpoint, AppJson.encodeToString(JsonObject.serializer(), body)).asObject()
                    ?: throw ApiException(ApiException.Kind.BAD_RESPONSE, message = "Empty RPC response")
                response.obj("error")?.let { error ->
                    val code = error.int("code")
                    val message = error.str("message") ?: "RPC error"
                    val kind = when (code) {
                        429, -32005 -> ApiException.Kind.RATE_LIMITED
                        // -32010: some public nodes exclude the token programs from secondary indexes.
                        -32010, -32004, -32007, -32009, -32014, -32016, -32603 -> ApiException.Kind.SERVER
                        else -> ApiException.Kind.CLIENT
                    }
                    throw ApiException(kind, code, "RPC $method: $message")
                }
                return response["result"] ?: JsonNull
            } catch (e: ApiException) {
                lastError = e
                if (e.kind !in FAILOVER_KINDS) throw e
                if (attempt < endpoints.lastIndex) delay(250L * (attempt + 1))
            }
        }
        throw lastError ?: ApiException(ApiException.Kind.SERVER, message = "All RPC endpoints failed")
    }

    suspend fun getBalanceLamports(owner: String): Long {
        val result = call("getBalance", buildJsonArray { add(JsonPrimitive(owner)); add(commitment()) })
        return result.asObject().lng("value") ?: 0L
    }

    suspend fun getTokenBalances(owner: String): List<TokenBalance> =
        listOf(SolanaAddress.TOKEN_PROGRAM, SolanaAddress.TOKEN_2022_PROGRAM).flatMap { program ->
            val params = buildJsonArray {
                add(JsonPrimitive(owner))
                add(buildJsonObject { put("programId", program) })
                add(buildJsonObject { put("encoding", "jsonParsed"); put("commitment", "confirmed") })
            }
            call("getTokenAccountsByOwner", params).asObject().arr("value").objects().mapNotNull { item ->
                val info = item.obj("account").obj("data").obj("parsed").obj("info") ?: return@mapNotNull null
                val amount = info.obj("tokenAmount") ?: return@mapNotNull null
                TokenBalance(
                    mint = info.str("mint") ?: return@mapNotNull null,
                    tokenAccount = item.str("pubkey") ?: "",
                    programId = program,
                    amountRaw = amount.str("amount")?.toBigIntegerOrNull() ?: BigInteger.ZERO,
                    decimals = amount.int("decimals") ?: 0,
                    uiAmount = amount.dbl("uiAmount") ?: amount.str("uiAmountString")?.toDoubleOrNull() ?: 0.0,
                    frozen = info.str("state") == "frozen",
                )
            }
        }

    suspend fun getMultipleAccounts(addresses: List<String>): Map<String, Pair<ByteArray, String>> {
        val out = mutableMapOf<String, Pair<ByteArray, String>>()
        addresses.distinct().chunked(100).forEach { chunk ->
            val params = buildJsonArray {
                add(JsonArray(chunk.map { JsonPrimitive(it) }))
                add(buildJsonObject { put("encoding", "base64"); put("commitment", "confirmed") })
            }
            val values = call("getMultipleAccounts", params).asObject().arr("value") ?: return@forEach
            chunk.forEachIndexed { i, address ->
                val account = values.getOrNull(i) as? JsonObject ?: return@forEachIndexed
                val data = (account["data"] as? JsonArray)?.firstOrNull() as? JsonPrimitive ?: return@forEachIndexed
                val owner = account.str("owner") ?: return@forEachIndexed
                out[address] = Base64.getDecoder().decode(data.content) to owner
            }
        }
        return out
    }

    suspend fun getMint(mint: String): MintAccount? {
        val (data, owner) = getMultipleAccounts(listOf(mint))[mint] ?: return null
        if (owner != SolanaAddress.TOKEN_PROGRAM && owner != SolanaAddress.TOKEN_2022_PROGRAM) return null
        return MintAccount.decode(data, owner)
    }

    suspend fun getSignatureStatus(signature: String): SignatureStatus? {
        val params = buildJsonArray {
            add(JsonArray(listOf(JsonPrimitive(signature))))
            add(buildJsonObject { put("searchTransactionHistory", true) })
        }
        val status = call("getSignatureStatuses", params).asObject().arr("value")?.firstOrNull() as? JsonObject ?: return null
        return SignatureStatus(status.str("confirmationStatus"), status["err"]?.takeUnless { it is JsonNull }, status.lng("slot"))
    }

    private fun commitment() = buildJsonObject { put("commitment", "confirmed") }

    private companion object {
        val FAILOVER_KINDS = setOf(
            ApiException.Kind.RATE_LIMITED, ApiException.Kind.SERVER,
            ApiException.Kind.TIMEOUT, ApiException.Kind.OFFLINE, ApiException.Kind.BAD_RESPONSE,
        )
    }
}
