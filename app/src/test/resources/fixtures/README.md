# Test fixtures (real API responses)

Every file here is an unmodified (or, where noted, trimmed) response from a live API. None is hand-written.

## `cg/` — Coingecko onchain data

| Folder | Token | Source | Captured (UTC) |
| --- | --- | --- | --- |
| `bonk/`, `usdc/`, `pyusd/`, `jup/` | BONK, USDC, PYUSD, JUP | GeckoTerminal public API `https://api.geckoterminal.com/api/v2/networks/solana/...` (the keyless twin of Coingecko's `/onchain/...` endpoints; same JSON) | 2026-12-05 05:31-05:58 |
| `chimp/`, `daffil/`, `emergenc/` | Three tokens picked from `new_pools` minutes after launch (pump.fun curve, $0 liquidity, crashed) | same | 2026-12-05 05:31-05:58 |
| `skr/` | SKR (Seeker) | Coingecko Pro API (`/onchain/...`) through our proxy with the hackathon Analyst key; arrays trimmed | 2026-12-05 |
| `qrl/` | A young, concentrated token chosen with megafilter | Coingecko Pro API (Analyst); arrays trimmed | 2026-12-05 |
| `tslax/` | Tesla xStock (tokenized stock) | Coingecko Pro API | 2026-12-05 |
| `spcxx/` | SpaceX xStock, which Coingecko files under "space-themed" rather than tokenized stocks | GeckoTerminal public API | 2026-12-05 08:50 |
| `nvdax/` | NVIDIA xStock, whose info carries an empty `launchpad_details` (`completed: false`, no progress) | GeckoTerminal public API | 2026-12-05 08:54 |
| `misc/` | new pools, search, multi-token, wallet balances, liquidity events, a 404 and an "unsupported DEX" 400 | GeckoTerminal public / Coingecko Pro | 2026-12-05 |

File names: `info.json` = `/tokens/{mint}/info`; `token_top_pools*.json` = `/tokens/{mint}?include=top_pools[&include_composition=true]`;
`trades_top_pool.json` = `/pools/{top pool}/trades`; `token_trades.json` = `/tokens/{mint}/trades`; `ohlcv_*` = OHLCV;
`top_holders.json` = `/tokens/{mint}/top_holders`; `pools.json` = `/tokens/{mint}/pools`; `pool_detail.json` = `/pools/{pool}`.
Full request URLs: `docs/fixtures/README.md` (proxy captures) and the research capture log.

## `rpc/` — Solana mint accounts (`getMultipleAccounts`, base64)

| File | Mint | Source | Captured |
| --- | --- | --- | --- |
| `mint_bonk.json`, `mint_usdc.json`, `mint_skr.json`, `mint_chimp.json`, `mint_jitosol.json`, `mint_jup.json` | as named | `https://api.mainnet-beta.solana.com` | 2026-12-05 06:19 |
| `mint_spcxx.json` | SpaceX xStock | `https://api.mainnet-beta.solana.com` | 2026-12-05 08:50 |
| `mint_sgt_skrjs.json`, `mint_pyusd_skrjs.json` | a Seeker Genesis Token mint; PYUSD | copied from Solana Mobile's `skr-js` repository test fixtures (mainnet, captured 2026-10-08) | 2026-10-08 |
