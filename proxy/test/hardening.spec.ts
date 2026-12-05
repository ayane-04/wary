import { env as workerdEnv } from 'cloudflare:workers';
import { evictDurableObject } from 'cloudflare:test';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { apiCachePut, cacheNamespace } from '../src/cache';
import worker from '../src/index';
import type { BudgetBinding } from '../src/types';
import { APP_ID, SKR, TEST_KEY, call, json, makeEnv, mockUpstream, resetAll } from './helpers';

beforeEach(() => resetAll());
afterEach(() => resetAll());

const PRICE = '/cg/simple/price?ids=solana&vs_currencies=usd';
const price = (id: string) => `/cg/simple/price?ids=${id}&vs_currencies=usd`;
const INFO = `/cg/onchain/networks/solana/tokens/${SKR}/info`;
const BIG = { RATE_LIMIT_PER_MINUTE: '100000', CLIENT_UPSTREAM_PER_MINUTE: '100000' };

const realBudget = (workerdEnv as unknown as { BUDGET: BudgetBinding }).BUDGET;
const uniqueName = () => `test-${crypto.randomUUID()}`;

function plainRequest(path: string): Request {
  return new Request(`https://proxy.test${path}`, { headers: { 'x-longtail-app': APP_ID, 'cf-connecting-ip': '203.0.113.7' } });
}

describe('query parameters per endpoint', () => {
  it('rejects parameters the endpoint does not take, without calling CoinGecko', async () => {
    const { calls } = mockUpstream();
    const bad = [
      `${PRICE}&bogus=1`,
      `${INFO}?include=top_pools`,
      '/cg/coins/categories/list?order=market_cap_desc',
      '/cg/ping?x=1',
      `/cg/onchain/networks/solana/tokens/${SKR}/trades?from=1`,
    ];
    for (const p of bad) {
      const res = await call(p, { env: makeEnv(BIG) });
      expect(res.status, p).toBe(400);
      expect(await res.json()).toMatchObject({ error: 'invalid_query' });
    }
    expect(calls).toHaveLength(0);
  });

  it('passes the parameters an endpoint documents', async () => {
    const { calls } = mockUpstream();
    const env = makeEnv(BIG);
    expect((await call(`/cg/onchain/networks/solana/tokens/${SKR}?include=top_pools&include_composition=true`, { env })).status).toBe(200);
    expect((await call(`/cg/onchain/networks/solana/pools/${SKR}/trades?trade_volume_in_usd_greater_than=100`, { env })).status).toBe(200);
    expect((await call('/cg/coins/markets?vs_currency=usd&per_page=5&page=2&order=market_cap_desc', { env })).status).toBe(200);
    expect(calls).toHaveLength(3);
  });
});

describe('network handling', () => {
  it('adds the network when it is left out, so "all networks" is never requested', async () => {
    const { calls } = mockUpstream();
    const env = makeEnv(BIG);
    await call('/cg/onchain/search/pools?query=skr', { env });
    await call('/cg/onchain/pools/megafilter', { env });
    await call('/cg/onchain/tokens/info_recently_updated', { env });
    await call(`/cg/onchain/wallets/${SKR}/balances`, { env });
    await call(`/cg/onchain/wallets/${SKR}/pnl`, { env });
    expect(calls.map((c) => new URL(c.url).search)).toEqual(['?network=solana&query=skr', '?networks=solana', '?network=solana', '?networks=solana', '?networks=solana']);
  });

  it('writes the network the same way every time, so spellings share one cache entry', async () => {
    const { calls } = mockUpstream();
    await call('/cg/onchain/search/pools?query=skr&network=solana');
    await call('/cg/onchain/search/pools?query=skr&network=%20SOLANA');
    await call('/cg/onchain/search/pools?query=skr');
    expect(calls).toHaveLength(1);
  });

  it('removes repeated networks from a list', async () => {
    const { calls } = mockUpstream();
    await call(`/cg/onchain/wallets/${SKR}/balances?networks=solana,SOLANA`);
    expect(new URL(calls[0]!.url).search).toBe('?networks=solana');
  });
});

