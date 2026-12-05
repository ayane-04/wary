// usage: node scripts/smoke.mjs <proxy url>   (app id from APP_ID or the git-ignored .app-id)
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const base = (process.argv[2] ?? 'http://127.0.0.1:8787').replace(/\/$/, '');
const here = path.dirname(fileURLToPath(import.meta.url));
let appId = process.env.APP_ID ?? '';
if (!appId) {
  try {
    appId = fs.readFileSync(path.join(here, '..', '.app-id'), 'utf8').trim();
  } catch {
    appId = '';
  }
}

const SKR = 'SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3';
const SOL = 'So11111111111111111111111111111111111111112';
const POOL = 'VY1ZQXjqBwvuWgVfTfhqanJe96GGoQrX7xZZDrWPGiT';
const WALLET = '4GQeEya6ZTwvXre4Br6ZfDyfe2WQMkcDz2QbkJZazVqS';
const calls = [
  ['health', '/health', false],
  ['privacy page', '/privacy', false],
  ['terms page', '/terms', false],
  ['price (onchain)', `/cg/onchain/simple/networks/solana/token_price/${SKR},${SOL}?include_24hr_price_change=true`],
  ['price (coin)', '/cg/simple/price?ids=seeker,solana&vs_currencies=usd&include_24hr_change=true'],
  ['token info', `/cg/onchain/networks/solana/tokens/${SKR}/info`],
  ['token + top pools', `/cg/onchain/networks/solana/tokens/${SKR}?include=top_pools&include_composition=true`],
  ['token pools', `/cg/onchain/networks/solana/tokens/${SKR}/pools?include=base_token,quote_token,dex`],
  ['pool', `/cg/onchain/networks/solana/pools/${POOL}?include_volume_breakdown=true`],
  ['pool trades', `/cg/onchain/networks/solana/pools/${POOL}/trades`],
  ['pool ohlcv', `/cg/onchain/networks/solana/pools/${POOL}/ohlcv/hour?aggregate=1&limit=24`],
  ['top holders (Analyst)', `/cg/onchain/networks/solana/tokens/${SKR}/top_holders?holders=10`],
  ['token trades (Analyst)', `/cg/onchain/networks/solana/tokens/${SKR}/trades?per_page=50`],
  ['token ohlcv (Analyst)', `/cg/onchain/networks/solana/tokens/${SKR}/ohlcv/hour?aggregate=1&limit=48`],
  ['wallet balances (Analyst)', `/cg/onchain/wallets/${WALLET}/balances?networks=solana&per_page=5`],
  ['search pools', `/cg/onchain/search/pools?query=${SKR}&network=solana`],
  ['new pools', '/cg/onchain/networks/solana/new_pools'],
  ['coin data', '/cg/coins/seeker?localization=false&tickers=false&community_data=false&developer_data=false'],
  ['rwa tesla', '/cg/rwas/tesla?tokens=true&tokenized_market_data=true'],
];
const negatives = [
  ['no app header -> 403', '/cg/simple/price?ids=solana&vs_currencies=usd', 403, { app: false }],
  ['non-allowlisted path -> 404', '/cg/key', 404, {}],
  ['credential param -> 400', '/cg/simple/price?ids=solana&vs_currencies=usd&x_cg_pro_api_key=x', 400, {}],
  ['other network -> 404', `/cg/onchain/networks/eth/tokens/${SKR}/info`, 404, {}],
];

async function hit(p, withApp = true) {
  const t = performance.now();
  const res = await fetch(base + p, { headers: withApp && appId ? { 'x-longtail-app': appId } : {} });
  const body = await res.arrayBuffer();
  return { res, ms: Math.round(performance.now() - t), bytes: body.byteLength, text: new TextDecoder().decode(body.slice(0, 400)) };
}

let failed = 0;
console.log(`proxy: ${base}   app id: ${appId ? 'loaded' : 'MISSING (set APP_ID or create proxy/.app-id)'}`);
for (const [name, p, app = true] of calls) {
  try {
    const r = await hit(p, app);
    let status = String(r.res.status);
    if (r.res.status === 403 && r.text.includes('plan_restricted')) status = 'plan';
    const ok = r.res.status === 200 || status === 'plan';
    if (!ok) failed++;
    console.log(`${ok ? 'ok  ' : 'FAIL'} ${status.padEnd(4)} ${String(r.ms).padStart(5)} ms ${String(r.bytes).padStart(8)} B  ${(r.res.headers.get('x-proxy-cache') ?? '-').padEnd(6)} ${name}`);
  } catch (e) {
    failed++;
    console.log(`FAIL ERR  ${name}: ${e instanceof Error ? e.message : e}`);
  }
}
for (const [name, p, want, opts] of negatives) {
  const r = await hit(p, opts.app !== false);
  const ok = r.res.status === want;
  if (!ok) failed++;
  console.log(`${ok ? 'ok  ' : 'FAIL'} ${String(r.res.status).padEnd(4)} (expected ${want}) ${name}`);
}
console.log(failed === 0 ? 'ALL GOOD' : `${failed} check(s) failed`);
process.exit(failed === 0 ? 0 : 1);
