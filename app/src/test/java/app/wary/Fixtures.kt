package app.wary

import app.wary.data.net.AppJson
import app.wary.data.net.arr
import app.wary.data.net.asObject
import app.wary.data.net.obj
import app.wary.data.net.str
import app.wary.solana.MintAccount
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant
import java.util.Base64

object Fixtures {
    val CAPTURED_AT: Instant = Instant.parse("2026-12-05T06:00:00Z")

    fun text(path: String): String {
        val url = javaClass.classLoader!!.getResource("fixtures/$path") ?: error("Missing fixture $path")
        return url.readText(Charsets.UTF_8)
    }

    fun json(path: String): JsonElement = AppJson.parseToJsonElement(text(path))

    fun mint(path: String): MintAccount {
        val root = json(path).asObject()!!
        val rpc = root.obj("result")?.takeIf { it.containsKey("result") }?.obj("result") ?: root.obj("result")!!
        val value = when (val v = rpc["value"]) {
            is JsonObject -> v
            else -> rpc.arr("value")!!.first().asObject()!!
        }
        val data = (value.arr("data")!!.first() as JsonPrimitive).content
        val owner = value.str("owner")!!
        return MintAccount.decode(Base64.getDecoder().decode(data), owner) ?: error("Not a mint: $path")
    }

    fun rawMintData(path: String): Pair<ByteArray, String> {
        val root = json(path).asObject()!!
        val rpc = root.obj("result")?.takeIf { it.containsKey("result") }?.obj("result") ?: root.obj("result")!!
        val value = when (val v = rpc["value"]) {
            is JsonObject -> v
            else -> rpc.arr("value")!!.first().asObject()!!
        }
        return Base64.getDecoder().decode((value.arr("data")!!.first() as JsonPrimitive).content) to value.str("owner")!!
    }
}
