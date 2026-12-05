# CoinGecko proxy

A small Cloudflare Worker between the Android app and the CoinGecko API. The CoinGecko key is a Worker secret, so it never ships in the APK or the repo; the app only knows the Worker's URL and an app id.

```
GET /cg/{coingecko-path}?{query}   CoinGecko's response, same status and body
GET /health                        {"ok":true}
GET /.well-known/assetlinks.json   Digital Asset Links, so wallets can verify the app over Mobile Wallet Adapter
GET /icon.png                      the app icon wallets show
GET /privacy, GET /terms           privacy policy and terms of use as HTML (HEAD works too), linked from the app and the store listing
```

A `/cg` path is the CoinGecko path after `/api/v3`, for example `/cg/onchain/networks/solana/tokens/<mint>/info`, and the request must carry an `X-Longtail-App` header with the app id.

Only GET and an allowlist of 48 Solana paths (`src/routes.ts`) are forwarded. Each path takes only the query parameters CoinGecko documents for it (`src/params.ts`), and a missing network is filled in as `solana`. The key goes to CoinGecko in one header and nowhere else: client headers are not forwarded, and responses, logs and error bodies never contain it. The app id header only deters casual reuse, since it ships in the APK. Responses are cached per endpoint for 10 seconds to an hour, a stale copy is served if CoinGecko fails, and calls that reach CoinGecko are capped per client (a minute and a day) and overall by a Durable Object.

```
npm install
cp .dev.vars.example .dev.vars    # CoinGecko key, plan (pro, demo or public) and an app id
npm run dev                       # http://127.0.0.1:8787, or http://10.0.2.2:8787 from the Android emulator
npm test
```

Deploy with a Cloudflare login, then set the secrets (app id first, so the relay is never open once the key exists):

```
npx wrangler login
npx wrangler deploy
npx wrangler secret put APP_CLIENT_IDS
npx wrangler secret put COINGECKO_API_KEY
npm run smoke -- https://<your-worker>.workers.dev
```

`COINGECKO_PLAN` in `wrangler.toml` is `pro` for any paid key; use `demo` for a free Demo key. `assetlinks.json` names the app package and release certificate in `src/static.ts`. `/icon.png` serves `docs/brand/icon-512.png`, embedded into the Worker by `npm run deploy`; run it again after changing the file. The text of `/privacy` and `/terms` and the contact address are in `src/legal.ts`; deploy again after editing them.
