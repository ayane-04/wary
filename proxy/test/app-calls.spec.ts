import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { SKR, SOL, call, makeEnv, mockUpstream, resetAll } from './helpers';

beforeEach(() => resetAll());
afterEach(() => resetAll());

// Mirrors app/src/main/java/app/wary/data/cg/CoinGeckoApi.kt.
const APP_CALLS: Array<[string, Record<string, string>]> = [
  [`/onchain/networks/solana/tokens/${SKR}/info`, {}],
  [`/onchain/networks/solana/tokens/${SKR}`, { include: 'top_pools', include_composition: 'true' }],
  [`/onchain/networks/solana/tokens/${SKR}/top_holders`, { holders: '20' }],
  [`/onchain/networks/solana/tokens/${SKR}/trades`, { trading_period: '1d', trade_volume_in_usd_greater_than: '100.0' }],
  [`/onchain/networks/solana/tokens/${SKR}/ohlcv/hour`, { aggregate: '1', limit: '100', currency: 'usd' }],
  [`/onchain/networks/solana/pools/${SOL}`, { include_volume_breakdown: 'true' }],
  [`/onchain/networks/solana/pools/${SOL}/liquidity_events`, { kind: 'add', per_page: '20' }],
  [
    `/onchain/simple/networks/solana/token_price/${SKR},${SOL}`,
    { include_market_cap: 'true', include_24hr_vol: 'true', include_24hr_price_change: 'true', include_total_reserve_in_usd: 'true' },
  ],
  [`/onchain/wallets/${SOL}/balances`, { networks: 'solana', per_page: '100', sort: 'value_usd_desc' }],
  ['/onchain/networks/solana/new_pools', { page: '1' }],
  ['/search', { query: 'skr' }],
  ['/onchain/search/pools', { query: 'bonk', network: 'solana' }],
  ['/coins/seeker', { localization: 'false', tickers: 'false', market_data: 'false', community_data: 'false', developer_data: 'false', sparkline: 'false' }],
];

describe('the calls the Android app makes', () => {
  it('all pass the allowlist and reach CoinGecko with their parameters intact', async () => {
    const { calls } = mockUpstream();
    const env = makeEnv({ RATE_LIMIT_PER_MINUTE: '100000', CLIENT_UPSTREAM_PER_MINUTE: '100000' });
    for (const [path, query] of APP_CALLS) {
      const qs = new URLSearchParams(query).toString();
      const res = await call(`/cg${path}${qs ? `?${qs}` : ''}`, { env });
      expect(res.status, path).toBe(200);
      const sent = new URL(calls[calls.length - 1]!.url).searchParams;
      for (const [k, v] of Object.entries(query)) expect(sent.get(k), `${path} ${k}`).toBe(v);
    }
    expect(calls).toHaveLength(APP_CALLS.length);
  });
});
