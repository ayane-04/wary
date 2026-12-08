package app.wary.wallet

import android.app.Application
import android.os.Build
import androidx.activity.ComponentActivity
import app.wary.BuildConfig
import app.wary.core.SolanaAddress
import app.wary.data.store.WaryStore
import com.solanamobile.seekerconnect.DappIdentity
import com.solanamobile.seekerconnect.SeekerConnect
import com.solanamobile.seekerconnect.SeekerConnectConfig
import com.solanamobile.seekerconnect.SeekerConnectException
import com.solanamobile.seekerconnect.SeekerSignAndSendOptions
import com.solanamobile.seekerconnect.SeekerSignInPayload
import com.solanamobile.seekerconnect.StoredAuthorization
import com.solanamobile.seekerconnect.WalletAvailability
import com.solanamobile.seekerconnect.android.MwaSeekerLink
import com.solanamobile.seekerconnect.android.SharedPreferencesAuthorizationCache
import com.solanamobile.seekerconnect.compose.SeekerConnectDialogState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.net.URI
import java.security.SecureRandom
import java.time.Instant
import java.time.temporal.ChronoUnit

class WalletConnection(
    private val app: Application,
    private val store: WaryStore,
    scope: CoroutineScope,
) {
    val seekerDialogs: SeekerConnectDialogState? = if (onSeeker()) SeekerConnectDialogState() else null
    val prompts = WalletPromptState()

    private val identityUri: String = BuildConfig.IDENTITY_URI
    val chain: String = CHAIN

    private val seekerConnect = SeekerConnect(
        SeekerConnectConfig(
            identity = DappIdentity(BuildConfig.IDENTITY_NAME, identityUri, "icon.png"),
            chain = chain,
        ),
        MwaSeekerLink(app),
        SharedPreferencesAuthorizationCache(app),
        seekerDialogs ?: prompts,
    )

    val authorization: StateFlow<StoredAuthorization?> = seekerConnect.authorization

    data class Session(
        val address: String?,
        val signedIn: Boolean,
        val walletSupportsSignAndSend: Boolean,
    )

    val session: StateFlow<Session> = combine(seekerConnect.authorization, store.signedInWallet) { auth, signed ->
        val address = auth?.accounts?.firstOrNull()?.address
        Session(
            address = address,
            signedIn = address != null && signed == address,
            walletSupportsSignAndSend = auth?.capabilities?.supportsSignAndSendTransactions ?: true,
        )
    }.stateIn(scope, SharingStarted.Eagerly, Session(null, false, true))

    init {
        scope.launch { runCatching { seekerConnect.restore() } }
    }

    fun availability(): WalletAvailability = runCatching { seekerConnect.walletAvailability() }.getOrDefault(WalletAvailability.OTHER)

    suspend fun signIn(activity: ComponentActivity): Result<String> = runWallet {
        val now = Instant.now().truncatedTo(ChronoUnit.SECONDS)
        // There is no server session to protect, so a local nonce is enough: the signature only proves
        // control of the address on this device before Wary reads and watches its tokens.
        val nonce = randomNonce()
        val payload = SeekerSignInPayload(
            domain = identityHost(),
            statement = SIGN_IN_STATEMENT,
            uri = identityUri,
            version = "1",
            chainId = chain,
            nonce = nonce,
            issuedAt = now.toString(),
            expirationTime = now.plus(10, ChronoUnit.MINUTES).toString(),
        )
        val result = seekerConnect.signIn(activity, payload)
        val address = result.address
        check(SolanaAddress.isValid(address)) { "Wallet returned an invalid address" }
        check(result.signature.size == 64) { "Wallet returned a malformed signature" }
        val message = result.signedMessage.decodeToString()
        check(nonce in message) { "Signed message does not contain our sign-in nonce" }
        store.setSignedInWallet(address)
        address
    }

    suspend fun connect(activity: ComponentActivity): Result<String> = runWallet {
        val auth = seekerConnect.connect(activity)
        auth.accounts.first().address
    }

    suspend fun signMessage(activity: ComponentActivity, message: String): Result<ByteArray> = runWallet {
        val address = checkNotNull(authorization.value?.accounts?.firstOrNull()?.address) { "Connect a wallet first" }
        val signed = seekerConnect.signMessages(activity, listOf(address), listOf(message.encodeToByteArray())).single()
        store.setSignedInWallet(address)
        signed
    }

    suspend fun signAndSend(activity: ComponentActivity, transactions: List<ByteArray>): Result<List<String>> = runWallet {
        seekerConnect.signAndSendTransactions(
            activity,
            transactions,
            SeekerSignAndSendOptions(commitment = "confirmed"),
        ).map { SolanaAddress.encode(it) }
    }

    suspend fun signOnly(activity: ComponentActivity, transactions: List<ByteArray>): Result<List<ByteArray>> = runWallet {
        seekerConnect.signTransactions(activity, transactions)
    }

    suspend fun disconnect() {
        runCatching { seekerConnect.disconnect() }
        store.setSignedInWallet(null)
    }

    private fun identityHost(): String = runCatching { URI(identityUri).host }.getOrNull() ?: "wary.invalid"

    private suspend fun <T> runWallet(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: SeekerConnectException) {
        Result.failure(WalletError(e.code, describe(e.code)))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(WalletError(null, e.message ?: "Wallet request failed"))
    }

    class WalletError(val code: SeekerConnectException.Code?, message: String) : Exception(message) {
        val isCancellation: Boolean get() = code == SeekerConnectException.Code.CANCELLED
    }

    companion object {
        const val CHAIN = "solana:mainnet"

        // Solana Mobile's own check ("Detecting Seeker Users"): a Seeker reports the model "Seeker".
        fun onSeeker(): Boolean = Build.MODEL.equals("Seeker", ignoreCase = true)

        const val SIGN_IN_STATEMENT =
            "Sign in to Wary to check the tokens in this wallet. Signing is free and does not send a transaction."

        fun describe(code: SeekerConnectException.Code): String = when (code) {
            SeekerConnectException.Code.NO_WALLET_FOUND ->
                "No Solana wallet app found. Install a Mobile Wallet Adapter wallet (e.g. Phantom, Solflare) and try again."
            SeekerConnectException.Code.ASSOCIATION_FAILED ->
                "The wallet app did not respond. Open it once, then try again."
            SeekerConnectException.Code.AUTHORIZATION_DECLINED -> "The wallet declined the connection."
            SeekerConnectException.Code.REQUEST_DECLINED -> "The request was declined in the wallet."
            SeekerConnectException.Code.SESSION_CLOSED ->
                "The wallet closed the session before finishing. If you approved a transaction, check its status before retrying."
            SeekerConnectException.Code.CANCELLED -> "Cancelled."
            SeekerConnectException.Code.WALLET_ERROR -> "The wallet reported an error."
        }

        private val random = SecureRandom()

        fun randomNonce(): String {
            val bytes = ByteArray(16)
            random.nextBytes(bytes)
            return bytes.joinToString("") { "%02x".format(it) }
        }
    }
}
