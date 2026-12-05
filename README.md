# Wary

Wary checks a Solana token before you buy it. Share or select a token address in another app and get a
plain-English verdict from live Coingecko onchain data and the token's mint account, then swap or watch it.

<p>
<img src="docs/screenshots/1-quick-check.png" width="200" alt="Quick check sheet opened from a shared pump.fun link">
<img src="docs/screenshots/2-report.png" width="200" alt="Report with the evidence behind a warning">
<img src="docs/screenshots/3-swap.png" width="200" alt="Jupiter quote with a price check against Coingecko">
<img src="docs/screenshots/4-alerts.png" width="200" alt="Watched tokens and their alert rules">
</p>

## Why

Someone in a group chat posts a token address and says it will run. Copy it and tap the **Check copied
token** tile, or share a link to Wary, and the verdict opens on top of the chat. A young token in the test
fixtures (captured 5 Dec 2026) comes back **High risk**: the developer's wallet holds 88% of the supply, only
25 wallets hold any, and the price fell 99.99% in a day. Every line shows the field and endpoint it came
from, and [docs/verdict-rules.md](docs/verdict-rules.md) gives the source of each threshold.

## Install

Download the APK from the [latest release](../../releases/latest) and open it on Android 8.0 or later. To
sign in without a real wallet, first install Solana Mobile's Fake Wallet (`fakewallet-v1-release.apk` from
the [Mobile Wallet Adapter releases](https://github.com/solana-mobile/mobile-wallet-adapter/releases)).
Swaps are real mainnet transactions and need a wallet with SOL.

## Build

You need JDK 21 and the Android SDK (API 37). The app reads its settings from `~/.gradle/gradle.properties`
or the environment ([.env.example](.env.example)):

```properties
waryProxyAppId=one-of-the-proxy-APP_CLIENT_IDS
waryProxyBaseRelease=https://your-worker.workers.dev
WARY_STORE_FILE=/path/to/release.jks
WARY_STORE_PASSWORD=...
WARY_KEY_ALIAS=wary
WARY_KEY_PASSWORD=...
```

`./gradlew :app:assembleDebug` talks to a local proxy (`npm run dev` in [proxy/](proxy/README.md)) at
`http://10.0.2.2:8787` unless `waryProxyBaseDebug` says otherwise. `./gradlew :app:assembleRelease` needs
the proxy URL, the app id and the signing values above.

## How Coingecko API is used

All calls go through a small Cloudflare Worker in [proxy/](proxy/), which holds the API key. The app never
sees the key.

| Endpoint | Used for |
|---|---|
| `onchain/networks/solana/tokens/{mint}/info` | Authorities, holder count and spread, developer share, GT score, launchpad state |
| `onchain/networks/solana/tokens/{mint}?include=top_pools&include_composition=true` | Price, liquidity on each side of each pool, volume, pool age |
| `onchain/networks/solana/tokens/{mint}/top_holders` | Holder concentration after removing pools and the burn address |
| `onchain/networks/solana/pools/{pool}?include_volume_breakdown=true` | LP lock and 24h buy/sell volume of the main pool |
| `onchain/networks/solana/pools/{pool}/liquidity_events` | Liquidity pulled in the last 24h, and the rug alarm |
| `onchain/networks/solana/tokens/{mint}/ohlcv/hour`, `.../trades` | Chart, drawdown from the high, recent trades |
| `onchain/simple/networks/solana/token_price/{mints}` | Swap price check, background alerts, wallet values |
| `onchain/wallets/{address}/balances` | Wallet scan |
| `onchain/networks/solana/new_pools`, `onchain/search/pools` | "Just launched" list and `$TICKER` search |
| `search`, `coins/{id}` | Copycat check: is the ticker a listed coin with a different Solana mint? |

## How Solana Mobile is used

- **Seeker Connect** (`com.solanamobile:seeker-connect` 0.2.0, on Mobile Wallet Adapter 2.1.1): one-step
  connect and Sign In With Solana. On a Seeker it uses the built-in wallet, elsewhere any MWA wallet.
- **Signing swaps**: Jupiter's transaction is signed through MWA, with `signTransactions` when the wallet
  supports it and `signAndSendTransactions` otherwise.
- **Verified app identity**: the proxy serves `/.well-known/assetlinks.json` for the release certificate,
  so wallets can verify the app.
- **Seeker Genesis Token and SKR**: the wallet scan recognises SGT mints and shows a badge, and SKR holdings
  link to staking.
- **dApp Store**: the release APK is signed with a release key and includes `arm64-v8a`. The 512 px icon and
  1200 x 600 banner are in `docs/brand/`, and the proxy serves the terms of use and privacy policy at `/terms`
  and `/privacy`, which Settings links to.
- The project started from `npx solana-mobile create` with the `kotlin-compose-minimal` template.

## Limitations

- A clean result is not a guarantee, and some thresholds are judgment calls ([docs/verdict-rules.md](docs/verdict-rules.md) marks them).
- Coingecko reports liquidity events only for PumpSwap and Meteora DAMM v2 pools, so "liquidity pulled" covers those.
- The SGT badge is checked on the device only. It is not proof for entitlements.
- Mint accounts and balances come from public Solana RPC endpoints, which rate-limit heavy use.
- The proxy caps Coingecko calls per client, and a wallet scan checks its 15 largest tokens with about 6 calls
  each, so a large wallet can take up to a minute.
- Fake Wallet starts with no SOL, so with it you can sign in and get quotes but not swap.

Data by [Coingecko API](https://www.coingecko.com/en/api?utm_source=wary&utm_medium=referral). Swaps
powered by Jupiter.
