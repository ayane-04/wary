import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { __resetStateForTests } from '../src/index';
import { SKR, call, json, makeEnv, mockUpstream, resetAll } from './helpers';

beforeEach(() => resetAll());
afterEach(() => resetAll());

const PRICE = '/cg/simple/price?ids=solana&vs_currencies=usd';
const INFO = `/cg/onchain/networks/solana/tokens/${SKR}/info`;

function advance(ms: number): void {
  vi.setSystemTime(Date.now() + ms);
}

describe('memory cache behaviour', () => {
  it('second identical request is a HIT and CoinGecko is called once', async () => {
    const { calls } = mockUpstream(() => json({ solana: { usd: 57.5 } }));
    const a = await call(PRICE);
    const b = await call(PRICE);
    expect(a.headers.get('x-proxy-cache')).toBe('MISS');
    expect(b.headers.get('x-proxy-cache')).toBe('HIT');
    expect(b.headers.get('x-proxy-cache-layer')).toBe('memory');
    expect(await a.json()).toEqual(await b.json());
    expect(calls).toHaveLength(1);
  });

  it('exposes the TTL to the client via Cache-Control (max-age <= route ttl) and Age on hits', async () => {
    mockUpstream();
    const a = await call(PRICE);
    expect(a.headers.get('cache-control')).toBe('public, max-age=30');
    const b = await call(PRICE);
    const maxAge = Number(/max-age=(\d+)/.exec(b.headers.get('cache-control') ?? '')?.[1]);
    expect(maxAge).toBeGreaterThan(0);
    expect(maxAge).toBeLessThanOrEqual(30);
    expect(Number(b.headers.get('age'))).toBeGreaterThanOrEqual(0);
  });

  it('different query -> separate entries; parameter order does not matter', async () => {
    const { calls } = mockUpstream();
    await call('/cg/simple/price?ids=solana&vs_currencies=usd');
    await call('/cg/simple/price?vs_currencies=usd&ids=solana');
    await call('/cg/simple/price?ids=bitcoin&vs_currencies=usd');
    expect(calls).toHaveLength(2);
  });

  it('entries expire after the per-endpoint TTL (price 30 s, token info 900 s)', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-05T00:00:00Z'));
    const { calls } = mockUpstream();

    await call(PRICE);
    await call(INFO);
    expect(calls).toHaveLength(2);

    advance(29_000);
    expect((await call(PRICE)).headers.get('x-proxy-cache')).toBe('HIT');
    advance(2_000);
    expect((await call(PRICE)).headers.get('x-proxy-cache')).toBe('MISS');
    expect((await call(INFO)).headers.get('x-proxy-cache')).toBe('HIT');
    expect(calls).toHaveLength(3);

    advance(880_000);
    expect((await call(INFO)).headers.get('x-proxy-cache')).toBe('MISS');
    expect(calls).toHaveLength(4);
  });

  it('only 200s (and short-lived 404s) are cached; errors are always retried', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-05T00:00:00Z'));
    let n = 0;
    const { calls } = mockUpstream(() => {
      n += 1;
      if (n === 1) return json({ error: 'bad' }, 500);
      if (n === 2) return json({ status: { error_code: 429 } }, 429, { 'retry-after': '5' });
      return json({ solana: { usd: 1 } });
    });
    expect((await call(PRICE)).status).toBe(500);
    expect((await call(PRICE)).status).toBe(429);
    expect((await call(PRICE)).status).toBe(200);
    expect((await call(PRICE)).headers.get('x-proxy-cache')).toBe('HIT');
    expect(calls).toHaveLength(3);
  });

  it('404 (unknown token) is cached for 10 s only', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-05T00:00:00Z'));
    const { calls } = mockUpstream(() => json({ status: { error_code: 404, error_message: 'Not found' } }, 404));
    const a = await call(INFO);
    expect(a.status).toBe(404);
    expect(a.headers.get('cache-control')).toBe('no-store');
    const b = await call(INFO);
    expect(b.status).toBe(404);
    expect(b.headers.get('x-proxy-cache')).toBe('HIT');
    expect(calls).toHaveLength(1);
    advance(11_000);
    await call(INFO);
    expect(calls).toHaveLength(2);
  });

  it('serves a stale entry (x-proxy-cache: STALE) when CoinGecko fails after expiry', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-05T00:00:00Z'));
    let mode: 'ok' | '500' | 'down' | '429' = 'ok';
    const { calls } = mockUpstream(() => {
      if (mode === 'down') throw new TypeError('network down');
      if (mode === '500') return json({ error: 'boom' }, 500);
      if (mode === '429') return json({ status: { error_code: 429 } }, 429);
      return json({ solana: { usd: 42 } });
    });
    await call(PRICE);
    advance(60_000);

    for (const m of ['500', 'down', '429'] as const) {
      mode = m;
      const res = await call(PRICE);
      expect(res.status, m).toBe(200);
      expect(res.headers.get('x-proxy-cache'), m).toBe('STALE');
      expect(res.headers.get('cache-control'), m).toBe('no-store');
      expect(await res.json()).toEqual({ solana: { usd: 42 } });
    }
    expect(calls).toHaveLength(4);

    mode = 'ok';
    const fresh = await call(PRICE);
    expect(fresh.headers.get('x-proxy-cache')).toBe('MISS');
  });

  it('does not serve data older than the stale window', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-05T00:00:00Z'));
    let down = false;
    mockUpstream(() => (down ? json({ error: 'boom' }, 500) : json({ solana: { usd: 42 } })));
    await call(PRICE);
    down = true;
    advance(30_000 + 5 * 60_000 + 1_000);
    const res = await call(PRICE);
    expect(res.status).toBe(500);
  });

  it('identical concurrent misses share a single CoinGecko call', async () => {
    let release: (() => void) | undefined;
    const gate = new Promise<void>((r) => (release = r));
    const { calls } = mockUpstream(async () => {
      await gate;
      return json({ solana: { usd: 9 } });
    });
    const env = makeEnv({ RATE_LIMIT_PER_MINUTE: '1000' });
    const all = [call(PRICE, { env }), call(PRICE, { env }), call(PRICE, { env })];
    await new Promise((r) => setTimeout(r, 50));
    release!();
    const res = await Promise.all(all);
    expect(res.map((r) => r.status)).toEqual([200, 200, 200]);
    expect(calls).toHaveLength(1);
    for (const r of res) expect(await r.json()).toEqual({ solana: { usd: 9 } });
  });
});

