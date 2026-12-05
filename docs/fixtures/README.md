# Fixtures

Real CoinGecko responses captured on 2026-12-05 with the hackathon key via `pro-api.coingecko.com`, trimmed: long arrays cut to a few items, long strings and currency maps shortened. Field names and value formats are unchanged. The market numbers are a snapshot, so test against the shape, not the values. Addresses are public on-chain addresses. `_tools/make-fixtures.mjs` re-fetches everything with the key from `proxy/.dev.vars`.

| File | Request (call it through the proxy as `/cg` + path) | HTTP | Plan | Notes |
| --- | --- | --- | --- | --- |
| `simple-price__solana-bitcoin.json` | `/simple/price?ids=solana,bitcoin&vs_currencies=usd&include_market_cap=true&include_24hr_vol=true&include_24hr_change=true&include_last_updated_at=true` | 200 | Keyless works, Demo key |  |
| `simple-token-price__solana-skr-sol.json` | `/simple/token_price/solana?contract_addresses=SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3,So11111111111111111111111111111111111111112&vs_currencies=usd&include_market_cap=true&include_24hr_vol=true&include_24hr_change=true&include_last_updated_at=true` | 200 | Keyless works, Demo key |  |
| `onchain-simple-token-price__skr-sol.json` | `/onchain/simple/networks/solana/token_price/SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3,So11111111111111111111111111111111111111112?include_market_cap=true&mcap_fdv_fallback=true&include_24hr_vol=true&include_24hr_price_change=true&include_total_reserve_in_usd=true` | 200 | Demo key |  |
| `search__skr.json` | `/search?query=SKR` | 200 | Keyless works, Demo key |  |
| `onchain-search-pools__skr-mint.json` | `/onchain/search/pools?query=SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3&network=solana&include=base_token,quote_token,dex` | 200 | Demo key |  |
| `onchain-token__skr-with-top-pools.json` | `/onchain/networks/solana/tokens/SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3?include=top_pools&include_composition=true` | 200 | Demo key |  |
| `onchain-token-info__skr.json` | `/onchain/networks/solana/tokens/SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3/info` | 200 | Demo key |  |
| `onchain-tokens-multi__skr-sol-bonk.json` | `/onchain/networks/solana/tokens/multi/SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3,So11111111111111111111111111111111111111112,DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263?include=top_pools` | 200 | Demo key |  |
| `onchain-token-info__tslax-tokenized-stock.json` | `/onchain/networks/solana/tokens/XsDoVfqeBukxuZHWhdvWHBhgEHjGNst4MLodqsJHzoB/info` | 200 | Demo key |  |
| `onchain-token-info__bonk.json` | `/onchain/networks/solana/tokens/DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263/info` | 200 | Demo key |  |
| `onchain-token-top-pools__skr.json` | `/onchain/networks/solana/tokens/SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3/pools?include=base_token,quote_token,dex&sort=h24_volume_usd_liquidity_desc` | 200 | Demo key |  |
| `onchain-pool__skr-top-pool.json` | `/onchain/networks/solana/pools/VY1ZQXjqBwvuWgVfTfhqanJe96GGoQrX7xZZDrWPGiT?include=base_token,quote_token,dex&include_volume_breakdown=true&include_composition=true` | 200 | Demo key |  |
| `onchain-pool-info__skr-top-pool.json` | `/onchain/networks/solana/pools/VY1ZQXjqBwvuWgVfTfhqanJe96GGoQrX7xZZDrWPGiT/info` | 200 | Demo key |  |
| `onchain-pools-multi__skr-top-pool.json` | `/onchain/networks/solana/pools/multi/VY1ZQXjqBwvuWgVfTfhqanJe96GGoQrX7xZZDrWPGiT?include=base_token,quote_token,dex` | 200 | Demo key |  |
| `onchain-pool-ohlcv__skr-hour-x24.json` | `/onchain/networks/solana/pools/VY1ZQXjqBwvuWgVfTfhqanJe96GGoQrX7xZZDrWPGiT/ohlcv/hour?aggregate=1&limit=24&currency=usd` | 200 | Demo key |  |
| `onchain-pool-trades__skr-top-pool.json` | `/onchain/networks/solana/pools/VY1ZQXjqBwvuWgVfTfhqanJe96GGoQrX7xZZDrWPGiT/trades?trade_volume_in_usd_greater_than=0` | 200 | Demo key |  |
| `onchain-pool-trades__skr-top-pool-paged-7d.json` | `/onchain/networks/solana/pools/VY1ZQXjqBwvuWgVfTfhqanJe96GGoQrX7xZZDrWPGiT/trades?trading_period=7d&per_page=20` | 200 | Analyst (paging params); base call is Demo | Analyst-only params: trading_period, cursor, per_page |
| `error__liquidity-events-unsupported-dex-400.json` | `/onchain/networks/solana/pools/VY1ZQXjqBwvuWgVfTfhqanJe96GGoQrX7xZZDrWPGiT/liquidity_events?per_page=5` | 400 | Analyst | Real error: liquidity events exist only for PumpSwap and Meteora DAMM v2 pools on Solana; the SKR/USDC Orca pool returns 400. |
| `onchain-token-ohlcv__skr-minute-15m.json` | `/onchain/networks/solana/tokens/SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3/ohlcv/minute?aggregate=15&limit=96&currency=usd` | 200 | Analyst |  |
| `onchain-token-ohlcv__skr-hour-x48.json` | `/onchain/networks/solana/tokens/SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3/ohlcv/hour?aggregate=1&limit=48&currency=usd` | 200 | Analyst | 48 hourly candles (trimmed to 6 rows here); used by the verdict recipe sparkline |
| `onchain-token-ohlcv__skr-day-30.json` | `/onchain/networks/solana/tokens/SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3/ohlcv/day?aggregate=1&limit=30&currency=usd` | 200 | Analyst |  |
| `onchain-token-trades__skr.json` | `/onchain/networks/solana/tokens/SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3/trades?per_page=20` | 200 | Analyst |  |
| `onchain-top-traders__skr.json` | `/onchain/networks/solana/tokens/SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3/top_traders?traders=5&sort=realized_pnl_usd_desc&include_address_label=true` | 200 | Analyst |  |
| `onchain-top-holders__skr.json` | `/onchain/networks/solana/tokens/SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3/top_holders?holders=10&include_pnl_details=true` | 200 | Analyst |  |
| `onchain-holders-chart__skr-30d.json` | `/onchain/networks/solana/tokens/SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3/holders_chart?days=30` | 200 | Analyst |  |
| `onchain-new-pools__solana.json` | `/onchain/networks/solana/new_pools?include=base_token,quote_token,dex` | 200 | Demo key |  |
| `onchain-trending-pools__solana-1h.json` | `/onchain/networks/solana/trending_pools?duration=1h&include=base_token,quote_token,dex` | 200 | Demo key |  |
| `onchain-pool-liquidity-events__pumpswap-or-damm-v2-pool.json` | `/onchain/networks/solana/pools/6QBZTrQjWFe5o57yVivdHbjizXoWRV4pw5nZ9iCSgBby/liquidity_events?per_page=5` | 200 | Analyst | Liquidity events (add/remove) - Solana pools on PumpSwap or Meteora DAMM v2 only; history from May 2026. |
| `onchain-megafilter__solana-screen.json` | `/onchain/pools/megafilter?networks=solana&sort=h24_volume_usd_desc&reserve_in_usd_min=50000&h24_volume_usd_min=100000&pool_created_hour_max=720&top_10_holders_percentage_max=60&include=base_token,quote_token,dex` | 200 | Analyst | Screen: pools on Solana, TVL>=50k, 24h volume>=100k, younger than 30 days (720h), top-10 holders <=60%. |
| `onchain-megafilter__solana-rwa-stock-quote.json` | `/onchain/pools/megafilter?networks=solana&quote_token_preset=rwa_stock&sort=h24_volume_usd_desc&include=base_token,quote_token,dex` | 200 | Analyst | quote_token_preset=rwa_stock filters pools whose quote token is in the RWA stock group |
| `onchain-tokens-info-recently-updated__solana.json` | `/onchain/tokens/info_recently_updated?network=solana&include=network` | 200 | Demo key |  |
| `onchain-token-info__young-concentrated-token.json` | `/onchain/networks/solana/tokens/5sMZS5hb99Z2k2dPQ2DgG3YdnxNytMwcfqz7YLhpgqsQ/info` | 200 | Demo key | A young Solana token picked via megafilter (top-10 holders >= 80%, pool younger than 72h) at fetch time - example of a high-risk profile. |
| `onchain-token-top-pools__young-concentrated-token.json` | `/onchain/networks/solana/tokens/5sMZS5hb99Z2k2dPQ2DgG3YdnxNytMwcfqz7YLhpgqsQ/pools?include=base_token,quote_token,dex` | 200 | Demo key |  |
| `onchain-top-holders__young-concentrated-token.json` | `/onchain/networks/solana/tokens/5sMZS5hb99Z2k2dPQ2DgG3YdnxNytMwcfqz7YLhpgqsQ/top_holders?holders=10` | 200 | Analyst |  |
| `onchain-wallet-balances__solana.json` | `/onchain/wallets/4GQeEya6ZTwvXre4Br6ZfDyfe2WQMkcDz2QbkJZazVqS/balances?networks=solana&per_page=10` | 200 | Analyst |  |
| `onchain-wallet-balances__solana-native-only.json` | `/onchain/wallets/4GQeEya6ZTwvXre4Br6ZfDyfe2WQMkcDz2QbkJZazVqS/balances?networks=solana&token_type=native` | 200 | Analyst | Native SOL: token_type native, address 11111111111111111111111111111111. |
| `onchain-wallet-pnl__solana.json` | `/onchain/wallets/4GQeEya6ZTwvXre4Br6ZfDyfe2WQMkcDz2QbkJZazVqS/pnl?networks=solana&per_page=10` | 200 | Analyst |  |
| `onchain-wallet-transfers__solana.json` | `/onchain/networks/solana/wallets/4GQeEya6ZTwvXre4Br6ZfDyfe2WQMkcDz2QbkJZazVqS/transfers?per_page=5` | 200 | Analyst |  |
| `onchain-wallet-trades__solana.json` | `/onchain/networks/solana/wallets/4GQeEya6ZTwvXre4Br6ZfDyfe2WQMkcDz2QbkJZazVqS/trades?per_page=5` | 200 | Analyst |  |
| `coins-contract__solana-skr.json` | `/coins/solana/contract/SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3` | 200 | Keyless works, Demo key |  |
| `coins-id__seeker.json` | `/coins/seeker?localization=false&tickers=false&market_data=true&community_data=false&developer_data=false&sparkline=false` | 200 | Keyless works, Demo key |  |
| `coins-markets__seeker-sparkline.json` | `/coins/markets?vs_currency=usd&ids=seeker&sparkline=true&price_change_percentage=1h,24h,7d` | 200 | Keyless works, Demo key |  |
| `coins-market-chart__seeker-7d.json` | `/coins/seeker/market_chart?vs_currency=usd&days=7` | 200 | Keyless works, Demo key |  |
| `coins-ohlc__seeker-7d.json` | `/coins/seeker/ohlc?vs_currency=usd&days=7` | 200 | Keyless works, Demo key |  |
| `coins-contract-market-chart__solana-skr-1d.json` | `/coins/solana/contract/SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3/market_chart?vs_currency=usd&days=1` | 200 | Keyless works, Demo key |  |
| `coins-categories-list__filtered-tokenized-rwa.json` | `/coins/categories/list` | 200 | Keyless works, Demo key | FILTERED by us to categories whose id/name match tokeniz|real world|rwa|stock|etf (full list is ~54 KB) |
| `rwas-list__stock.json` | `/rwas/list?asset_type=stock` | 200 | Demo key |  |
| `rwas-markets__tsla.json` | `/rwas/markets?symbols=tsla` | 200 | Demo key |  |
| `rwas-id__tesla-with-tokens.json` | `/rwas/tesla?tokens=true&tokenized_market_data=true` | 200 | Demo key |  |
| `rwas-tickers__tesla.json` | `/rwas/tesla/tickers?order=volume_desc` | 200 | Paid (Basic and up) |  |
| `rwas-market-chart__tesla-7d.json` | `/rwas/tesla/market_chart?days=7&interval=daily` | 200 | Paid (Basic and up) |  |
| `rwas-issuers-list.json` | `/rwas/issuers/list` | 200 | Demo key |  |
| `rwas-issuer__xstocks.json` | `/rwas/issuers/xstocks-ecosystem` | 200 | Demo key |  |
| `search-trending.json` | `/search/trending` | 200 | Keyless works, Demo key |  |
| `error__onchain-token-not-found-404.json` | `/onchain/networks/solana/tokens/11111111111111111111111111111112/info` | 404 | Demo key | Example of an unknown token. |
| `error__missing-param-422.json` | `/simple/price?ids=solana` | 422 | Keyless works, Demo key | Missing required vs_currencies param: HTTP 422 with a flat {"error": ...} body. |
| `error__top-holders-over-limit-401.json` | `/onchain/networks/solana/tokens/SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3/top_holders?holders=41` | 401 | Analyst | Over-limit parameter: HTTP 401 with the onchain {"status": ...} body, although the key is fine. |
| `error__bad-network-404.json` | `/onchain/networks/not-a-network/tokens/SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3/info` | 404 | Demo key | Unknown network id. The proxy itself answers 404 `not_found` for any network other than `solana`. |

Identifiers used:

| What | Value |
| --- | --- |
| SKR mint (coin id `seeker`) | `SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3` |
| Wrapped SOL | `So11111111111111111111111111111111111111112` |
| USDC | `EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v` |
| BONK | `DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263` |
| Tesla xStock (RWA id `tesla`, coin id `tesla-xstock`) | `XsDoVfqeBukxuZHWhdvWHBhgEHjGNst4MLodqsJHzoB` |
| SKR top pool (Orca SKR/USDC) | `VY1ZQXjqBwvuWgVfTfhqanJe96GGoQrX7xZZDrWPGiT` |
| Pool with liquidity events (PumpSwap) | `6QBZTrQjWFe5o57yVivdHbjizXoWRV4pw5nZ9iCSgBby` |
| Young token with concentrated holders | `5sMZS5hb99Z2k2dPQ2DgG3YdnxNytMwcfqz7YLhpgqsQ` |
| Sample wallet (a top SKR trader) | `4GQeEya6ZTwvXre4Br6ZfDyfe2WQMkcDz2QbkJZazVqS` |

