import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { ROUTE_DEFS } from '../src/index';
import { APP_ID, SKR, call, json, makeEnv, mockUpstream, resetAll, samplePath } from './helpers';

beforeEach(() => resetAll());
afterEach(() => resetAll());

describe('health', () => {
  it('GET /health -> {ok:true} without the app header and without touching CoinGecko', async () => {
    const { calls } = mockUpstream();
    const res = await call('/health', { app: false });
    expect(res.status).toBe(200);
    expect(await res.json()).toEqual({ ok: true });
    expect(calls).toHaveLength(0);
  });

  it('health works even when the proxy is misconfigured', async () => {
    const res = await call('/health', { env: makeEnv({ COINGECKO_API_KEY: '', COINGECKO_PLAN: 'pro' }) });
    expect(res.status).toBe(200);
  });
});

describe('method handling', () => {
  for (const method of ['POST', 'PUT', 'PATCH', 'DELETE', 'OPTIONS']) {
    it(`${method} is rejected with 405 and Allow: GET`, async () => {
      const { calls } = mockUpstream();
      const res = await call('/cg/simple/price?ids=solana&vs_currencies=usd', { method });
      expect(res.status).toBe(405);
      expect(res.headers.get('allow')).toBe('GET');
      expect((await res.json()) as { error: string }).toMatchObject({ error: 'method_not_allowed' });
      expect(calls).toHaveLength(0);
    });
  }

  it('HEAD is rejected too (GET only)', async () => {
    const res = await call('/cg/ping', { method: 'HEAD' });
    expect(res.status).toBe(405);
  });
});

describe('allowlist', () => {
  it('unknown top-level paths are 404', async () => {
    for (const p of ['/', '/cg', '/cg/', '/foo', '/api/v3/ping', '/health/x']) {
      const res = await call(p);
      expect(res.status, p).toBe(404);
    }
  });

  it('non-allowlisted CoinGecko paths are 404 and never reach CoinGecko', async () => {
    const { calls } = mockUpstream();
    const blocked = [
      '/cg/key',
      '/cg/coins/list',
      '/cg/coins/list/new',
      '/cg/coins/top_gainers_losers',
      '/cg/coins/megafilter',
      '/cg/news',
      '/cg/insights',
      '/cg/exchanges',
      '/cg/global',
      '/cg/nfts/list',
      '/cg/derivatives',
      '/cg/asset_platforms',
      '/cg/onchain/categories',
      '/cg/onchain/networks',
      `/cg/onchain/networks/solana/dexes`,
      '/cg/coins/seeker/market_chart/range',
      `/cg/coins/solana/contract/${SKR}/market_chart/range`,
      '/cg/onchain/networks/new_pools',
      '/cg/onchain/networks/trending_pools',
      '/cg/rwas/issuers',
      '/cg/rwas/list/extra',
      `/cg/onchain/networks/solana/tokens/${SKR}/unknown_leaf`,
    ];
    for (const p of blocked) {
      const res = await call(p);
      expect(res.status, p).toBe(404);
      expect(((await res.json()) as { error: string }).error).toBe('not_found');
    }
    expect(calls).toHaveLength(0);
  });

  it('only the configured networks are reachable (default: solana)', async () => {
    const { calls } = mockUpstream();
    for (const net of ['eth', 'base', 'bsc', 'SOLANA', 'solana2']) {
      const res = await call(`/cg/onchain/networks/${net}/tokens/${SKR}/info`);
      expect(res.status, net).toBe(404);
    }
    expect((await call(`/cg/simple/token_price/ethereum?contract_addresses=${SKR}&vs_currencies=usd`)).status).toBe(404);
    expect((await call(`/cg/coins/ethereum/contract/${SKR}`)).status).toBe(404);
    expect(calls).toHaveLength(0);
  });

  it('ALLOWED_NETWORKS can widen the allowlist', async () => {
    mockUpstream();
    const env = makeEnv({ ALLOWED_NETWORKS: 'solana,base' });
    expect((await call(`/cg/onchain/networks/base/tokens/${SKR}/info`, { env })).status).toBe(200);
    expect((await call(`/cg/onchain/networks/eth/tokens/${SKR}/info`, { env })).status).toBe(404);
  });

  it('every allowlisted route is reachable with valid parameters', async () => {
    const { calls } = mockUpstream(() => json({ ok: true }));
    for (const def of ROUTE_DEFS) {
      const path = samplePath(def.pattern);
      const res = await call(`/cg${path}`, { env: makeEnv({ RATE_LIMIT_PER_MINUTE: '100000', CLIENT_UPSTREAM_PER_MINUTE: '100000' }), ip: '198.51.100.9' });
      expect(res.status, def.pattern).toBe(200);
    }
    expect(calls).toHaveLength(ROUTE_DEFS.length);
    expect(calls[0]!.url).toBe('https://pro-api.coingecko.com/api/v3/ping');
  });

  it('literal routes win over id routes (/coins/markets, /coins/categories/list)', async () => {
    const { calls } = mockUpstream();
    await call('/cg/coins/markets?vs_currency=usd&ids=seeker');
    await call('/cg/coins/categories/list');
    await call('/cg/coins/categories');
    await call('/cg/coins/seeker?localization=false');
    expect(calls.map((c) => c.url)).toEqual([
      'https://pro-api.coingecko.com/api/v3/coins/markets?ids=seeker&vs_currency=usd',
      'https://pro-api.coingecko.com/api/v3/coins/categories/list',
      'https://pro-api.coingecko.com/api/v3/coins/categories',
      'https://pro-api.coingecko.com/api/v3/coins/seeker?localization=false',
    ]);
  });

  it('timeframe must be one of day/hour/minute/second', async () => {
    mockUpstream();
    expect((await call(`/cg/onchain/networks/solana/pools/${SKR}/ohlcv/hour`)).status).toBe(200);
    expect((await call(`/cg/onchain/networks/solana/pools/${SKR}/ohlcv/week`)).status).toBe(404);
  });

  it('multi-token and multi-pool lists are capped at 50 addresses', async () => {
    mockUpstream();
    const fifty = Array.from({ length: 50 }, () => SKR).join(',');
    const fiftyOne = Array.from({ length: 51 }, () => SKR).join(',');
    expect((await call(`/cg/onchain/networks/solana/tokens/multi/${fifty}`)).status).toBe(200);
    expect((await call(`/cg/onchain/networks/solana/tokens/multi/${fiftyOne}`)).status).toBe(404);
    expect((await call(`/cg/onchain/networks/solana/pools/multi/${fifty}`)).status).toBe(200);
    expect((await call(`/cg/onchain/networks/solana/pools/multi/${fiftyOne}`)).status).toBe(404);
  });

  it('price lists are capped at 100 addresses and each must look like an address', async () => {
    mockUpstream();
    const ok = Array.from({ length: 100 }, () => SKR).join(',');
    const tooMany = Array.from({ length: 101 }, () => SKR).join(',');
    expect((await call(`/cg/onchain/simple/networks/solana/token_price/${ok}`)).status).toBe(200);
    expect((await call(`/cg/onchain/simple/networks/solana/token_price/${tooMany}`)).status).toBe(404);
    expect((await call(`/cg/onchain/simple/networks/solana/token_price/${SKR},short`)).status).toBe(404);
  });
});