describe('Workers Cache API layer', () => {
  // Cache API contents can outlive a test, so each test uses its own query to stay independent.
  it('a response stored by one isolate is served from the Cache API after the memory layer is gone', async () => {
    const path = '/cg/simple/price?ids=solana&vs_currencies=usd&precision=3';
    const { calls } = mockUpstream(() => json({ solana: { usd: 7 } }));
    const env = makeEnv({ CACHE_API: 'on' });
    const a = await call(path, { env });
    expect(a.headers.get('x-proxy-cache')).toBe('MISS');

    __resetStateForTests(); // simulate a different isolate in the same data center
    const b = await call(path, { env });
    expect(b.headers.get('x-proxy-cache')).toBe('HIT');
    expect(b.headers.get('x-proxy-cache-layer')).toBe('cache-api');
    expect(await b.json()).toEqual({ solana: { usd: 7 } });
    expect(calls).toHaveLength(1);
  });

  it('cache keys do not depend on the Host header of the request', async () => {
    const path = '/cg/simple/price?ids=solana&vs_currencies=usd&precision=4';
    const { calls } = mockUpstream();
    const env = makeEnv({ CACHE_API: 'on' });
    await call(path, { env });
    __resetStateForTests();
    const { createExecutionContext, waitOnExecutionContext } = await import('cloudflare:test');
    const worker = (await import('../src/index')).default;
    const ctx = createExecutionContext();
    const res = await worker.fetch!(
      new Request('https://other-host.example.com' + path, { headers: { 'x-longtail-app': 'test-app-id-1', 'cf-connecting-ip': '203.0.113.7' } }),
      env,
      ctx,
    );
    await waitOnExecutionContext(ctx);
    expect(res.headers.get('x-proxy-cache')).toBe('HIT');
    expect(calls).toHaveLength(1);
  });
});
