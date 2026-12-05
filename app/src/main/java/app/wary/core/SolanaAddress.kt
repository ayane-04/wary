package app.wary.core

import com.funkatronics.encoders.Base58

object SolanaAddress {
    private val BASE58_KEY = Regex("^[1-9A-HJ-NP-Za-km-z]{32,44}$")

    const val WRAPPED_SOL = "So11111111111111111111111111111111111111112"
    const val USDC = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
    const val TOKEN_PROGRAM = "TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA"
    const val TOKEN_2022_PROGRAM = "TokenzQdBNbLqP5VEhdkAS6EPFLC1PHnBqCXEpPxuEb"

    fun isValid(candidate: String): Boolean {
        if (!BASE58_KEY.matches(candidate)) return false
        return runCatching { Base58.decode(candidate).size == 32 }.getOrDefault(false)
    }

    fun decode(address: String): ByteArray = Base58.decode(address)

    fun encode(bytes: ByteArray): String = Base58.encodeToString(bytes)

    fun short(address: String, head: Int = 4, tail: Int = 4): String =
        if (address.length <= head + tail + 1) address else "${address.take(head)}…${address.takeLast(tail)}"
}