describe('path validation', () => {
  it('rejects malformed paths with 400 and never calls CoinGecko', async () => {
    const { calls } = mockUpstream();
    const bad = [
      '/cg/simple//price',
      '/cg/simple/price/',
      '/cg/simple%2Fprice',
      '/cg/simple/pr%00ice',
      '/cg/simple/pri%ZZce',
      '/cg/simple/price%5Cx',
      '/cg/coins/éclair',
    ];
    for (const p of bad) {
      const res = await call(p);
      expect(res.status, p).toBe(400);
      expect(((await res.json()) as { error: string }).error).toBe('invalid_path');
    }
    expect(calls).toHaveLength(0);
  });

  it('dot segments cannot be used to reach non-allowlisted endpoints', async () => {
    const { calls } = mockUpstream();
    for (const p of ['/cg/simple/../key', '/cg/simple/%2e%2e/key', '/cg/simple/%2E%2E/key', '/cg/./key']) {
      const res = await call(p);
      expect([400, 404], p).toContain(res.status);
    }
    expect(calls).toHaveLength(0);
  });

  it('percent-encoded unreserved characters are canonicalised (same cache key)', async () => {
    const { calls } = mockUpstream();
    await call('/cg/coins/seek%65r');
    expect(calls[0]!.url).toBe('https://pro-api.coingecko.com/api/v3/coins/seeker');
  });
});

describe('proxy contract basics', () => {
  it('a successful request returns CoinGecko JSON untouched', async () => {
    const body = { solana: { usd: 57.58, usd_24h_change: -14.27 } };
    mockUpstream(() => json(body));
    const res = await call('/cg/simple/price?ids=solana&vs_currencies=usd&include_24hr_change=true');
    expect(res.status).toBe(200);
    expect(await res.json()).toEqual(body);
    expect(res.headers.get('content-type')).toContain('application/json');
    expect(res.headers.get('x-proxy-cache')).toBe('MISS');
  });

  it('works with the documented header value', async () => {
    mockUpstream();
    const res = await call('/cg/ping', { headers: { 'x-longtail-app': APP_ID } });
    expect(res.status).toBe(200);
  });
});
