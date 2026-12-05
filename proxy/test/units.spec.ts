import { describe, expect, it } from 'vitest';
import { PRO_BASE_URL, PUBLIC_BASE_URL, loadConfig } from '../src/config';
import { MemoryCache, cacheNamespace, type CacheEntry } from '../src/cache';
import { ROUTE_PARAMS } from '../src/params';
import { ROUTE_DEFS, matchRoute, parseCgPath } from '../src/routes';
import { encodePath, encodeQuery, sanitizeQuery } from '../src/sanitize';
import { redactSecret } from '../src/upstream';
import { SKR } from './helpers';

const SOLANA = new Set(['solana']);

describe('loadConfig', () => {
  it('pro -> pro base url + header, requires a key', () => {
    const r = loadConfig({ COINGECKO_PLAN: 'pro', COINGECKO_API_KEY: 'k', APP_CLIENT_IDS: 'a' });
    expect(r.ok && r.config).toMatchObject({ plan: 'pro', baseUrl: PRO_BASE_URL, keyHeader: 'x-cg-pro-api-key', apiKey: 'k' });
    expect(loadConfig({ COINGECKO_PLAN: 'pro' }).ok).toBe(false);
  });

  it('demo -> public base url + demo header, requires a key', () => {
    const r = loadConfig({ COINGECKO_PLAN: 'demo', COINGECKO_API_KEY: 'k', APP_CLIENT_IDS: 'a' });
    expect(r.ok && r.config).toMatchObject({ plan: 'demo', baseUrl: PUBLIC_BASE_URL, keyHeader: 'x-cg-demo-api-key' });
    expect(loadConfig({ COINGECKO_PLAN: 'demo', COINGECKO_API_KEY: '  ' }).ok).toBe(false);
  });

  it('public -> no key at all', () => {
    const r = loadConfig({ COINGECKO_PLAN: 'public', COINGECKO_API_KEY: 'ignored', APP_CLIENT_IDS: 'a' });
    expect(r.ok && r.config).toMatchObject({ plan: 'public', keyHeader: null, apiKey: null });
  });

  it('failure reasons never include the key', () => {
    const r = loadConfig({ COINGECKO_PLAN: 'bogus', COINGECKO_API_KEY: 'CG-supersecret' });
    expect(r.ok).toBe(false);
    expect(JSON.stringify(r)).not.toContain('CG-supersecret');
  });

  it('parses numeric vars with bounds and defaults', () => {
    const r = loadConfig({ COINGECKO_PLAN: 'public', APP_CLIENT_IDS: 'a', RATE_LIMIT_PER_MINUTE: '5', UPSTREAM_MAX_PER_MINUTE: 'abc', UPSTREAM_TIMEOUT_MS: '1' });
    expect(r.ok && r.config).toMatchObject({ clientLimitPerMinute: 5, upstreamLimitPerMinute: 400, timeoutMs: 500 });
  });

  it('per-client daily limit defaults to 3000 and stays within bounds', () => {
    const base = { COINGECKO_PLAN: 'public', APP_CLIENT_IDS: 'a' };
    const get = (v?: string) => {
      const r = loadConfig({ ...base, CLIENT_UPSTREAM_PER_DAY: v });
      return r.ok ? r.config.clientUpstreamPerDay : -1;
    };
    expect(get()).toBe(3000);
    expect(get('250')).toBe(250);
    expect(get('0')).toBe(1);
    expect(get('abc')).toBe(3000);
  });

  it('allowed networks default to solana and are lower-cased', () => {
    const d = loadConfig({ COINGECKO_PLAN: 'public', APP_CLIENT_IDS: 'a' });
    expect(d.ok && [...d.config.allowedNetworks]).toEqual(['solana']);
    const r = loadConfig({ COINGECKO_PLAN: 'public', APP_CLIENT_IDS: 'a', ALLOWED_NETWORKS: 'Solana, BASE' });
    expect(r.ok && [...r.config.allowedNetworks]).toEqual(['solana', 'base']);
  });
});

describe('loadConfig app check', () => {
  it('requires APP_CLIENT_IDS unless APP_CHECK=off', () => {
    expect(loadConfig({ COINGECKO_PLAN: 'public' }).ok).toBe(false);
    expect(loadConfig({ COINGECKO_PLAN: 'public', APP_CLIENT_IDS: 'a' }).ok).toBe(true);
    const off = loadConfig({ COINGECKO_PLAN: 'public', APP_CHECK: 'OFF' });
    expect(off.ok && off.config.appCheck).toBe(false);
    const on = loadConfig({ COINGECKO_PLAN: 'public', APP_CLIENT_IDS: 'a, b' });
    expect(on.ok && on.config).toMatchObject({ appCheck: true, appIds: ['a', 'b'] });
  });
});

