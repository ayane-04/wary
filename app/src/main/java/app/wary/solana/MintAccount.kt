package app.wary.solana

import app.wary.core.SolanaAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class MintAccount(
    val programId: String,
    val mintAuthority: String?,
    val decimals: Int,
    val freezeAuthority: String?,
    val extensions: Set<ExtensionType>,
    val transferFeeBps: Int? = null,
    val transferFeeConfigAuthority: String? = null,
    val olderTransferFeeBps: Int? = null,
    val permanentDelegate: String? = null,
    val transferHookProgram: String? = null,
    val transferHookAuthority: String? = null,
    val defaultAccountStateFrozen: Boolean = false,
    val mintCloseAuthority: String? = null,
    val pausableAuthority: String? = null,
    val paused: Boolean = false,
) {
    val isToken2022: Boolean get() = programId == SolanaAddress.TOKEN_2022_PROGRAM
    val nonTransferable: Boolean get() = ExtensionType.NonTransferable in extensions

    enum class ExtensionType(val id: Int) {
        Uninitialized(0), TransferFeeConfig(1), TransferFeeAmount(2), MintCloseAuthority(3),
        ConfidentialTransferMint(4), ConfidentialTransferAccount(5), DefaultAccountState(6),
        ImmutableOwner(7), MemoTransfer(8), NonTransferable(9), InterestBearingConfig(10), CpiGuard(11),
        PermanentDelegate(12), NonTransferableAccount(13), TransferHook(14), TransferHookAccount(15),
        ConfidentialTransferFeeConfig(16), ConfidentialTransferFeeAmount(17), MetadataPointer(18),
        TokenMetadata(19), GroupPointer(20), TokenGroup(21), GroupMemberPointer(22), TokenGroupMember(23),
        ConfidentialMintBurn(24), ScaledUiAmount(25), Pausable(26), PausableAccount(27), PermissionedBurn(28);

        companion object {
            private val byId = entries.associateBy { it.id }
            fun of(id: Int): ExtensionType? = byId[id]
        }
    }

    companion object {
        const val MINT_BASE_LEN = 82
        const val ACCOUNT_BASE_LEN = 165
        private const val ACCOUNT_TYPE_MINT: Byte = 1

        // Layout: solana-program/token-2022 interface/src/extension/mod.rs. Extension TLVs start after the
        // 165-byte base account and a 1-byte account type.
        fun decode(data: ByteArray, ownerProgram: String): MintAccount? {
            if (data.size < MINT_BASE_LEN) return null
            val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
            val mintAuthority = readCOptionKey(buf, 0)
            val decimals = data[44].toInt() and 0xFF
            val initialized = data[45].toInt() != 0
            if (!initialized) return null
            val freezeAuthority = readCOptionKey(buf, 46)
            val base = MintAccount(ownerProgram, mintAuthority, decimals, freezeAuthority, emptySet())

            if (data.size <= ACCOUNT_BASE_LEN || data[ACCOUNT_BASE_LEN] != ACCOUNT_TYPE_MINT) return base
            return decodeExtensions(base, buf, data.size)
        }

        private fun decodeExtensions(base: MintAccount, buf: ByteBuffer, size: Int): MintAccount {
            var result = base
            val found = mutableSetOf<ExtensionType>()
            var offset = ACCOUNT_BASE_LEN + 1
            while (offset + 4 <= size) {
                val typeId = buf.getShort(offset).toInt() and 0xFFFF
                val length = buf.getShort(offset + 2).toInt() and 0xFFFF
                val valueStart = offset + 4
                if (typeId == 0 && length == 0) break
                if (valueStart + length > size) break
                val type = ExtensionType.of(typeId)
                if (type != null) {
                    found += type
                    result = applyExtension(result, type, buf, valueStart, length)
                }
                offset = valueStart + length
            }
            return result.copy(extensions = found)
        }

        private fun applyExtension(m: MintAccount, type: ExtensionType, buf: ByteBuffer, at: Int, len: Int): MintAccount =
            when (type) {
                ExtensionType.TransferFeeConfig -> if (len >= 108) {
                    val olderBps = buf.getShort(at + 72 + 16).toInt() and 0xFFFF
                    val newerBps = buf.getShort(at + 90 + 16).toInt() and 0xFFFF
                    m.copy(
                        transferFeeBps = newerBps,
                        olderTransferFeeBps = olderBps,
                        transferFeeConfigAuthority = readMaybeNullKey(buf, at),
                    )
                } else m

                ExtensionType.PermanentDelegate -> m.copy(permanentDelegate = readMaybeNullKey(buf, at))
                ExtensionType.TransferHook -> if (len >= 64) {
                    m.copy(transferHookAuthority = readMaybeNullKey(buf, at), transferHookProgram = readMaybeNullKey(buf, at + 32))
                } else m
                ExtensionType.DefaultAccountState -> if (len >= 1) m.copy(defaultAccountStateFrozen = buf.get(at).toInt() == 2) else m
                ExtensionType.MintCloseAuthority -> m.copy(mintCloseAuthority = readMaybeNullKey(buf, at))
                ExtensionType.Pausable -> if (len >= 33) {
                    m.copy(pausableAuthority = readMaybeNullKey(buf, at), paused = buf.get(at + 32).toInt() != 0)
                } else m

                else -> m
            }

        private fun readKey(buf: ByteBuffer, at: Int): String {
            val bytes = ByteArray(32)
            for (i in 0 until 32) bytes[i] = buf.get(at + i)
            return SolanaAddress.encode(bytes)
        }

        private fun readMaybeNullKey(buf: ByteBuffer, at: Int): String? {
            if (at + 32 > buf.limit()) return null
            var allZero = true
            for (i in 0 until 32) if (buf.get(at + i).toInt() != 0) { allZero = false; break }
            return if (allZero) null else readKey(buf, at)
        }

        private fun readCOptionKey(buf: ByteBuffer, at: Int): String? =
            if (buf.getInt(at) == 1) readKey(buf, at + 4) else null
    }
}
