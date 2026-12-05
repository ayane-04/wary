import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { SKR, SOL, TEST_KEY, call, json, makeEnv, mockUpstream, resetAll } from './helpers';

beforeEach(() => resetAll());
afterEach(() => resetAll());

describe('key injection per plan', () => {
  it('pro (any paid plan): pro-api.coingecko.com + x-cg-pro-api-key', async () => {
    const { calls } = mockUpstream();
    await call('/cg/simple/price?ids=solana&vs_currencies=usd', { env: makeEnv({ COINGECKO_PLAN: 'pro' }) });
    expect(calls).toHaveLength(1);
    expect(calls[0]!.url).toBe('https://pro-api.coingecko.com/api/v3/simple/price?ids=solana&vs_currencies=usd');
    expect(calls[0]!.headers.get('x-cg-pro-api-key')).toBe(TEST_KEY);
    expect(calls[0]!.headers.get('x-cg-demo-api-key')).toBeNull();
  });

  it('demo: api.coingecko.com + x-cg-demo-api-key', async () => {
    const { calls } = mockUpstream();
    await call('/cg/simple/price?ids=solana&vs_currencies=usd', { env: makeEnv({ COINGECKO_PLAN: 'demo' }) });
    expect(calls[0]!.url).toBe('https://api.coingecko.com/api/v3/simple/price?ids=solana&vs_currencies=usd');
    expect(calls[0]!.headers.get('x-cg-demo-api-key')).toBe(TEST_KEY);
    expect(calls[0]!.headers.get('x-cg-pro-api-key')).toBeNull();
  });

  it('public (keyless): api.coingecko.com and NO key header at all', async () => {
    const { calls } = mockUpstream();
    await call('/cg/simple/price?ids=solana&vs_currencies=usd', { env: makeEnv({ COINGECKO_PLAN: 'public', COINGECKO_API_KEY: '' }) });
    expect(calls[0]!.url).toBe('https://api.coingecko.com/api/v3/simple/price?ids=solana&vs_currencies=usd');
    expect(calls[0]!.headers.get('x-cg-pro-api-key')).toBeNull();
    expect(calls[0]!.headers.get('x-cg-demo-api-key')).toBeNull();
  });

  it('public plan ignores a stray key rather than sending it', async () => {
    const { calls } = mockUpstream();
    await call('/cg/ping', { env: makeEnv({ COINGECKO_PLAN: 'public' }) });
    expect(calls[0]!.headers.get('x-cg-pro-api-key')).toBeNull();
    expect(calls[0]!.headers.get('x-cg-demo-api-key')).toBeNull();
  });

  it('plan is case-insensitive and defaults sensibly', async () => {
    const { calls } = mockUpstream();
    await call('/cg/ping', { env: makeEnv({ COINGECKO_PLAN: ' PRO ' }) });
    expect(calls[0]!.url.startsWith('https://pro-api.coingecko.com')).toBe(true);
    await call('/cg/search?query=a', { env: makeEnv({ COINGECKO_PLAN: undefined }) });
    expect(calls[1]!.url.startsWith('https://api.coingecko.com')).toBe(true);
    expect(calls[1]!.headers.get('x-cg-demo-api-key')).toBe(TEST_KEY);
    await call('/cg/search?query=b', { env: makeEnv({ COINGECKO_PLAN: undefined, COINGECKO_API_KEY: undefined }) });
    expect(calls[2]!.headers.get('x-cg-demo-api-key')).toBeNull();
    expect(calls[2]!.headers.get('x-cg-pro-api-key')).toBeNull();
  });
});

