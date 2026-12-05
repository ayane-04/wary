package app.wary.solana

import app.wary.core.SolanaAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder

// Port of @solana-mobile/skr-genesis-token src/decode.ts. The result only drives a badge; entitlements
// would need server-side Sign-In With Solana verification (Solana Mobile seeker-genesis-token guide).
object SeekerGenesis {
    const val SGT_GROUP_ADDRESS = "GT22s89nU4iWFkNXj1Bw6uYhJJWDRPpShHt4Bk8f99Te"

    private const val ACCOUNT_TYPE_OFFSET = 165
    private const val ACCOUNT_TYPE_MINT: Byte = 1
    private const val EXTENSIONS_OFFSET = 166
    private const val HEADER = 4
    private const val TYPE_METADATA_POINTER = 18
    private const val TYPE_TOKEN_GROUP_MEMBER = 23
    private const val METADATA_POINTER_LENGTH = 64
    private const val TOKEN_GROUP_MEMBER_LENGTH = 72

    data class Decoded(val group: String, val memberNumber: Long, val metadataAddress: String)

    fun isSeekerGenesisMint(data: ByteArray, owner: String): Boolean =
        owner == SolanaAddress.TOKEN_2022_PROGRAM && decode(data) != null

    fun decode(data: ByteArray): Decoded? {
        if (data.size < EXTENSIONS_OFFSET || data[ACCOUNT_TYPE_OFFSET] != ACCOUNT_TYPE_MINT) return null
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        var group: String? = null
        var memberNumber: Long? = null
        var metadataAddress: String? = null
        var offset = EXTENSIONS_OFFSET
        while (offset + HEADER <= data.size) {
            val type = buf.getShort(offset).toInt() and 0xFFFF
            val length = buf.getShort(offset + 2).toInt() and 0xFFFF
            val start = offset + HEADER
            val end = start + length
            if (type == 0 || end > data.size) break
            if (type == TYPE_METADATA_POINTER && length == METADATA_POINTER_LENGTH) {
                metadataAddress = SolanaAddress.encode(data.copyOfRange(start + 32, start + 64))
            } else if (type == TYPE_TOKEN_GROUP_MEMBER && length == TOKEN_GROUP_MEMBER_LENGTH) {
                group = SolanaAddress.encode(data.copyOfRange(start + 32, start + 64))
                memberNumber = buf.getLong(start + 64)
            }
            offset = end
        }
        if (group != SGT_GROUP_ADDRESS || metadataAddress != SGT_GROUP_ADDRESS || memberNumber == null) return null
        return Decoded(group, memberNumber, metadataAddress)
    }
}