describe('ids that contain dots', () => {
  it('cannot be used to reach endpoints that are not allowed', async () => {
    const { calls } = mockUpstream();
    const blocked = [
      '/cg/coins/list.json',
      '/cg/coins/list.',
      '/cg/coins/markets.',
      '/cg/coins/top_gainers_losers.json',
      '/cg/coins/categories.x',
      '/cg/coins/list%2Ejson',
      '/cg/rwas/issuers.json',
      '/cg/rwas/list.csv',
      '/cg/rwas/markets.',
      '/cg/rwas/issuers/list.json',
    ];
    for (const p of blocked) {
      const res = await call(p, { env: makeEnv({ COINGECKO_PLAN: 'demo' }) });
      expect(res.status, p).toBe(404);
    }
    expect(calls).toHaveLength(0);
  });

  it('still allow a dot inside an ordinary id', async () => {
    mockUpstream();
    expect((await call('/cg/coins/some.token-id_2')).status).toBe(200);
  });
});

describe('requests that share one CoinGecko call', () => {
  it('keeps the call alive with waitUntil, so a client that disconnects cannot strand the others', async () => {
    mockUpstream();
    const waits: Array<Promise<unknown>> = [];
    const ctx = { waitUntil: (p: Promise<unknown>) => void waits.push(p), passThroughOnException: () => {}, props: {} } as unknown as ExecutionContext;
    const res = await worker.fetch!(plainRequest(PRICE), makeEnv(), ctx);
    expect(res.status).toBe(200);
    expect(waits).toHaveLength(1);
    await Promise.all(waits);
  });

  it('does not join a call that has outlived the upstream timeout', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-05T00:00:00Z'));
    let n = 0;
    const { calls } = mockUpstream(() => {
      n += 1;
      return n === 1 ? new Promise<Response>(() => {}) : json({ v: 2 });
    });
    const env = makeEnv({ UPSTREAM_TIMEOUT_MS: '1000' });
    const ctx = { waitUntil: () => {}, passThroughOnException: () => {}, props: {} } as unknown as ExecutionContext;
    void worker.fetch!(plainRequest(PRICE), env, ctx);
    await new Promise((r) => setTimeout(r, 20));
    expect(calls).toHaveLength(1);

    vi.setSystemTime(new Date('2026-12-05T00:00:05Z'));
    const res = await call(PRICE, { env });
    expect(res.status).toBe(200);
    expect(await res.json()).toEqual({ v: 2 });
    expect(calls).toHaveLength(2);
  });
});

describe('many requests for the same thing', () => {
  it('twenty-five identical requests at once make one CoinGecko call', async () => {
    let release: (() => void) | undefined;
    const gate = new Promise<void>((r) => (release = r));
    const { calls } = mockUpstream(async () => {
      await gate;
      return json({ v: 1 });
    });
    const env = makeEnv({ RATE_LIMIT_PER_MINUTE: '1000' });
    const all = Array.from({ length: 25 }, (_, i) => call(PRICE, { env, ip: `198.51.100.${i + 1}` }));
    await new Promise((r) => setTimeout(r, 60));
    release!();
    const res = await Promise.all(all);
    expect(res.map((r) => r.status)).toEqual(Array(25).fill(200));
    expect(calls).toHaveLength(1);
  });

  it('the object is not asked once this isolate has seen the client over its limit', async () => {
    let asked = 0;
    const fake: BudgetBinding = { getByName: () => ({ take: async () => (asked++, { ok: true, retryAfterSeconds: 0 }) }) };
    mockUpstream();
    const env = makeEnv({ BUDGET: fake, CLIENT_UPSTREAM_PER_MINUTE: '2', RATE_LIMIT_PER_MINUTE: '1000' });
    expect((await call(price('a'), { env })).status).toBe(200);
    expect((await call(price('b'), { env })).status).toBe(200);
    expect((await call(price('c'), { env })).status).toBe(429);
    expect(asked).toBe(2);
  });
});