describe('plan gate for paid-only endpoints', () => {
  const paidPaths = [
    `/cg/onchain/networks/solana/tokens/${SKR}/top_holders`,
    `/cg/onchain/networks/solana/tokens/${SKR}/holders_chart`,
    `/cg/onchain/networks/solana/tokens/${SKR}/top_traders`,
    `/cg/onchain/networks/solana/tokens/${SKR}/trades`,
    `/cg/onchain/networks/solana/tokens/${SKR}/ohlcv/hour`,
    `/cg/onchain/networks/solana/pools/${SKR}/liquidity_events`,
    `/cg/onchain/wallets/${SKR}/balances?networks=solana`,
    `/cg/onchain/wallets/${SKR}/pnl?networks=solana`,
    '/cg/onchain/pools/megafilter?networks=solana',
    '/cg/rwas/tesla/tickers',
  ];

  it('demo/public proxies answer 403 plan_restricted locally and spend no quota', async () => {
    const { calls } = mockUpstream();
    for (const plan of ['demo', 'public']) {
      for (const p of paidPaths) {
        const res = await call(p, { env: makeEnv({ COINGECKO_PLAN: plan, COINGECKO_API_KEY: plan === 'demo' ? TEST_KEY : '' }) });
        expect(res.status, `${plan} ${p}`).toBe(403);
        expect(((await res.json()) as { error: string }).error).toBe('plan_restricted');
      }
    }
    expect(calls).toHaveLength(0);
  });

  it('pro proxies allow them', async () => {
    const { calls } = mockUpstream();
    for (const p of paidPaths) {
      const res = await call(p, { env: makeEnv({ RATE_LIMIT_PER_MINUTE: '1000', CLIENT_UPSTREAM_PER_MINUTE: '1000' }) });
      expect(res.status, p).toBe(200);
    }
    expect(calls).toHaveLength(paidPaths.length);
  });

  it('Demo-capable endpoints still work on a demo proxy', async () => {
    mockUpstream();
    const env = makeEnv({ COINGECKO_PLAN: 'demo', RATE_LIMIT_PER_MINUTE: '1000', CLIENT_UPSTREAM_PER_MINUTE: '1000' });
    for (const p of [`/cg/onchain/networks/solana/tokens/${SKR}/info`, `/cg/onchain/networks/solana/pools/${SKR}/trades`, `/cg/onchain/networks/solana/pools/${SKR}/ohlcv/hour`, '/cg/rwas/list']) {
      expect((await call(p, { env })).status, p).toBe(200);
    }
  });
});

describe('query forwarding', () => {
  it('canonicalises: sorted parameters, readable commas/colons, spaces as %20', async () => {
    const { calls } = mockUpstream();
    await call('/cg/rwas/markets?symbols=tsla,nvda&order=market_cap_desc&names=Micron%20Technology');
    expect(calls[0]!.url).toBe('https://pro-api.coingecko.com/api/v3/rwas/markets?names=Micron%20Technology&order=market_cap_desc&symbols=tsla,nvda');
  });

  it('keeps time values with colons readable', async () => {
    const { calls } = mockUpstream();
    await call(`/cg/onchain/networks/solana/tokens/${SKR}/trades/range?to=2026-12-02T10:00&from=2026-12-01T10:00`);
    expect(calls[0]!.url).toBe(`https://pro-api.coingecko.com/api/v3/onchain/networks/solana/tokens/${SKR}/trades/range?from=2026-12-01T10:00&to=2026-12-02T10:00`);
  });

  it('passes multi-address paths through unchanged', async () => {
    const { calls } = mockUpstream();
    await call(`/cg/onchain/simple/networks/solana/token_price/${SKR},${SOL}?include_24hr_price_change=true`);
    expect(calls[0]!.url).toBe(`https://pro-api.coingecko.com/api/v3/onchain/simple/networks/solana/token_price/${SKR},${SOL}?include_24hr_price_change=true`);
  });
});

