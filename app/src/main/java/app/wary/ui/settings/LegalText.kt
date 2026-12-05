package app.wary.ui.settings

object LegalText {
    const val PRIVACY = """Last updated: 5 December 2026

Wary has no accounts, no analytics, no advertising and no tracking SDKs.

What stays on your phone: your watchlist, alert settings, recent checks and the wallet authorization your wallet app grants. They are stored only in Wary's private app storage and are deleted when you uninstall the app.

What leaves your phone, and why:
• Token and wallet addresses you check are sent to the Coingecko API through Wary's data proxy, which adds Wary's API key and forwards the request. They are needed to fetch prices, liquidity, holders and trades.
• Wallet and token addresses are sent to public Solana RPC nodes to read balances and token mint accounts.
• When you swap, the token pair, amount and your public wallet address are sent to Jupiter to build the transaction.
These services receive your IP address as part of any internet request and handle it under their own privacy policies.

Wary never sees your private keys or seed phrase. Signing happens inside your wallet app.

Camera: used only to read QR codes while the scanner is open. No images are stored or uploaded.

Notifications: generated on your phone by a background check of your watchlist.

Contact: open an issue on the project's GitHub repository."""

    const val TERMS = """Last updated: 5 December 2026

Wary is an information tool. Verdicts are automated summaries of public onchain data and are not financial, investment or legal advice. A token with no red flags can still lose value or turn out to be a scam; a flagged token may be legitimate.

Data comes from third parties (Coingecko API, Solana RPC providers, Jupiter) and can be delayed, incomplete or wrong. Wary is provided "as is", without warranties of any kind.

Swaps are executed by Jupiter on Solana mainnet and signed by you in your own wallet. Transactions are irreversible. You are responsible for checking every transaction your wallet shows you, and for complying with the laws and with Jupiter's terms where you live (Jupiter's terms exclude some jurisdictions).

Wary is not affiliated with or endorsed by Coingecko, Jupiter or Solana Mobile."""
}