describe('a follower and the leader it joined', () => {
  for (const reason of ['client', 'client_day'] as const) {
    it(`is not refused because of a ${reason} limit that applies to the leader only`, async () => {
      let release: (() => void) | undefined;
      const gate = new Promise<void>((r) => (release = r));
      const fake: BudgetBinding = {
        getByName: () => ({
          take: async (client) => {
            if (client === '203.0.113.1') {
              await gate;
              return { ok: false, reason, retryAfterSeconds: 30 };
            }
            return { ok: true, retryAfterSeconds: 0 };
          },
        }),
      };
      const { calls } = mockUpstream();
      const env = makeEnv({ BUDGET: fake, RATE_LIMIT_PER_MINUTE: '1000' });
      const a = call(price('x'), { env, ip: '203.0.113.1' });
      await new Promise((r) => setTimeout(r, 20));
      const b = call(price('x'), { env, ip: '203.0.113.2' });
      await new Promise((r) => setTimeout(r, 20));
      release!();
      const [ra, rb] = await Promise.all([a, b]);
      expect(ra.status).toBe(429);
      expect(rb.status).toBe(200);
      expect(calls).toHaveLength(1);
    });
  }

  it('followers of a refused leader share one new call instead of making one each', async () => {
    let release: (() => void) | undefined;
    const gate = new Promise<void>((r) => (release = r));
    const fake: BudgetBinding = {
      getByName: () => ({
        take: async (client) => {
          if (client === '203.0.113.1') {
            await gate;
            return { ok: false, reason: 'client', retryAfterSeconds: 30 };
          }
          return { ok: true, retryAfterSeconds: 0 };
        },
      }),
    };
    const { calls } = mockUpstream(async () => {
      await new Promise((r) => setTimeout(r, 60));
      return json({ v: 1 });
    });
    const env = makeEnv({ BUDGET: fake, RATE_LIMIT_PER_MINUTE: '1000' });
    const leader = call(price('x'), { env, ip: '203.0.113.1' });
    await new Promise((r) => setTimeout(r, 20));
    const followers = [2, 3, 4, 5].map((n) => call(price('x'), { env, ip: `203.0.113.${n}` }));
    await new Promise((r) => setTimeout(r, 20));
    release!();
    const all = await Promise.all([leader, ...followers]);
    expect(all.map((r) => r.status)).toEqual([429, 200, 200, 200, 200]);
    expect(calls).toHaveLength(1);
  });

  it('stops waiting for a leader that never answers', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-05T00:00:00Z'));
    let n = 0;
    const { calls } = mockUpstream(() => (n++ === 0 ? new Promise<Response>(() => {}) : json({ v: 2 })));
    const env = makeEnv({ UPSTREAM_TIMEOUT_MS: '1000', RATE_LIMIT_PER_MINUTE: '1000' });
    const ctx = { waitUntil: () => {}, passThroughOnException: () => {}, props: {} } as unknown as ExecutionContext;
    void worker.fetch!(plainRequest(PRICE), env, ctx);
    await new Promise((r) => setTimeout(r, 20));
    const follower = call(PRICE, { env });
    await new Promise((r) => setTimeout(r, 60));
    expect(calls).toHaveLength(1);

    vi.setSystemTime(new Date('2026-12-05T00:00:05Z'));
    const res = await follower;
    expect(res.status).toBe(200);
    expect(await res.json()).toEqual({ v: 2 });
    expect(calls).toHaveLength(2);
  });

  it('still shares a refusal that applies to everyone', async () => {
    let release: (() => void) | undefined;
    const gate = new Promise<void>((r) => (release = r));
    let asked = 0;
    const fake: BudgetBinding = {
      getByName: () => ({
        take: async () => {
          asked += 1;
          await gate;
          return { ok: false, reason: 'global_day', retryAfterSeconds: 600 };
        },
      }),
    };
    mockUpstream();
    const env = makeEnv({ BUDGET: fake, RATE_LIMIT_PER_MINUTE: '1000' });
    const a = call(price('x'), { env, ip: '203.0.113.1' });
    await new Promise((r) => setTimeout(r, 20));
    const b = call(price('x'), { env, ip: '203.0.113.2' });
    await new Promise((r) => setTimeout(r, 20));
    release!();
    const [ra, rb] = await Promise.all([a, b]);
    expect([ra.status, rb.status]).toEqual([429, 429]);
    expect(asked).toBe(1);
  });

  it('a leader that finishes after being replaced does not remove its replacement', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-05T00:00:00Z'));
    const release: Array<() => void> = [];
    let started = 0;
    const { calls } = mockUpstream(() => {
      const n = started++;
      return new Promise<Response>((resolve) => {
        release[n] = () => resolve(n === 0 ? json({ stale: true }, 500) : json({ fresh: true }));
      });
    });
    const env = makeEnv({ UPSTREAM_TIMEOUT_MS: '1000', RATE_LIMIT_PER_MINUTE: '1000' });
    const ctx = () => ({ waitUntil: () => {}, passThroughOnException: () => {}, props: {} }) as unknown as ExecutionContext;
    const settle = () => new Promise((r) => setTimeout(r, 20));

    const first = worker.fetch!(plainRequest(PRICE), env, ctx());
    await settle();
    vi.setSystemTime(new Date('2026-12-05T00:00:05Z'));
    const second = worker.fetch!(plainRequest(PRICE), env, ctx());
    await settle();
    expect(calls).toHaveLength(2);

    release[0]!();
    await first;
    const third = worker.fetch!(plainRequest(PRICE), env, ctx());
    await settle();
    expect(calls).toHaveLength(2);

    release[1]!();
    const [b, c] = await Promise.all([second, third]);
    expect([b.status, c.status]).toEqual([200, 200]);
    expect(calls).toHaveLength(2);
  });
});

