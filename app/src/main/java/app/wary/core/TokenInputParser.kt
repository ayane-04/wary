package app.wary.core

import java.net.URI
import java.net.URLDecoder

object TokenInputParser {
    enum class Kind {
        TOKEN,

        POOL,

        UNKNOWN,
    }

    data class Candidate(val address: String, val kind: Kind, val source: String)

    data class Parsed(
        val candidates: List<Candidate>,
        val coingeckoId: String? = null,
        val searchTerm: String? = null,
    ) {
        val isEmpty: Boolean get() = candidates.isEmpty() && coingeckoId == null && searchTerm == null
    }

    private val ADDRESS_IN_TEXT = Regex("(?<![1-9A-HJ-NP-Za-km-z])[1-9A-HJ-NP-Za-km-z]{32,44}(?![1-9A-HJ-NP-Za-km-z])")
    private val URL_IN_TEXT = Regex("""(?i)\b(?:https?://|www\.)[^\s<>"'()\[\]]+""")
    private val SOLANA_PAY = Regex("""(?i)\bsolana:[^\s<>"']+""")
    private val CASHTAG = Regex("""(?<![\w$])\$([A-Za-z][A-Za-z0-9_]{0,14})\b""")
    private val PLAIN_WORD = Regex("""^[A-Za-z][A-Za-z0-9 ._-]{0,29}$""")

    private val IGNORED = setOf(
        "11111111111111111111111111111111",
        SolanaAddress.TOKEN_PROGRAM,
        SolanaAddress.TOKEN_2022_PROGRAM,
        "ATokenGPvbdGVxr1b2hvZbsiqW5xWH25efTNsLJA8knL",
        "ComputeBudget111111111111111111111111111111",
        "MemoSq4gqABAXKb96qnH8TysNcWxMyWCqXgDLGmfcHr",
        "JUP6LkbZbjS1jKKwapdHNy74zcZ3tLUZoi5QNyVTaV4",
    )

    fun parse(raw: String?): Parsed {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return Parsed(emptyList())

        val found = LinkedHashMap<String, Candidate>()
        fun add(address: String, kind: Kind, source: String) {
            val clean = address.trim()
            if (clean in IGNORED || !SolanaAddress.isValid(clean)) return
            val existing = found[clean]
            if (existing == null || (existing.kind == Kind.UNKNOWN && kind != Kind.UNKNOWN)) {
                found[clean] = Candidate(clean, kind, source)
            }
        }

        var coingeckoId: String? = null

        SOLANA_PAY.findAll(text).forEach { match ->
            val uri = match.value
            val query = uri.substringAfter('?', "")
            queryParams(query)["spl-token"]?.let { add(it, Kind.TOKEN, "Solana Pay") }
        }

        URL_IN_TEXT.findAll(text).forEach { match ->
            val link = match.value.trimEnd('.', ',', ';', ':', '!', '?')
            val parsedLink = parseLink(link) ?: return@forEach
            parsedLink.coingeckoId?.let { if (coingeckoId == null) coingeckoId = it }
            parsedLink.candidates.forEach { add(it.address, it.kind, it.source) }
        }

        val withoutLinks = URL_IN_TEXT.replace(SOLANA_PAY.replace(text, " "), " ")
        ADDRESS_IN_TEXT.findAll(withoutLinks).forEach { add(it.value, Kind.UNKNOWN, "text") }

        val candidates = found.values.toList()
        if (candidates.isNotEmpty() || coingeckoId != null) {
            return Parsed(candidates, coingeckoId)
        }

        val cashtag = CASHTAG.find(text)?.groupValues?.get(1)
        val term = when {
            cashtag != null -> cashtag
            PLAIN_WORD.matches(text) -> text
            else -> null
        }
        return Parsed(emptyList(), searchTerm = term)
    }

    private class LinkResult(val candidates: List<Candidate>, val coingeckoId: String? = null)

    private fun parseLink(link: String): LinkResult? {
        val normalized = if (link.startsWith("www.", ignoreCase = true)) "https://$link" else link
        val uri = runCatching { URI(normalized) }.getOrNull() ?: return null
        val host = uri.host?.lowercase()?.removePrefix("www.")?.removePrefix("m.") ?: return null
        val segments = uri.rawPath.orEmpty().split('/').filter { it.isNotBlank() }.map { decode(it) }
        val params = queryParams(uri.rawQuery.orEmpty())
        val out = mutableListOf<Candidate>()
        fun token(value: String?, source: String) = value?.let { out += Candidate(it, Kind.TOKEN, source) }
        fun pool(value: String?, source: String) = value?.let { out += Candidate(it, Kind.POOL, source) }
        fun unknown(value: String?, source: String) = value?.let { out += Candidate(it, Kind.UNKNOWN, source) }
        fun segmentAfter(marker: String): String? =
            segments.indexOfFirst { it.equals(marker, ignoreCase = true) }.takeIf { it >= 0 }
                ?.let { segments.getOrNull(it + 1) }

        when {
            host == "pump.fun" || host.endsWith(".pump.fun") ->
                token(segmentAfter("coin") ?: segments.lastOrNull(), "pump.fun")

            host == "dexscreener.com" ->
                if (segments.firstOrNull().equals("solana", ignoreCase = true)) unknown(segments.getOrNull(1), "DEX Screener")

            host == "birdeye.so" ->
                token(segmentAfter("token"), "Birdeye")

            host == "solscan.io" -> when {
                segmentAfter("token") != null -> token(segmentAfter("token"), "Solscan")
                else -> unknown(segmentAfter("account"), "Solscan")
            }

            host == "explorer.solana.com" || host == "solana.fm" || host == "orbmarkets.io" ->
                unknown(segmentAfter("address") ?: segmentAfter("token"), "explorer")

            host == "jup.ag" || host.endsWith(".jup.ag") -> {
                token(params["buy"] ?: params["outputMint"], "Jupiter")
                segmentAfter("tokens")?.let { token(it, "Jupiter") }
                segmentAfter("swap")?.let { pair ->
                    pair.split('-').forEach { side -> if (SolanaAddress.isValid(side)) token(side, "Jupiter") }
                }
            }

            host == "raydium.io" || host.endsWith(".raydium.io") ->
                token(params["outputMint"] ?: params["outputCurrency"], "Raydium")

            host == "geckoterminal.com" -> when {
                segmentAfter("pools") != null -> pool(segmentAfter("pools"), "GeckoTerminal")
                else -> token(segmentAfter("tokens"), "GeckoTerminal")
            }

            host == "coingecko.com" -> {
                val id = segmentAfter("coins")
                if (id != null && id.matches(Regex("[a-z0-9-]{1,100}"))) return LinkResult(emptyList(), id)
            }

            host == "gmgn.ai" ->
                token(segmentAfter("token")?.substringAfterLast('_'), "GMGN")

            host == "photon-sol.tinyastro.io" ->
                pool(segmentAfter("lp"), "Photon")

            host == "axiom.trade" ->
                unknown(segmentAfter("meme"), "Axiom")
        }

        if (out.isEmpty()) {
            (segments + params.values).forEach { part ->
                ADDRESS_IN_TEXT.findAll(part).forEach { unknown(it.value, host) }
            }
        }
        return LinkResult(out)
    }

    private fun queryParams(query: String): Map<String, String> =
        query.split('&').mapNotNull { pair ->
            val key = pair.substringBefore('=', "").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            decode(key) to decode(pair.substringAfter('=', ""))
        }.toMap()

    private fun decode(value: String): String =
        runCatching { URLDecoder.decode(value, Charsets.UTF_8.name()) }.getOrDefault(value)
}
