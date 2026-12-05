package app.wary.ui.nav

import kotlinx.serialization.Serializable

@Serializable
object HomeRoute

@Serializable
object WalletRoute

@Serializable
object WatchlistRoute

@Serializable
object SettingsRoute

@Serializable
object ScanRoute

@Serializable
data class ReportRoute(val mint: String, val swap: String? = null)

@Serializable
data class WalletViewRoute(val address: String)

@Serializable
object LegalRoute