describe('budget Durable Object failures', () => {
  it('a Durable Object that does not answer delays the request by 2 seconds at most', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'Date'] });
    const hang: BudgetBinding = { getByName: () => ({ take: () => new Promise(() => {}) }) };
    const { calls } = mockUpstream();
    const pending = call(PRICE, { env: makeEnv({ BUDGET: hang }) });
    await vi.advanceTimersByTimeAsync(1900);
    expect(calls).toHaveLength(0);
    await vi.advanceTimersByTimeAsync(200);
    const res = await pending;
    expect(res.status).toBe(200);
    expect(calls).toHaveLength(1);
  });

  it('after a failure the object is skipped for a while and a quarter of the limits apply', async () => {
    let tries = 0;
    const broken: BudgetBinding = {
      getByName: () => ({
        take: async () => {
          tries += 1;
          throw new Error('down');
        },
      }),
    };
    const { calls } = mockUpstream();
    const env = makeEnv({ BUDGET: broken, CLIENT_UPSTREAM_PER_MINUTE: '8', RATE_LIMIT_PER_MINUTE: '1000' });
    expect((await call(price('a'), { env })).status).toBe(200);
    expect((await call(price('b'), { env })).status).toBe(200);
    expect((await call(price('c'), { env })).status).toBe(429);
    expect(tries).toBe(1);
    expect(calls).toHaveLength(2);
  });

  it('the overall limit is quartered too', async () => {
    const broken: BudgetBinding = {
      getByName: () => ({
        take: async () => {
          throw new Error('down');
        },
      }),
    };
    const { calls } = mockUpstream();
    const env = makeEnv({ BUDGET: broken, UPSTREAM_MAX_PER_MINUTE: '8', RATE_LIMIT_PER_MINUTE: '1000' });
    expect((await call(price('a'), { env, ip: '203.0.113.1' })).status).toBe(200);
    expect((await call(price('b'), { env, ip: '203.0.113.2' })).status).toBe(200);
    expect((await call(price('c'), { env, ip: '203.0.113.3' })).status).toBe(429);
    expect(calls).toHaveLength(2);
  });

  it('calls through a flapping object never exceed the full overall limit', async () => {
    let up = true;
    const flapping: BudgetBinding = {
      getByName: () => ({
        take: async () => {
          if (!up) throw new Error('down');
          return { ok: true, retryAfterSeconds: 0 };
        },
      }),
    };
    const { calls } = mockUpstream();
    const env = makeEnv({ BUDGET: flapping, UPSTREAM_MAX_PER_MINUTE: '8', CLIENT_UPSTREAM_PER_MINUTE: '100', RATE_LIMIT_PER_MINUTE: '1000' });
    for (let i = 0; i < 7; i++) expect((await call(price(`a${i}`), { env, ip: `198.51.100.${i + 1}` })).status).toBe(200);
    up = false;
    expect((await call(price('b0'), { env, ip: '198.51.100.50' })).status).toBe(200);
    expect((await call(price('b1'), { env, ip: '198.51.100.51' })).status).toBe(429);
    expect(calls).toHaveLength(8);
  });

  it('asks the object again once the pause is over', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-05T00:00:00Z'));
    let up = false;
    let tries = 0;
    const flaky: BudgetBinding = {
      getByName: () => ({
        take: async () => {
          tries += 1;
          if (!up) throw new Error('down');
          return { ok: true, retryAfterSeconds: 0 };
        },
      }),
    };
    mockUpstream();
    const env = makeEnv({ BUDGET: flaky, RATE_LIMIT_PER_MINUTE: '1000' });
    await call(price('a'), { env });
    expect(tries).toBe(1);
    up = true;
    vi.setSystemTime(new Date('2026-12-05T00:00:16Z'));
    await call(price('b'), { env });
    expect(tries).toBe(2);
  });
});