describe('route table', () => {
  it('has unique patterns and sane TTLs', () => {
    const patterns = ROUTE_DEFS.map((r) => r.pattern);
    expect(new Set(patterns).size).toBe(patterns.length);
    for (const r of ROUTE_DEFS) {
      expect(r.ttl, r.pattern).toBeGreaterThanOrEqual(10);
      expect(r.ttl, r.pattern).toBeLessThanOrEqual(3600);
      expect(r.pattern.startsWith('/')).toBe(true);
    }
  });

  it('prices are cached 15-60 s, token info for minutes (not seconds)', () => {
    const ttl = (p: string) => ROUTE_DEFS.find((r) => r.pattern === p)!.ttl;
    expect(ttl('/simple/price')).toBeGreaterThanOrEqual(15);
    expect(ttl('/simple/price')).toBeLessThanOrEqual(60);
    expect(ttl('/onchain/simple/networks/:network/token_price/:addresses')).toBeLessThanOrEqual(60);
    expect(ttl('/onchain/networks/:network/tokens/:address/info')).toBeGreaterThanOrEqual(600);
  });

  it('every route has a query parameter list, and nothing else does', () => {
    expect(Object.keys(ROUTE_PARAMS).sort()).toEqual(ROUTE_DEFS.map((r) => r.pattern).sort());
    for (const [pattern, names] of Object.entries(ROUTE_PARAMS)) {
      expect(new Set(names).size, pattern).toBe(names.length);
      for (const n of names) expect(n, pattern).toMatch(/^[a-z][a-z0-9_]*$/);
      expect(names.filter((n) => n.startsWith('x_cg') || n.includes('api_key')), pattern).toEqual([]);
    }
  });

  it('never allowlists account/usage or bulk endpoints', () => {
    const joined = ROUTE_DEFS.map((r) => r.pattern).join('\n');
    expect(joined).not.toMatch(/^\/key$/m);
    expect(joined).not.toMatch(/^\/coins\/list/m);
    expect(joined).not.toMatch(/webhook/i);
  });

  it('matchRoute extracts params and enforces network allowlist', () => {
    const m = matchRoute(['onchain', 'networks', 'solana', 'tokens', SKR, 'info'], SOLANA);
    expect(m?.route.pattern).toBe('/onchain/networks/:network/tokens/:address/info');
    expect(m?.params).toEqual({ network: 'solana', address: SKR });
    expect(matchRoute(['onchain', 'networks', 'eth', 'tokens', SKR, 'info'], SOLANA)).toBeNull();
  });
});

describe('parseCgPath', () => {
  it('splits and decodes', () => {
    expect(parseCgPath('/coins/seeker/market_chart')).toEqual({ ok: true, segments: ['coins', 'seeker', 'market_chart'] });
  });
  it('rejects bad shapes', () => {
    for (const p of ['', '/', 'coins', '/coins/', '//coins', '/coins//x', '/coins/../x', '/coins/%2e%2e/x', '/coins/a%2Fb', '/coins/a b', `/${'a'.repeat(9000)}`]) {
      expect(parseCgPath(p).ok, p.slice(0, 30)).toBe(false);
    }
  });
});

describe('sanitizeQuery / encoding', () => {
  const q = (s: string, params = ['a', 'b', 'c', 'include'], networks = SOLANA) =>
    sanitizeQuery(new URLSearchParams(s), { allowedNetworks: networks, allowedParams: new Set(params) });

  it('sorts and keeps values', () => {
    const r = q('b=2&a=1&c=x%20y');
    expect(r).toEqual({ ok: true, pairs: [['a', '1'], ['b', '2'], ['c', 'x y']] });
  });

  it('encodeQuery keeps commas and colons readable, encodes the rest', () => {
    expect(encodeQuery([['ids', 'a,b'], ['from', '2026-12-01T10:00'], ['q', 'a b&c=d#e']])).toBe('ids=a,b&from=2026-12-01T10:00&q=a%20b%26c%3Dd%23e');
  });

  it('encodePath', () => {
    expect(encodePath(['onchain', 'networks', 'solana', 'tokens', `${SKR},${SKR}`])).toBe(`/onchain/networks/solana/tokens/${SKR},${SKR}`);
  });

  it('empty query is fine', () => {
    expect(q('')).toEqual({ ok: true, pairs: [] });
  });

  it('allows an empty value (e.g. include=)', () => {
    expect(q('include=')).toEqual({ ok: true, pairs: [['include', '']] });
  });

  it('rejects parameters the endpoint does not take', () => {
    expect(q('a=1&zzz=2')).toEqual({ ok: false, message: 'query parameter "zzz" is not supported on this endpoint' });
    expect(q('a=1', [])).toMatchObject({ ok: false });
  });

  it('fills in the network when it is left out, and tidies the value when it is given', () => {
    const net = ['network', 'networks'];
    expect(q('', ['network'])).toEqual({ ok: true, pairs: [['network', 'solana']] });
    expect(q('', ['networks'])).toEqual({ ok: true, pairs: [['networks', 'solana']] });
    expect(q('network=%20Solana%20', net)).toEqual({ ok: true, pairs: [['network', 'solana'], ['networks', 'solana']] });
    expect(q('networks=solana,SOLANA,%20solana', ['networks'])).toEqual({ ok: true, pairs: [['networks', 'solana']] });
    expect(q('networks=eth', ['networks']).ok).toBe(false);
    expect(q('networks=solana,', ['networks']).ok).toBe(false);
    expect(q('network=solana,eth', ['network'], new Set(['solana', 'eth'])).ok).toBe(false);
  });

  it('with several networks allowed, networks defaults to all of them and network must be given', () => {
    const both = new Set(['solana', 'base']);
    expect(q('', ['networks'], both)).toEqual({ ok: true, pairs: [['networks', 'base,solana']] });
    expect(q('networks=solana,base', ['networks'], both)).toEqual(q('networks=base,solana', ['networks'], both));
    expect(q('', ['network'], both)).toEqual({ ok: false, message: 'query parameter "network" is required' });
    expect(q('network=base', ['network'], both)).toEqual({ ok: true, pairs: [['network', 'base']] });
  });
});

