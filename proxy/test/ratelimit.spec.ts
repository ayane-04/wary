import { env as workerdEnv } from 'cloudflare:workers';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { BudgetLimits } from '../src/budget';
import { MemoryLimiter, clientKey } from '../src/ratelimit';
import type { BudgetBinding } from '../src/types';
import { call, json, makeEnv, mockUpstream, resetAll } from './helpers';

beforeEach(() => resetAll());
afterEach(() => resetAll());

const PRICE = '/cg/simple/price?ids=solana&vs_currencies=usd';
const price = (id: string) => `/cg/simple/price?ids=${id}&vs_currencies=usd`;

const realBudget = (workerdEnv as unknown as { BUDGET: BudgetBinding }).BUDGET;
const uniqueName = () => `test-${crypto.randomUUID()}`;
const LIMITS: BudgetLimits = { clientPerMinute: 3, clientPerDay: 50, globalPerMinute: 5, globalPerDay: 7 };

describe('per-client request limit (best effort, any request incl. cache hits)', () => {
  it('returns 429 + Retry-After once the per-minute limit is exceeded', async () => {
    mockUpstream();
    const env = makeEnv({ RATE_LIMIT_PER_MINUTE: '3' });
    const statuses: number[] = [];
    for (let i = 0; i < 5; i++) statuses.push((await call(PRICE, { env })).status);
    expect(statuses).toEqual([200, 200, 200, 429, 429]);

    const limited = await call(PRICE, { env });
    expect(limited.status).toBe(429);
    const retry = Number(limited.headers.get('retry-after'));
    expect(retry).toBeGreaterThanOrEqual(1);
    expect(retry).toBeLessThanOrEqual(60);
    expect(await limited.json()).toMatchObject({ error: 'rate_limited' });
  });

  it('clients are limited independently', async () => {
    mockUpstream();
    const env = makeEnv({ RATE_LIMIT_PER_MINUTE: '1' });
    expect((await call(PRICE, { env, ip: '203.0.113.1' })).status).toBe(200);
    expect((await call(PRICE, { env, ip: '203.0.113.1' })).status).toBe(429);
    expect((await call(PRICE, { env, ip: '203.0.113.2' })).status).toBe(200);
  });

  it('the window resets after 60 seconds', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-05T00:00:00Z'));
    mockUpstream();
    const env = makeEnv({ RATE_LIMIT_PER_MINUTE: '2' });
    expect((await call(PRICE, { env })).status).toBe(200);
    expect((await call(PRICE, { env })).status).toBe(200);
    expect((await call(PRICE, { env })).status).toBe(429);
    vi.setSystemTime(new Date('2026-12-05T00:01:01Z'));
    expect((await call(PRICE, { env })).status).toBe(200);
  });

  it('cache hits count toward the client limit', async () => {
    const { calls } = mockUpstream();
    const env = makeEnv({ RATE_LIMIT_PER_MINUTE: '2' });
    await call(PRICE, { env });
    await call(PRICE, { env });
    expect((await call(PRICE, { env })).status).toBe(429);
    expect(calls).toHaveLength(1);
  });

  it('requests without the app header do not consume the client budget', async () => {
    mockUpstream();
    const env = makeEnv({ RATE_LIMIT_PER_MINUTE: '1' });
    for (let i = 0; i < 5; i++) expect((await call(PRICE, { env, app: false })).status).toBe(403);
    expect((await call(PRICE, { env })).status).toBe(200);
  });

  it('IPv6 clients are limited per /56, not per address or per /64', async () => {
    mockUpstream();
    const env = makeEnv({ RATE_LIMIT_PER_MINUTE: '1' });
    expect((await call(PRICE, { env, ip: '2001:db8:abcd:1200::1' })).status).toBe(200);
    expect((await call(PRICE, { env, ip: '2001:db8:abcd:12ff:ffff:eeee:dddd:1' })).status).toBe(429);
    expect((await call(PRICE, { env, ip: '2001:db8:abcd:1300::1' })).status).toBe(200);
  });

  it('health is never rate limited', async () => {
    const env = makeEnv({ RATE_LIMIT_PER_MINUTE: '1' });
    for (let i = 0; i < 10; i++) expect((await call('/health', { env })).status).toBe(200);
  });
});

