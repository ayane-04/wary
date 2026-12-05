// Re-fetches the fixtures with the key from proxy/.dev.vars. The key is never printed or written.
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../..');
const DEV_VARS = `${ROOT}/proxy/.dev.vars`;
const OUT_DIR = `${ROOT}/docs/fixtures`;
const vars = {};
for (const line of fs.readFileSync(DEV_VARS, 'utf8').split(/\r?\n/)) {
  const m = line.match(/^\s*([A-Za-z0-9_]+)\s*=\s*(.*?)\s*$/);
  if (m) vars[m[1]] = m[2].replace(/^["']|["']$/g, '');
}
const KEY = vars.COINGECKO_API_KEY;
if (!KEY) throw new Error('no key');
const BASE = 'https://pro-api.coingecko.com/api/v3';

const SKR = 'SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3';
const SOL = 'So11111111111111111111111111111111111111112';
const USDC = 'EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v';
const BONK = 'DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263';
const TSLAX = 'XsDoVfqeBukxuZHWhdvWHBhgEHjGNst4MLodqsJHzoB';

fs.mkdirSync(OUT_DIR, { recursive: true });
const index = [];
const ctx = {};

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

function trim(v, max, key = '') {
  if (Array.isArray(v)) {
    let n = max;
    if (key === 'ohlcv_list') n = Math.max(max, 6);
    if (key === 'included') n = Math.max(max, 4);
    if (key === 'tickers') n = 1;
    if (['prices', 'market_caps', 'total_volumes', 'sparkline_in_7d', 'price', 'token_holders_list'].includes(key)) n = Math.max(max, 6);
    return v.slice(0, n).map((x) => trim(x, max, key));
  }
  if (v && typeof v === 'object') {
    const o = {};
    let entries = Object.entries(v);
    if (entries.length > 15 && entries.every(([k, x]) => (typeof x === 'number' || typeof x === 'string' || x === null) && /^[a-z0-9\-_]{2,14}$/.test(k))) entries = entries.slice(0, 6);
    for (const [k, x] of entries) o[k] = trim(x, max, k);
    return o;
  }
  if (typeof v === 'string' && v.length > 500) return v.slice(0, 500) + '...[truncated for fixture]';
  return v;
}

async function call(name, reqPath, { max = 3, note = '', keep = false } = {}) {
  const url = BASE + reqPath;
  let res, text;
  for (let attempt = 0; attempt < 3; attempt++) {
    res = await fetch(url, { headers: { 'x-cg-pro-api-key': KEY, accept: 'application/json', 'user-agent': 'longtail-seeker-research/1.0' } });
    text = await res.text();
    if (res.status !== 429) break;
    await sleep(3000);
  }
  let body;
  try { body = JSON.parse(text); } catch { body = { _non_json_body: text.slice(0, 300) }; }
  const trimmed = keep ? body : trim(body, max);
  const out = JSON.stringify(trimmed, null, 2) + '\n';
  if (out.includes(KEY)) throw new Error('KEY LEAK in fixture ' + name);
  const file = `${name}.json`;
  fs.writeFileSync(path.join(OUT_DIR, file), out);
  const row = { file, request: reqPath, status: res.status, bytes_full_body: text.length, bytes_fixture: out.length, upstream_cache_control: res.headers.get('cache-control') || null, fetched_at: new Date().toISOString(), note };
  index.push(row);
  console.log(String(res.status).padEnd(4), name.padEnd(46), `${text.length}B -> ${out.length}B`);
  await sleep(250);
  return { status: res.status, body };
}

const get = (o, p) => p.split('.').reduce((a, k) => (a == null ? a : a[k]), o);

await call('simple-price__solana-bitcoin', `/simple/price?ids=solana,bitcoin&vs_currencies=usd&include_market_cap=true&include_24hr_vol=true&include_24hr_change=true&include_last_updated_at=true`);
await call('simple-token-price__solana-skr-sol', `/simple/token_price/solana?contract_addresses=${SKR},${SOL}&vs_currencies=usd&include_market_cap=true&include_24hr_vol=true&include_24hr_change=true&include_last_updated_at=true`);
await call('onchain-simple-token-price__skr-sol', `/onchain/simple/networks/solana/token_price/${SKR},${SOL}?include_market_cap=true&mcap_fdv_fallback=true&include_24hr_vol=true&include_24hr_price_change=true&include_total_reserve_in_usd=true`);

await call('search__skr', `/search?query=SKR`, { max: 3 });
await call('onchain-search-pools__skr-mint', `/onchain/search/pools?query=${SKR}&network=solana&include=base_token,quote_token,dex`, { max: 2 });

await call('onchain-token__skr-with-top-pools', `/onchain/networks/solana/tokens/${SKR}?include=top_pools&include_composition=true`, { max: 2 });
await call('onchain-token-info__skr', `/onchain/networks/solana/tokens/${SKR}/info`);
await call('onchain-tokens-multi__skr-sol-bonk', `/onchain/networks/solana/tokens/multi/${SKR},${SOL},${BONK}?include=top_pools`, { max: 3 });
await call('onchain-token-info__tslax-tokenized-stock', `/onchain/networks/solana/tokens/${TSLAX}/info`);
await call('onchain-token-info__bonk', `/onchain/networks/solana/tokens/${BONK}/info`);

const topPools = await call('onchain-token-top-pools__skr', `/onchain/networks/solana/tokens/${SKR}/pools?include=base_token,quote_token,dex&sort=h24_volume_usd_liquidity_desc`, { max: 3 });
const skrPool = get(topPools.body, 'data.0.attributes.address');
ctx.skrPool = skrPool;
console.log('   top SKR pool:', skrPool, get(topPools.body, 'data.0.attributes.name'));
if (skrPool) {
  await call('onchain-pool__skr-top-pool', `/onchain/networks/solana/pools/${skrPool}?include=base_token,quote_token,dex&include_volume_breakdown=true&include_composition=true`);
  await call('onchain-pool-info__skr-top-pool', `/onchain/networks/solana/pools/${skrPool}/info`);
  await call('onchain-pools-multi__skr-top-pool', `/onchain/networks/solana/pools/multi/${skrPool}?include=base_token,quote_token,dex`);
  await call('onchain-pool-ohlcv__skr-hour-x24', `/onchain/networks/solana/pools/${skrPool}/ohlcv/hour?aggregate=1&limit=24&currency=usd`, { max: 6 });
  await call('onchain-pool-trades__skr-top-pool', `/onchain/networks/solana/pools/${skrPool}/trades?trade_volume_in_usd_greater_than=0`, { max: 5 });
  await call('onchain-pool-trades__skr-top-pool-paged-7d', `/onchain/networks/solana/pools/${skrPool}/trades?trading_period=7d&per_page=20`, { max: 5, note: 'Analyst-only params: trading_period, cursor, per_page' });
  await call('error__liquidity-events-unsupported-dex-400', `/onchain/networks/solana/pools/${skrPool}/liquidity_events?per_page=5`, { max: 3, note: 'Real error: liquidity events exist only for PumpSwap and Meteora DAMM v2 pools on Solana; the SKR/USDC Orca pool returns 400.' });
}
await call('onchain-token-ohlcv__skr-minute-15m', `/onchain/networks/solana/tokens/${SKR}/ohlcv/minute?aggregate=15&limit=96&currency=usd`, { max: 6 });
await call('onchain-token-ohlcv__skr-hour-x48', `/onchain/networks/solana/tokens/${SKR}/ohlcv/hour?aggregate=1&limit=48&currency=usd`, { max: 6, note: '48 hourly candles (trimmed to 6 rows here); used by the verdict recipe sparkline' });
await call('onchain-token-ohlcv__skr-day-30', `/onchain/networks/solana/tokens/${SKR}/ohlcv/day?aggregate=1&limit=30&currency=usd`, { max: 6 });
await call('onchain-token-trades__skr', `/onchain/networks/solana/tokens/${SKR}/trades?per_page=20`, { max: 5 });
const traders_ = await call('onchain-top-traders__skr', `/onchain/networks/solana/tokens/${SKR}/top_traders?traders=5&sort=realized_pnl_usd_desc&include_address_label=true`, { max: 5 });

const holders = await call('onchain-top-holders__skr', `/onchain/networks/solana/tokens/${SKR}/top_holders?holders=10&include_pnl_details=true`, { max: 5 });
await call('onchain-holders-chart__skr-30d', `/onchain/networks/solana/tokens/${SKR}/holders_chart?days=30`, { max: 6 });

const newPools = await call('onchain-new-pools__solana', `/onchain/networks/solana/new_pools?include=base_token,quote_token,dex`, { max: 3 });
const trending = await call('onchain-trending-pools__solana-1h', `/onchain/networks/solana/trending_pools?duration=1h&include=base_token,quote_token,dex`, { max: 3 });
{
  const cands = [...(trending.body?.data || []), ...(newPools.body?.data || [])].filter((p) => ['pumpswap', 'meteora-damm-v2'].includes(p.relationships?.dex?.data?.id));
  for (const cand of cands) {
    const addr = cand.attributes.address;
    const r = await fetch(`${BASE}/onchain/networks/solana/pools/${addr}/liquidity_events?per_page=5`, { headers: { 'x-cg-pro-api-key': KEY, accept: 'application/json' } });
    const j = await r.json();
    console.log('   liquidity-events candidate', addr.slice(0, 8) + '…', cand.relationships.dex.data.id, r.status, (j.data || []).length);
    if (r.status === 200 && (j.data || []).length > 0) {
      ctx.liqPool = addr;
      await call('onchain-pool-liquidity-events__pumpswap-or-damm-v2-pool', `/onchain/networks/solana/pools/${addr}/liquidity_events?per_page=5`, { max: 3, note: 'Liquidity events (add/remove) - Solana pools on PumpSwap or Meteora DAMM v2 only; history from May 2026.' });
      break;
    }
    await sleep(200);
  }
}
await call('onchain-megafilter__solana-screen', `/onchain/pools/megafilter?networks=solana&sort=h24_volume_usd_desc&reserve_in_usd_min=50000&h24_volume_usd_min=100000&pool_created_hour_max=720&top_10_holders_percentage_max=60&include=base_token,quote_token,dex`, { max: 3, note: 'Screen: pools on Solana, TVL>=50k, 24h volume>=100k, younger than 30 days (720h), top-10 holders <=60%.' });
await call('onchain-megafilter__solana-rwa-stock-quote', `/onchain/pools/megafilter?networks=solana&quote_token_preset=rwa_stock&sort=h24_volume_usd_desc&include=base_token,quote_token,dex`, { max: 3, note: 'quote_token_preset=rwa_stock filters pools whose quote token is in the RWA stock group' });
await call('onchain-tokens-info-recently-updated__solana', `/onchain/tokens/info_recently_updated?network=solana&include=network`, { max: 3 });

{
  const mf = await fetch(`${BASE}/onchain/pools/megafilter?networks=solana&top_10_holders_percentage_min=80&pool_created_hour_max=72&reserve_in_usd_min=1000&sort=h24_volume_usd_desc&include=base_token`, { headers: { 'x-cg-pro-api-key': KEY, accept: 'application/json' } });
  const mj = await mf.json();
  const pools = (mj.data || []).slice(0, 12);
  console.log('   risky-scan megafilter status', mf.status, 'pools', pools.length);
  let pick = null;
  for (const p of pools) {
    const mint = get(p, 'relationships.base_token.data.id')?.replace(/^solana_/, '');
    if (!mint) continue;
    const r = await fetch(`${BASE}/onchain/networks/solana/tokens/${mint}/info`, { headers: { 'x-cg-pro-api-key': KEY, accept: 'application/json' } });
    if (r.status !== 200) continue;
    const a = (await r.json())?.data?.attributes;
    if (!a) continue;
    const flags = (a.mint_authority === 'yes' ? 1 : 0) + (a.freeze_authority === 'yes' ? 1 : 0) + (parseFloat(a.holders?.distribution_percentage?.top_10 || '0') >= 80 ? 1 : 0);
    console.log('   candidate', mint.slice(0, 8) + '…', 'mint:', a.mint_authority, 'freeze:', a.freeze_authority, 'top10:', a.holders?.distribution_percentage?.top_10, 'honeypot:', a.is_honeypot, 'gt:', a.gt_score, 'flags', flags);
    if (!pick || flags > pick.flags) pick = { mint, flags };
    if (flags >= 2) break;
    await sleep(200);
  }
  if (pick) {
    ctx.riskyMint = pick.mint;
    await call('onchain-token-info__young-concentrated-token', `/onchain/networks/solana/tokens/${pick.mint}/info`, { note: 'A young Solana token picked via megafilter (top-10 holders >= 80%, pool younger than 72h) at fetch time - example of a high-risk profile.' });
    await call('onchain-token-top-pools__young-concentrated-token', `/onchain/networks/solana/tokens/${pick.mint}/pools?include=base_token,quote_token,dex`, { max: 2 });
    await call('onchain-top-holders__young-concentrated-token', `/onchain/networks/solana/tokens/${pick.mint}/top_holders?holders=10`, { max: 5 });
  }
}

{
  const traders = get(traders_.body, 'data.attributes.traders') || [];
  const w = (traders.find((t) => t.address && t.total_buy_count > 0 && t.total_buy_count < 3000) || traders[0] || {}).address;
  ctx.wallet = w;
  console.log('   sample wallet (public on-chain top SKR trader):', w);
  if (w) {
    await call('onchain-wallet-balances__solana', `/onchain/wallets/${w}/balances?networks=solana&per_page=10`, { max: 5 });
    await call('onchain-wallet-balances__solana-native-only', `/onchain/wallets/${w}/balances?networks=solana&token_type=native`, { max: 3, note: 'Native SOL: token_type native, address 11111111111111111111111111111111.' });
    await call('onchain-wallet-pnl__solana', `/onchain/wallets/${w}/pnl?networks=solana&per_page=10`, { max: 4 });
    await call('onchain-wallet-transfers__solana', `/onchain/networks/solana/wallets/${w}/transfers?per_page=5`, { max: 3 });
    await call('onchain-wallet-trades__solana', `/onchain/networks/solana/wallets/${w}/trades?per_page=5`, { max: 3 });
  }
}

await call('coins-contract__solana-skr', `/coins/solana/contract/${SKR}`, { max: 3 });
await call('coins-id__seeker', `/coins/seeker?localization=false&tickers=false&market_data=true&community_data=false&developer_data=false&sparkline=false`, { max: 3 });
await call('coins-markets__seeker-sparkline', `/coins/markets?vs_currency=usd&ids=seeker&sparkline=true&price_change_percentage=1h,24h,7d`, { max: 2 });
await call('coins-market-chart__seeker-7d', `/coins/seeker/market_chart?vs_currency=usd&days=7`, { max: 4 });
await call('coins-ohlc__seeker-7d', `/coins/seeker/ohlc?vs_currency=usd&days=7`, { max: 4 });
await call('coins-contract-market-chart__solana-skr-1d', `/coins/solana/contract/${SKR}/market_chart?vs_currency=usd&days=1`, { max: 4 });
{
  const r = await fetch(`${BASE}/coins/categories/list`, { headers: { 'x-cg-pro-api-key': KEY, accept: 'application/json' } });
  const j = await r.json();
  const sub = (Array.isArray(j) ? j : []).filter((c) => /tokeniz|real world|rwa|stock|etf/i.test(`${c.category_id} ${c.name}`));
  const out = JSON.stringify(sub, null, 2) + '\n';
  fs.writeFileSync(path.join(OUT_DIR, 'coins-categories-list__filtered-tokenized-rwa.json'), out);
  index.push({ file: 'coins-categories-list__filtered-tokenized-rwa.json', request: '/coins/categories/list', status: r.status, bytes_full_body: 'n/a', bytes_fixture: out.length, upstream_cache_control: r.headers.get('cache-control'), fetched_at: new Date().toISOString(), note: 'FILTERED by us to categories whose id/name match tokeniz|real world|rwa|stock|etf (full list is ~54 KB)' });
  console.log(String(r.status).padEnd(4), 'coins-categories-list__filtered-tokenized-rwa', sub.length, 'entries');
}

await call('rwas-list__stock', `/rwas/list?asset_type=stock`, { max: 5 });
await call('rwas-markets__tsla', `/rwas/markets?symbols=tsla`, { max: 2 });
await call('rwas-id__tesla-with-tokens', `/rwas/tesla?tokens=true&tokenized_market_data=true`, { max: 4 });
await call('rwas-tickers__tesla', `/rwas/tesla/tickers?order=volume_desc`, { max: 3 });
await call('rwas-market-chart__tesla-7d', `/rwas/tesla/market_chart?days=7&interval=daily`, { max: 4 });
await call('rwas-issuers-list', `/rwas/issuers/list`, { max: 5 });
await call('rwas-issuer__xstocks', `/rwas/issuers/xstocks-ecosystem`, { max: 3 });

await call('search-trending', `/search/trending`, { max: 2 });

await call('error__onchain-token-not-found-404', `/onchain/networks/solana/tokens/11111111111111111111111111111112/info`, { max: 3, note: 'Example of an unknown token.' });
await call('error__missing-param-422', `/simple/price?ids=solana`, { max: 3, note: 'Missing required vs_currencies param: HTTP 422 with a flat {"error": ...} body.' });
await call('error__top-holders-over-limit-401', `/onchain/networks/solana/tokens/${SKR}/top_holders?holders=41`, { max: 3, note: 'Over-limit parameter: HTTP 401 with the onchain {"status": ...} body, although the key is fine.' });
await call('error__bad-network-404', `/onchain/networks/not-a-network/tokens/${SKR}/info`, { max: 3, note: 'Unknown network id. The proxy itself answers 404 `not_found` for any network other than `solana`.' });

fs.writeFileSync(path.join(OUT_DIR, '_index.json'), JSON.stringify({ generated_at: new Date().toISOString(), source: 'pro-api.coingecko.com (hackathon Analyst-equivalent key); trimmed', context: ctx, fixtures: index }, null, 2) + '\n');
console.log('DONE', index.length, 'fixtures');