describe('redactSecret', () => {
  const enc = (s: string) => new TextEncoder().encode(s).buffer as ArrayBuffer;
  const dec = (b: ArrayBuffer) => new TextDecoder().decode(b);
  it('replaces every occurrence', () => {
    expect(dec(redactSecret(enc('a CG-1 b CG-1'), 'CG-1'))).toBe('a [redacted] b [redacted]');
  });
  it('leaves other bodies untouched (same buffer)', () => {
    const b = enc('nothing here');
    expect(redactSecret(b, 'CG-1')).toBe(b);
    expect(redactSecret(b, null)).toBe(b);
  });
});

describe('cacheNamespace', () => {
  it('is a stable 32 character hex string per secret and differs between secrets', async () => {
    const a = await cacheNamespace('secret-a');
    expect(a).toMatch(/^[0-9a-f]{32}$/);
    expect(await cacheNamespace('secret-a')).toBe(a);
    expect(await cacheNamespace('secret-b')).not.toBe(a);
  });

  it('does not contain the secret', async () => {
    expect(await cacheNamespace('CG-test-key-0123456789abcdef')).not.toContain('CG-test');
  });
});

describe('MemoryCache', () => {
  const entry = (n: number, storedAt = 0, ttlMs = 1000): CacheEntry => ({ status: 200, body: new ArrayBuffer(n), contentType: 'application/json', storedAt, ttlMs });

  it('serves a 404 only while it is fresh, never stale', () => {
    let t = 0;
    const c = new MemoryCache(10, 1_000_000, 500, () => t);
    c.set('k', { ...entry(10, 0, 1000), status: 404 });
    expect(c.get('k').state).toBe('hit');
    t = 1200;
    expect(c.get('k').state).toBe('miss');
  });

  it('hit -> stale -> miss lifecycle', () => {
    let t = 0;
    const c = new MemoryCache(10, 1_000_000, 500, () => t);
    c.set('k', entry(10, 0, 1000));
    expect(c.get('k').state).toBe('hit');
    t = 1200;
    expect(c.get('k').state).toBe('stale');
    t = 1600;
    expect(c.get('k').state).toBe('miss');
    expect(c.size).toBe(0);
  });

  it('evicts least recently used entries by count and by bytes', () => {
    const c = new MemoryCache(2, 1_000_000, 0, () => 0);
    c.set('a', entry(1));
    c.set('b', entry(1));
    c.get('a');
    c.set('c', entry(1));
    expect(c.get('b').state).toBe('miss');
    expect(c.get('a').state).toBe('hit');
    expect(c.get('c').state).toBe('hit');

    const bytes = new MemoryCache(100, 100, 0, () => 0);
    bytes.set('x', entry(20));
    bytes.set('y', entry(20));
    bytes.set('z', entry(20));
    bytes.set('w', entry(20));
    bytes.set('v', entry(20));
    bytes.set('u', entry(20));
    expect(bytes.get('x').state).toBe('miss');
  });

  it('a huge entry for a key also drops the older entry under that key', () => {
    const c = new MemoryCache(10, 100, 0, () => 0);
    c.set('k', entry(10));
    c.set('k', entry(90));
    expect(c.get('k').state).toBe('miss');
  });

  it('refuses a single huge entry instead of flushing the cache', () => {
    const c = new MemoryCache(10, 100, 0, () => 0);
    c.set('small', entry(10));
    c.set('huge', entry(90));
    expect(c.get('small').state).toBe('hit');
    expect(c.get('huge').state).toBe('miss');
  });
});
