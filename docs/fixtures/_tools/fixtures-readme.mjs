import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const idx = JSON.parse(fs.readFileSync(`${ROOT}/_index.json`, 'utf8'));

const analyst = [
  /\/onchain\/networks\/[^/]+\/tokens\/[^/]+\/ohlcv\//,
  /\/onchain\/networks\/[^/]+\/tokens\/[^/]+\/trades/,
  /\/onchain\/networks\/[^/]+\/tokens\/[^/]+\/top_holders/,
  /\/onchain\/networks\/[^/]+\/tokens\/[^/]+\/holders_chart/,
  /\/onchain\/networks\/[^/]+\/tokens\/[^/]+\/top_traders/,
  /\/onchain\/networks\/[^/]+\/pools\/[^/]+\/liquidity_events/,
  /\/onchain\/pools\/megafilter/,
  /\/onchain\/wallets\//,
  /\/onchain\/networks\/[^/]+\/wallets\//,
];

function plan(row) {
  const p = row.request.split('?')[0];
  if (/pools\/[^/]+\/trades$/.test(p) && row.request.includes('trading_period')) return 'Analyst (paging params); base call is Demo';
  if (analyst.some((r) => r.test(p))) return 'Analyst';
  if (/^\/rwas\/[^/]+\/(tickers|market_chart)/.test(p)) return 'Paid (Basic and up)';
  if (p.startsWith('/onchain/')) return 'Demo key';
  if (p.startsWith('/rwas/')) return 'Demo key';
  return 'Keyless works, Demo key';
}

const lines = [];
lines.push('# Fixtures');
lines.push('');
lines.push(`Real CoinGecko responses captured on ${idx.generated_at.slice(0, 10)} with the hackathon key via \`pro-api.coingecko.com\`, trimmed: long arrays cut to a few items, long strings and currency maps shortened. Field names and value formats are unchanged. The market numbers are a snapshot, so test against the shape, not the values. Addresses are public on-chain addresses. \`_tools/make-fixtures.mjs\` re-fetches everything with the key from \`proxy/.dev.vars\`.`);
lines.push('');
lines.push('| File | Request (call it through the proxy as `/cg` + path) | HTTP | Plan | Notes |');
lines.push('| --- | --- | --- | --- | --- |');
for (const r of idx.fixtures) {
  lines.push(`| \`${r.file}\` | \`${r.request}\` | ${r.status} | ${plan(r)} | ${r.note || ''} |`);
}
lines.push('');
lines.push('Identifiers used:');
lines.push('');
lines.push('| What | Value |');
lines.push('| --- | --- |');
lines.push('| SKR mint (coin id `seeker`) | `SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3` |');
lines.push('| Wrapped SOL | `So11111111111111111111111111111111111111112` |');
lines.push('| USDC | `EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v` |');
lines.push('| BONK | `DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263` |');
lines.push('| Tesla xStock (RWA id `tesla`, coin id `tesla-xstock`) | `XsDoVfqeBukxuZHWhdvWHBhgEHjGNst4MLodqsJHzoB` |');
lines.push(`| SKR top pool (Orca SKR/USDC) | \`${idx.context.skrPool || ''}\` |`);
if (idx.context.liqPool) lines.push(`| Pool with liquidity events (PumpSwap) | \`${idx.context.liqPool}\` |`);
if (idx.context.riskyMint) lines.push(`| Young token with concentrated holders | \`${idx.context.riskyMint}\` |`);
if (idx.context.wallet) lines.push(`| Sample wallet (a top SKR trader) | \`${idx.context.wallet}\` |`);
lines.push('');
fs.writeFileSync(`${ROOT}/README.md`, lines.join('\n') + '\n');
console.log('wrote README.md with', idx.fixtures.length, 'rows');
