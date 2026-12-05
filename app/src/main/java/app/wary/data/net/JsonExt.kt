package app.wary.data.net

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

// Coingecko's onchain endpoints send most numbers as strings, sometimes as numbers or null; readers accept all.
fun JsonElement?.asObject(): JsonObject? = this as? JsonObject

fun JsonElement?.asArray(): JsonArray? = this as? JsonArray

fun JsonObject?.obj(key: String): JsonObject? = this?.get(key) as? JsonObject

fun JsonObject?.arr(key: String): JsonArray? = this?.get(key) as? JsonArray

fun JsonObject?.str(key: String): String? {
    val p = this?.get(key) as? JsonPrimitive ?: return null
    if (p is JsonNull) return null
    return p.content.takeIf { it.isNotEmpty() && it != "null" }
}

// Token names and symbols are picked by whoever launches the token, and Bidi_Control characters can make one
// display as another (UTS #55 1.2.3, "Spoofing using bidirectional reordering"). Solana new pools use them.
fun JsonObject?.label(key: String): String? =
    str(key)?.filterNot { it.isBidiControl() }?.trim()?.takeIf { it.isNotEmpty() }

private fun Char.isBidiControl(): Boolean =
    this == '\u061C' || this in '\u200E'..'\u200F' || this in '\u202A'..'\u202E' || this in '\u2066'..'\u2069'

fun JsonObject?.dbl(key: String): Double? = this?.get(key).toDoubleOrNull()

fun JsonObject?.lng(key: String): Long? = this?.get(key).toDoubleOrNull()?.toLong()

fun JsonObject?.int(key: String): Int? = this?.get(key).toDoubleOrNull()?.toInt()

fun JsonObject?.bool(key: String): Boolean? {
    val p = this?.get(key) as? JsonPrimitive ?: return null
    if (p is JsonNull) return null
    return when (p.content.lowercase()) {
        "true" -> true
        "false" -> false
        else -> null
    }
}

fun JsonElement?.toDoubleOrNull(): Double? {
    val p = this as? JsonPrimitive ?: return null
    if (p is JsonNull) return null
    return p.content.toDoubleOrNull()?.takeIf { !it.isNaN() && !it.isInfinite() }
}

fun JsonObject?.instant(key: String): Instant? = parseInstant(str(key))

fun parseInstant(value: String?): Instant? {
    if (value.isNullOrBlank()) return null
    value.toLongOrNull()?.let { n ->
        return if (n > 100_000_000_000L) Instant.ofEpochMilli(n) else Instant.ofEpochSecond(n)
    }
    return try {
        OffsetDateTime.parse(value).toInstant()
    } catch (_: DateTimeParseException) {
        try {
            Instant.parse(value)
        } catch (_: DateTimeParseException) {
            null
        }
    }
}

fun JsonArray?.objects(): List<JsonObject> = this?.mapNotNull { it as? JsonObject }.orEmpty()

fun JsonArray?.strings(): List<String> = this?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p !is JsonNull }?.content }.orEmpty()