describe('upstream budget, memory layer (always on)', () => {
  it('a client can only trigger N fresh CoinGecko calls per minute; cache hits stay free', async () => {
    const { calls } = mockUpstream();
    const env = makeEnv({ CLIENT_UPSTREAM_PER_MINUTE: '2', RATE_LIMIT_PER_MINUTE: '1000' });
    expect((await call(price('a'), { env })).status).toBe(200);
    expect((await call(price('b'), { env })).status).toBe(200);
    const blocked = await call(price('c'), { env });
    expect(blocked.status).toBe(429);
    expect(await blocked.json()).toMatchObject({ error: 'rate_limited' });
    expect(Number(blocked.headers.get('retry-after'))).toBeGreaterThan(0);
    expect((await call(price('a'), { env })).headers.get('x-proxy-cache')).toBe('HIT');
    expect((await call(price('c'), { env, ip: '198.51.100.77' })).status).toBe(200);
    expect(calls).toHaveLength(3);
  });

  it('a global per-minute cap protects the CoinGecko key for everybody', async () => {
    const { calls } = mockUpstream();
    const env = makeEnv({ UPSTREAM_MAX_PER_MINUTE: '2', RATE_LIMIT_PER_MINUTE: '1000' });
    expect((await call(price('a'), { env, ip: '203.0.113.1' })).status).toBe(200);
    expect((await call(price('b'), { env, ip: '203.0.113.2' })).status).toBe(200);
    expect((await call(price('c'), { env, ip: '203.0.113.3' })).status).toBe(429);
    expect(calls).toHaveLength(2);
  });

  it('serves a stale entry instead of an error when the budget is exhausted', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-05T00:00:00Z'));
    const { calls } = mockUpstream(() => json({ v: 1 }));
    const env = makeEnv({ UPSTREAM_MAX_PER_MINUTE: '1', RATE_LIMIT_PER_MINUTE: '1000' });
    await call(price('a'), { env });
    vi.setSystemTime(new Date('2026-12-05T00:00:40Z'));
    const res = await call(price('a'), { env });
    expect(res.status).toBe(200);
    expect(res.headers.get('x-proxy-cache')).toBe('STALE');
    expect(calls).toHaveLength(1);
  });
});

describe('upstream budget, Budget Durable Object (strict, global)', () => {
  it('the daily cap is enforced by the Durable Object (memory layer has no daily counter)', async () => {
    const { calls } = mockUpstream();
    const env = makeEnv({ BUDGET: realBudget, BUDGET_NAME: uniqueName(), UPSTREAM_MAX_PER_DAY: '2', RATE_LIMIT_PER_MINUTE: '1000' });
    expect((await call(price('a'), { env })).status).toBe(200);
    expect((await call(price('b'), { env })).status).toBe(200);
    const blocked = await call(price('c'), { env });
    expect(blocked.status).toBe(429);
    expect(Number(blocked.headers.get('retry-after'))).toBeGreaterThan(0);
    expect(calls).toHaveLength(2);
    expect((await call(price('a'), { env })).headers.get('x-proxy-cache')).toBe('HIT');
  });

  it('is shared across isolates: a fresh memory layer does not reset the Durable Object counters', async () => {
    const { calls } = mockUpstream();
    const env = makeEnv({ BUDGET: realBudget, BUDGET_NAME: uniqueName(), CLIENT_UPSTREAM_PER_MINUTE: '2', RATE_LIMIT_PER_MINUTE: '1000' });
    expect((await call(price('a'), { env })).status).toBe(200);
    expect((await call(price('b'), { env })).status).toBe(200);
    resetAll(); // a different isolate: empty memory counters and caches, same Durable Object
    mockUpstream();
    expect((await call(price('c'), { env })).status).toBe(429);
    expect(calls).toHaveLength(2);
  });

  it('a failing Durable Object fails open and the request is served', async () => {
    mockUpstream();
    const broken: BudgetBinding = {
      getByName: () => ({
        take: async () => {
          throw new Error('durable object unavailable');
        },
      }),
    };
    expect((await call(price('a'), { env: makeEnv({ BUDGET: broken }) })).status).toBe(200);
  });

  it('a denial from the Durable Object yields a stale entry when one exists', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-05T00:00:00Z'));
    let allow = true;
    const fake: BudgetBinding = { getByName: () => ({ take: async () => (allow ? { ok: true, retryAfterSeconds: 0 } : { ok: false, reason: 'global_day', retryAfterSeconds: 3600 }) }) };
    mockUpstream(() => json({ v: 1 }));
    const env = makeEnv({ BUDGET: fake });
    await call(price('a'), { env });
    allow = false;
    vi.setSystemTime(new Date('2026-12-05T00:01:00Z'));
    const stale = await call(price('a'), { env });
    expect(stale.status).toBe(200);
    expect(stale.headers.get('x-proxy-cache')).toBe('STALE');
    const miss = await call(price('zzz'), { env });
    expect(miss.status).toBe(429);
    expect(miss.headers.get('retry-after')).toBe('3600');
  });

  it('identical concurrent misses spend the budget once (followers join the in-flight call)', async () => {
    let release: (() => void) | undefined;
    const gate = new Promise<void>((r) => (release = r));
    const { calls } = mockUpstream(async () => {
      await gate;
      return json({ v: 1 });
    });
    let spent = 0;
    const fake: BudgetBinding = { getByName: () => ({ take: async () => (spent++, { ok: true, retryAfterSeconds: 0 }) }) };
    const env = makeEnv({ BUDGET: fake, RATE_LIMIT_PER_MINUTE: '1000' });
    const all = [call(price('a'), { env }), call(price('a'), { env }), call(price('a'), { env })];
    await new Promise((r) => setTimeout(r, 50));
    release!();
    const res = await Promise.all(all);
    expect(res.map((r) => r.status)).toEqual([200, 200, 200]);
    expect(calls).toHaveLength(1);
    expect(spent).toBe(1);
  });

  it('is consulted only for cache misses, with the client key and the configured limits', async () => {
    mockUpstream();
    const seen: Array<{ client: string; limits: BudgetLimits }> = [];
    const fake: BudgetBinding = { getByName: () => ({ take: async (client, limits) => (seen.push({ client, limits }), { ok: true, retryAfterSeconds: 0 }) }) };
    const env = makeEnv({ BUDGET: fake, CLIENT_UPSTREAM_PER_MINUTE: '11', CLIENT_UPSTREAM_PER_DAY: '44', UPSTREAM_MAX_PER_MINUTE: '22', UPSTREAM_MAX_PER_DAY: '33' });
    await call(price('a'), { env, ip: '198.51.100.20' });
    await call(price('a'), { env, ip: '198.51.100.20' });
    expect(seen).toEqual([{ client: '198.51.100.20', limits: { clientPerMinute: 11, clientPerDay: 44, globalPerMinute: 22, globalPerDay: 33 } }]);
  });
});