describe('response passthrough', () => {
  it('returns the CoinGecko body byte for byte', async () => {
    const raw = '{"data":{"id":"solana_X","attributes":{"price_usd":"0.000000123456789012345678901234567890"}}}';
    mockUpstream(() => new Response(raw, { status: 200, headers: { 'content-type': 'application/json; charset=utf-8' } }));
    const res = await call(`/cg/onchain/networks/solana/tokens/${SKR}`);
    expect(res.status).toBe(200);
    expect(await res.text()).toBe(raw);
  });

  for (const status of [400, 401, 403, 404, 408, 422, 500, 503]) {
    it(`passes HTTP ${status} and its body through unchanged`, async () => {
      const body = { status: { error_code: status, error_message: `upstream says ${status}` } };
      mockUpstream(() => json(body, status));
      const res = await call(`/cg/onchain/networks/solana/tokens/${SKR}/info`);
      expect(res.status).toBe(status);
      expect(await res.json()).toEqual(body);
      expect(res.headers.get('cache-control')).toBe('no-store');
    });
  }

  it('passes CoinGecko 429 with Retry-After', async () => {
    const body = { status: { error_code: 429, error_message: "You've exceeded the Rate Limit." } };
    mockUpstream(() => json(body, 429, { 'retry-after': '37' }));
    const res = await call('/cg/simple/price?ids=solana&vs_currencies=usd');
    expect(res.status).toBe(429);
    expect(res.headers.get('retry-after')).toBe('37');
    expect(await res.json()).toEqual(body);
  });

  it('CoinGecko coin-level error shape (HTTP 422) is not rewritten', async () => {
    mockUpstream(() => json({ error: 'Missing parameter vs_currencies' }, 422));
    const res = await call('/cg/simple/price?ids=solana');
    expect(res.status).toBe(422);
    expect(await res.json()).toEqual({ error: 'Missing parameter vs_currencies' });
  });

  it('non-JSON bodies keep their content-type', async () => {
    mockUpstream(() => new Response('<html>oops</html>', { status: 502, headers: { 'content-type': 'text/html' } }));
    const res = await call('/cg/ping');
    expect(res.status).toBe(502);
    expect(res.headers.get('content-type')).toBe('text/html');
  });
});

describe('upstream failures', () => {
  it('network failure -> 502 upstream_unavailable (no internals leaked)', async () => {
    mockUpstream(() => {
      throw new TypeError('connect ECONNREFUSED 10.0.0.1:443 secret-host.internal');
    });
    const res = await call('/cg/ping');
    expect(res.status).toBe(502);
    const text = await res.text();
    expect(text).toContain('upstream_unavailable');
    expect(text).not.toContain('ECONNREFUSED');
    expect(text).not.toContain('secret-host');
  });

  it('timeout -> 504 upstream_timeout', async () => {
    mockUpstream(
      (c) =>
        new Promise<Response>((_resolve, reject) => {
          c.signal?.addEventListener('abort', () => reject(c.signal?.reason));
        }),
    );
    const res = await call('/cg/ping', { env: makeEnv({ UPSTREAM_TIMEOUT_MS: '500' }) });
    expect(res.status).toBe(504);
    expect(await res.json()).toMatchObject({ error: 'upstream_timeout' });
  });

  it('upstream redirects are not followed and become 502', async () => {
    mockUpstream(() => new Response(null, { status: 302, headers: { location: 'https://evil.example/steal' } }));
    const res = await call('/cg/ping');
    expect(res.status).toBe(502);
    expect(res.headers.get('location')).toBeNull();
  });

  it('oversized upstream bodies are refused', async () => {
    mockUpstream(() => new Response('x', { status: 200, headers: { 'content-length': String(50 * 1024 * 1024) } }));
    const res = await call('/cg/ping');
    expect(res.status).toBe(502);
  });

  it('an unexpected exception inside the Worker returns a generic 502', async () => {
    mockUpstream(() => {
      throw new Error('boom with a secret CG-xyz');
    });
    const res = await call('/cg/ping');
    expect(res.status).toBe(502);
    expect(await res.text()).not.toContain('CG-xyz');
  });
});
