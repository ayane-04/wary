package app.wary.risk

import app.wary.solana.MintAccount

// Keyed by mint, never by symbol: scams copy tickers. Authorities were checked on-chain on 2026-12-05.
object KnownIssuers {
    data class Issuer(val symbol: String, val issuer: String, val kind: String)

    private val byMint: Map<String, Issuer> = mapOf(
        "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v" to Issuer("USDC", "Circle", "regulated stablecoin"),
        "HzwqbKZw8HxMN6bF2yFZNrht3c2iXXzpKcFu7uBEDKtr" to Issuer("EURC", "Circle", "regulated stablecoin"),
        "Es9vMFrzaCERmJfrF4H2FYD4KCoNkY11McCe8BenwNYB" to Issuer("USDT", "Tether", "stablecoin"),
        "2b1kV6DkPAnxd5ixfnxCpjxmKwqjjaYmCZfHsFu24GXo" to Issuer("PYUSD", "Paxos", "regulated stablecoin"),
        "2u1tszSeqZ3qBWF3uNGPFc8TzMk2tdiwknnRMWGWjGWH" to Issuer("USDG", "Paxos (Global Dollar)", "regulated stablecoin"),
        "J1toso1uCk3RLmjorhTtrVwY9HJ7X8V9yYac6Y7kGCPn" to Issuer("JitoSOL", "the Jito stake pool program", "liquid-staking token"),
        "mSoLzYCxHdYgdzU16g5QSh3i5K3z3KZK7ytfqcJm7So" to Issuer("mSOL", "the Marinade program", "liquid-staking token"),
        "7vfCXTUXx5WJV5JADk17DUJ4ksgau7utNKj4b963voxs" to Issuer("WETH", "the Wormhole bridge", "bridged asset"),
        "So11111111111111111111111111111111111111112" to Issuer("wSOL", "the Solana runtime", "wrapped native SOL"),
        "SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3" to Issuer("SKR", "Solana Mobile", "Seeker token with staking inflation"),
    )

    fun of(mint: String): Issuer? = byMint[mint]

    // Every xStocks mint checked (TSLAx, NVDAx, SPCXx on 2026-12-05) has these three Backed keys. Coingecko
    // does not tag all of them as tokenized stocks: SPCXx is filed under "space-themed" only.
    private const val XSTOCKS_MINT_AUTHORITY = "7pt9tkctJPK7PPNQJ77GKg8ZffSF6QxoMiCFYHxrtaCj"
    private const val XSTOCKS_FREEZE_AUTHORITY = "JDq14BWvqCRFNu1krb12bcRpbGtJZ1FLEakMw6FdxJNs"
    private const val XSTOCKS_PERMANENT_DELEGATE = "5aMNNLQJwAEeoemTEMkv5NVjqKwvvefRYCQ5Z67HFvEq"

    fun xStock(symbol: String?, mint: MintAccount?): Issuer? =
        if (
            mint?.mintAuthority == XSTOCKS_MINT_AUTHORITY &&
            mint.freezeAuthority == XSTOCKS_FREEZE_AUTHORITY &&
            mint.permanentDelegate == XSTOCKS_PERMANENT_DELEGATE
        ) {
            Issuer(symbol ?: "this token", "Backed (xStocks)", "tokenized stock")
        } else {
            null
        }

    fun tokenizedStock(symbol: String?, categoryIds: List<String>): Issuer? =
        if ("tokenized-stocks" in categoryIds) Issuer(symbol ?: "token", "its stock-token issuer", "tokenized stock") else null
}