describe('what counts against the memory allowance', () => {
  it('calls the Durable Object refused do not use up this isolate', async () => {
    let allow = false;
    const fake: BudgetBinding = {
      getByName: () => ({ take: async () => (allow ? { ok: true, retryAfterSeconds: 0 } : { ok: false, reason: 'global_day', retryAfterSeconds: 60 }) }),
    };
    const { calls } = mockUpstream();
    const env = makeEnv({ BUDGET: fake, UPSTREAM_MAX_PER_MINUTE: '2', RATE_LIMIT_PER_MINUTE: '1000' });
    for (let i = 0; i < 6; i++) expect((await call(price(`x${i}`), { env })).status).toBe(429);
    allow = true;
    expect((await call(price('a'), { env })).status).toBe(200);
    expect((await call(price('b'), { env })).status).toBe(200);
    expect(calls).toHaveLength(2);
  });

  it('a client over its own limit does not use up the overall allowance', async () => {
    const { calls } = mockUpstream();
    const env = makeEnv({ CLIENT_UPSTREAM_PER_MINUTE: '2', UPSTREAM_MAX_PER_MINUTE: '4', RATE_LIMIT_PER_MINUTE: '1000' });
    for (let i = 0; i < 6; i++) await call(price(`a${i}`), { env, ip: '203.0.113.1' });
    expect(calls).toHaveLength(2);
    expect((await call(price('b0'), { env, ip: '203.0.113.2' })).status).toBe(200);
    expect((await call(price('b1'), { env, ip: '203.0.113.2' })).status).toBe(200);
  });
});

describe('daily allowance per client (Durable Object)', () => {
  it('stops one client after its daily allowance and leaves the others alone', async () => {
    const { calls } = mockUpstream();
    const env = makeEnv({ BUDGET: realBudget, BUDGET_NAME: uniqueName(), CLIENT_UPSTREAM_PER_DAY: '2', RATE_LIMIT_PER_MINUTE: '1000' });
    expect((await call(price('a'), { env, ip: '203.0.113.1' })).status).toBe(200);
    expect((await call(price('b'), { env, ip: '203.0.113.1' })).status).toBe(200);
    const blocked = await call(price('c'), { env, ip: '203.0.113.1' });
    expect(blocked.status).toBe(429);
    expect(await blocked.json()).toMatchObject({ error: 'rate_limited', message: expect.stringContaining('daily') });
    const wait = Number(blocked.headers.get('retry-after'));
    expect(wait).toBeGreaterThan(0);
    expect(wait).toBeLessThanOrEqual(86_400);
    expect((await call(price('a'), { env, ip: '203.0.113.1' })).headers.get('x-proxy-cache')).toBe('HIT');
    expect((await call(price('c'), { env, ip: '203.0.113.2' })).status).toBe(200);
    expect(calls).toHaveLength(3);
  });

  it('counts per client, does not charge refused calls, and survives the object leaving memory', async () => {
    const b = realBudget.getByName(uniqueName());
    const limits = { clientPerMinute: 100, clientPerDay: 2, globalPerMinute: 100, globalPerDay: 3 };
    expect((await b.take('a', limits)).ok).toBe(true);
    expect((await b.take('a', limits)).ok).toBe(true);
    expect(await b.take('a', limits)).toMatchObject({ ok: false, reason: 'client_day' });
    expect((await b.take('b', limits)).ok).toBe(true);

    await evictDurableObject(b as unknown as DurableObjectStub);
    expect(await b.take('a', limits)).toMatchObject({ ok: false, reason: 'client_day' });
    expect(await b.take('c', limits)).toMatchObject({ ok: false, reason: 'global_day' });
  });
});