describe('Budget Durable Object unit behaviour', () => {
  const stub = () => realBudget.getByName(uniqueName());

  it('enforces the per-client window and does not charge denied calls', async () => {
    const b = stub();
    for (let i = 0; i < 3; i++) expect((await b.take('alice', LIMITS)).ok).toBe(true);
    const denied = await b.take('alice', LIMITS);
    expect(denied).toMatchObject({ ok: false, reason: 'client' });
    expect(denied.retryAfterSeconds).toBeGreaterThan(0);
    expect(denied.retryAfterSeconds).toBeLessThanOrEqual(60);
    expect((await b.take('bob', LIMITS)).ok).toBe(true);
    expect((await b.take('bob', LIMITS)).ok).toBe(true);
  });

  it('enforces the global per-minute cap across clients', async () => {
    const b = stub();
    let ok = 0;
    for (const who of ['a', 'b', 'c', 'd', 'e', 'f', 'g']) if ((await b.take(who, { ...LIMITS, globalPerDay: 100 })).ok) ok += 1;
    expect(ok).toBe(5);
    expect(await b.take('h', { ...LIMITS, globalPerDay: 100 })).toMatchObject({ ok: false, reason: 'global_minute' });
  });

  it('enforces the daily cap and reports the seconds until the UTC day rolls over', async () => {
    const b = stub();
    const limits = { clientPerMinute: 100, clientPerDay: 100, globalPerMinute: 100, globalPerDay: 2 };
    expect((await b.take('a', limits)).ok).toBe(true);
    expect((await b.take('b', limits)).ok).toBe(true);
    const denied = await b.take('c', limits);
    expect(denied).toMatchObject({ ok: false, reason: 'global_day' });
    expect(denied.retryAfterSeconds).toBeGreaterThan(0);
    expect(denied.retryAfterSeconds).toBeLessThanOrEqual(86_400);
  });
});

describe('limiter helpers', () => {
  it('MemoryLimiter counts per key and resets per window', async () => {
    let t = 0;
    const l = new MemoryLimiter(2, 1000, () => t);
    expect((await l.check('a')).ok).toBe(true);
    expect((await l.check('a')).ok).toBe(true);
    const third = await l.check('a');
    expect(third.ok).toBe(false);
    expect(third.retryAfterSeconds).toBe(1);
    expect((await l.check('b')).ok).toBe(true);
    t = 1001;
    expect((await l.check('a')).ok).toBe(true);
  });

  it('MemoryLimiter peek does not count; hit does', () => {
    const l = new MemoryLimiter(2, 1000, () => 0);
    for (let i = 0; i < 5; i++) expect(l.peek('a').ok).toBe(true);
    l.hit('a');
    l.hit('a');
    expect(l.peek('a').ok).toBe(false);
    expect(l.peek('b').ok).toBe(true);
  });

  it('MemoryLimiter stays bounded when flooded with distinct keys', async () => {
    const l = new MemoryLimiter(1);
    for (let i = 0; i < 20_000; i++) await l.check(`k${i}`);
    expect((await l.check('k19999')).ok).toBe(false);
  });

  it('clientKey uses cf-connecting-ip only and normalises IPv6', () => {
    const mk = (h: Record<string, string>) => clientKey(new Request('https://x.test/', { headers: h }));
    expect(mk({ 'cf-connecting-ip': '203.0.113.9' })).toBe('203.0.113.9');
    expect(mk({ 'x-forwarded-for': '198.51.100.1, 10.0.0.1' })).toBe('unknown');
    expect(mk({})).toBe('unknown');
    expect(mk({ 'cf-connecting-ip': '2001:0db8:0000:0042:0000:0000:0000:0001' })).toBe('2001:db8:0:0::/56');
    expect(mk({ 'cf-connecting-ip': '2001:db8:0:4242::1' })).toBe('2001:db8:0:4200::/56');
    expect(mk({ 'cf-connecting-ip': '2001:db8:0:42ff:aaaa::1' })).toBe('2001:db8:0:4200::/56');
    expect(mk({ 'cf-connecting-ip': '::1' })).toBe('0:0:0:0::/56');
  });
});

