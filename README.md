# Wary

Wary checks a Solana token before you buy it. Copy, share or select a token address in another app and get a
plain-English verdict from live Coingecko onchain data and the token's mint account, with the evidence for each
line. Then swap through Jupiter, or let Wary watch the token and alert you.

Demo video: [youtu.be/xoVefxHxqmc](https://youtu.be/xoVefxHxqmc), filmed on an Android phone with Wary 1.0.3 on
6 Dec 2026.

## What happened with QRL

- 6 Dec 2026, 11:15 IST: GeckoTerminal gave QRL, a three-hour-old token copying a listed coin's ticker, a score
  of 84 out of 100. Wary's check said "High risk": none of its main pool's liquidity was locked, so the creator
  could pull it at any time.
- About an hour later, $160.1K of liquidity was pulled from that pool and the price fell 99.7%.
- Wary was watching QRL. Its alert fired at 12:13 IST: "$160.1K removed from its main pool 1 min ago."

Every number in the video is what Wary or GeckoTerminal showed at the time.
[docs/verdict-rules.md](docs/verdict-rules.md) gives the source of every threshold Wary uses.

## Test it in 2 minutes

1. Install `wary-1.0.4.apk` from the [latest release](../../releases/latest) on Android 8.0 or later.
2. Install Solana Mobile's Fake Wallet, [`fakewallet-v1-release.apk`](https://github.com/solana-mobile/mobile-wallet-adapter/releases/download/v2.2.1/fakewallet-v1-release.apk)
   from the Mobile Wallet Adapter releases. With a phone or emulator connected over adb,
   `npx solana-mobile@latest device install fakewallet` also installs it.
3. Open Wary, go to the Wallet tab, tap **Connect & sign in with wallet** and approve in Fake Wallet. Sign-in is
   a free message the wallet signs. No transaction is sent.
4. On the Check tab, tap **BONK** under the search box, then **Buy** to see Jupiter's quote checked against
   Coingecko's price. Fake Wallet holds no SOL, so stop at the quote. QRL, in the same row, opens the token from
   the story above.

Swaps are real mainnet transactions and need a wallet with SOL.

## Only on a phone

- Quick Settings tile: copy an address in any app, tap "Check copied token", and the verdict opens over that
  app. "Add tile" in Wary's settings puts it in Quick Settings.
- Share target: share a pump.fun, DEX Screener, Birdeye or Jupiter link to Wary.
- Text selection: select an address in Chrome and tap "Check with Wary".
- QR scan: "Scan QR" on the Check tab reads a token address, a Solana Pay link or a token page link.
- Home screen widget (Glance): watched tokens with their verdicts, and a button that checks the copied token.
  "Add widget" in Wary's settings places it.
- Background alerts: about every 15 minutes, even with Wary closed, for liquidity pulled or drained, price moves
  and a verdict that gets worse. Each alert has "View report" and "Swap out" buttons, and "Send test alert" on
  the Alerts tab shows one.

<p>
<img src="docs/screenshots/1-quick-check.png" width="200" alt="Quick check sheet opened from a shared pump.fun link">
<img src="docs/screenshots/2-report.png" width="200" alt="Report with the evidence behind a warning">
<img src="docs/screenshots/3-swap.png" width="200" alt="Jupiter quote with a price check against Coingecko">
<img src="docs/screenshots/4-alerts.png" width="200" alt="Watched tokens and their alert rules">
</p>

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
  connect and Sign In With Solana. On a Seeker it uses the built-in wallet and Seeker Connect's own prompts;
  elsewhere any MWA wallet, with prompts in Mobile Wallet Adapter's wording.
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
- The proxy caps Coingecko calls per client, so a wallet scan checks its 15 largest tokens on its own (about 6
  calls each, up to a minute for a large wallet) and any other token when you tap it.
- Fake Wallet starts with no SOL, so with it you can sign in and get quotes but not swap.

Data by [Coingecko API](https://www.coingecko.com/en/api?utm_source=wary&utm_medium=referral). Swaps
powered by Jupiter.