describe('Cache API entries are checked before use', () => {
  const stamp = (over: Record<string, string>) => ({
    'content-type': 'application/json',
    'cache-control': 'public, max-age=300',
    'x-lt-status': '200',
    'x-lt-stored-at': String(Date.now()),
    'x-lt-ttl-ms': '30000',
    ...over,
  });

  async function plant(precision: string, headers: Record<string, string>): Promise<string> {
    const ns = await cacheNamespace(TEST_KEY);
    const key = `/simple/price?ids=solana&precision=${precision}&vs_currencies=usd`;
    await caches.default.put(new Request(`https://${ns}.invalid${key}`), new Response('{"planted":true}', { headers }));
    return `/cg/simple/price?ids=solana&vs_currencies=usd&precision=${precision}`;
  }

  const cases: Array<[string, Record<string, string>]> = [
    ['an error status', stamp({ 'x-lt-status': '500' })],
    ['a lifetime of ten days', stamp({ 'x-lt-ttl-ms': String(10 * 24 * 3600 * 1000) })],
    ['a lifetime of zero', stamp({ 'x-lt-ttl-ms': '0' })],
    ['a lifetime that is not a number', stamp({ 'x-lt-ttl-ms': 'abc' })],
    ['a storage time in the future', stamp({ 'x-lt-stored-at': String(Date.now() + 3_600_000) })],
    ['a storage time older than its lifetime', stamp({ 'x-lt-stored-at': String(Date.now() - 31_000) })],
    ['no metadata', { 'content-type': 'application/json' }],
  ];

  cases.forEach(([name, headers], i) => {
    it(`ignores an entry with ${name}`, async () => {
      const path = await plant(`${10 + i}`, headers);
      const { calls } = mockUpstream(() => json({ real: true }));
      const res = await call(path, { env: makeEnv({ CACHE_API: 'on' }) });
      expect(res.headers.get('x-proxy-cache')).toBe('MISS');
      expect(await res.json()).toEqual({ real: true });
      expect(calls).toHaveLength(1);
    });
  });

  it('serves a well-formed entry', async () => {
    const path = await plant('20', stamp({}));
    const { calls } = mockUpstream();
    const res = await call(path, { env: makeEnv({ CACHE_API: 'on' }) });
    expect(res.headers.get('x-proxy-cache')).toBe('HIT');
    expect(res.headers.get('x-proxy-cache-layer')).toBe('cache-api');
    expect(await res.json()).toEqual({ planted: true });
    expect(calls).toHaveLength(0);
  });

  it('what the Worker stores itself passes the same checks', async () => {
    const ns = await cacheNamespace(TEST_KEY);
    const key = '/simple/price?ids=solana&precision=21&vs_currencies=usd';
    await apiCachePut(ns, key, { status: 200, body: new TextEncoder().encode('{"mine":true}').buffer as ArrayBuffer, contentType: 'application/json', storedAt: Date.now(), ttlMs: 30_000 });
    const { calls } = mockUpstream();
    const res = await call('/cg/simple/price?ids=solana&vs_currencies=usd&precision=21', { env: makeEnv({ CACHE_API: 'on' }) });
    expect(res.headers.get('x-proxy-cache-layer')).toBe('cache-api');
    expect(calls).toHaveLength(0);
  });
});

describe('stale answers', () => {
  it('a cached 404 is not served as stale when CoinGecko then fails', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-05T00:00:00Z'));
    let down = false;
    mockUpstream(() => (down ? json({ error: 'boom' }, 500) : json({ status: { error_code: 404 } }, 404)));
    expect((await call(INFO)).status).toBe(404);
    down = true;
    vi.setSystemTime(new Date('2026-12-05T00:00:30Z'));
    const res = await call(INFO);
    expect(res.status).toBe(500);
    expect(res.headers.get('x-proxy-cache')).toBe('BYPASS');
  });
});

describe('client address', () => {
  it('ignores x-forwarded-for, so it cannot be used to dodge the per-client limit', async () => {
    mockUpstream();
    const env = makeEnv({ RATE_LIMIT_PER_MINUTE: '1' });
    expect((await call(PRICE, { env, headers: { 'cf-connecting-ip': null, 'x-forwarded-for': '198.51.100.1' } })).status).toBe(200);
    expect((await call(PRICE, { env, headers: { 'cf-connecting-ip': null, 'x-forwarded-for': '198.51.100.2' } })).status).toBe(429);
  });
});
