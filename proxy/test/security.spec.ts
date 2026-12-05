import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { APP_ID, SKR, TEST_KEY, call, json, makeEnv, mockUpstream, resetAll } from './helpers';

beforeEach(() => resetAll());
afterEach(() => resetAll());

const PRICE = '/cg/simple/price?ids=solana&vs_currencies=usd';

describe('app identification header (X-Longtail-App)', () => {
  it('missing header -> 403 app_not_allowed, CoinGecko not called', async () => {
    const { calls } = mockUpstream();
    const res = await call(PRICE, { app: false });
    expect(res.status).toBe(403);
    expect(await res.json()).toMatchObject({ error: 'app_not_allowed' });
    expect(calls).toHaveLength(0);
  });

  it('wrong header -> 403', async () => {
    const { calls } = mockUpstream();
    const res = await call(PRICE, { headers: { 'x-longtail-app': 'nope' } });
    expect(res.status).toBe(403);
    expect(calls).toHaveLength(0);
  });

  it('near-miss values (prefix, suffix, case) are rejected', async () => {
    const { calls } = mockUpstream();
    // Headers strips leading and trailing whitespace itself, so those cases cannot be tested here.
    for (const v of [APP_ID.slice(0, -1), APP_ID + 'x', APP_ID.toUpperCase(), APP_ID.replace('1', 'l'), '']) {
      const res = await call(PRICE, { headers: { 'x-longtail-app': v } });
      expect(res.status, JSON.stringify(v)).toBe(403);
    }
    expect(calls).toHaveLength(0);
  });

  it('accepts any of several configured ids (rotation)', async () => {
    mockUpstream();
    const env = makeEnv({ APP_CLIENT_IDS: ' old-id , new-id ' });
    expect((await call(PRICE, { env, headers: { 'x-longtail-app': 'old-id' } })).status).toBe(200);
    expect((await call(PRICE, { env, headers: { 'x-longtail-app': 'new-id' } })).status).toBe(200);
    expect((await call(PRICE, { env, headers: { 'x-longtail-app': APP_ID } })).status).toBe(403);
  });

  it('fails closed: no APP_CLIENT_IDS configured -> 500 proxy_misconfigured, never an open relay', async () => {
    const { calls } = mockUpstream();
    for (const ids of ['', undefined, ' , ']) {
      const res = await call(PRICE, { env: makeEnv({ APP_CLIENT_IDS: ids }), app: false });
      expect(res.status, String(ids)).toBe(500);
      expect(await res.json()).toMatchObject({ error: 'proxy_misconfigured' });
    }
    expect(calls).toHaveLength(0);
  });

  it('APP_CHECK=off explicitly disables the check (local experiments only)', async () => {
    mockUpstream();
    const res = await call(PRICE, { env: makeEnv({ APP_CLIENT_IDS: '', APP_CHECK: 'off' }), app: false });
    expect(res.status).toBe(200);
  });

  it('unknown paths under /cg also answer 403 without the header (no allowlist probing)', async () => {
    const res = await call('/cg/key', { app: false });
    expect(res.status).toBe(403);
  });
});

describe('query parameter sanitising', () => {
  it('rejects credential-looking parameters with 400 and never forwards them', async () => {
    const { calls } = mockUpstream();
    for (const q of ['x_cg_pro_api_key=evil', 'x_cg_demo_api_key=evil', 'x_cg_api_key=evil', 'api_key=evil', 'apikey=evil', 'key=evil', 'access_token=evil']) {
      const res = await call(`/cg/simple/price?ids=solana&vs_currencies=usd&${q}`);
      expect(res.status, q).toBe(400);
      expect(((await res.json()) as { error: string }).error).toBe('invalid_query');
    }
    expect(calls).toHaveLength(0);
  });

  it('rejects odd parameter names, duplicates, control characters and oversize values', async () => {
    const { calls } = mockUpstream();
    const cases: Record<string, string> = {
      uppercase: '/cg/simple/price?IDS=solana&vs_currencies=usd',
      'bracket name': '/cg/simple/price?ids[]=solana&vs_currencies=usd',
      duplicate: '/cg/simple/price?ids=solana&ids=bitcoin&vs_currencies=usd',
      'control char': '/cg/simple/price?ids=sol%00ana&vs_currencies=usd',
      newline: '/cg/simple/price?ids=sol%0Aana&vs_currencies=usd',
      'huge value': `/cg/simple/price?ids=${'a'.repeat(9000)}&vs_currencies=usd`,
      'long search': `/cg/search?query=${'a'.repeat(101)}`,
    };
    for (const [name, path] of Object.entries(cases)) {
      const res = await call(path);
      expect(res.status, name).toBe(400);
    }
    expect(calls).toHaveLength(0);
  });

  it('rejects a long list of made-up parameters', async () => {
    const { calls } = mockUpstream();
    const many = Array.from({ length: 61 }, (_, i) => `p${i}=1`).join('&');
    const res = await call(`/cg/simple/price?${many}`);
    expect(res.status).toBe(400);
    expect(calls).toHaveLength(0);
  });

  it('network / networks parameters must stay inside the allowlist', async () => {
    const { calls } = mockUpstream();
    expect((await call(`/cg/onchain/search/pools?query=${SKR}&network=eth`)).status).toBe(400);
    expect((await call(`/cg/onchain/wallets/${SKR}/balances?networks=eth,base`)).status).toBe(400);
    expect((await call(`/cg/onchain/wallets/${SKR}/balances?networks=solana,eth`)).status).toBe(400);
    expect((await call(`/cg/onchain/wallets/${SKR}/balances?networks=`)).status).toBe(400);
    expect(calls).toHaveLength(0);
    expect((await call(`/cg/onchain/wallets/${SKR}/balances?networks=solana`)).status).toBe(200);
    expect((await call(`/cg/onchain/search/pools?query=${SKR}&network=solana`)).status).toBe(200);
  });

  it('allows free text and unicode in `query` (token names) and re-encodes it safely', async () => {
    const { calls } = mockUpstream();
    const res = await call(`/cg/search?query=${encodeURIComponent('狗币 & friends#1')}`);
    expect(res.status).toBe(200);
    const sent = new URL(calls[0]!.url);
    expect(sent.origin + sent.pathname).toBe('https://pro-api.coingecko.com/api/v3/search');
    expect(sent.searchParams.get('query')).toBe('狗币 & friends#1');
    expect([...sent.searchParams.keys()]).toEqual(['query']);
  });
});

describe('credentials', () => {
  it('forwards only the CoinGecko key header; client headers are never passed upstream', async () => {
    const { calls } = mockUpstream();
    await call(PRICE, {
      headers: {
        'x-cg-pro-api-key': 'attacker-key',
        'x-cg-demo-api-key': 'attacker-demo',
        authorization: 'Bearer abc',
        cookie: 'a=b',
        'x-forwarded-for': '1.2.3.4',
        'user-agent': 'evil/1.0',
      },
    });
    expect(calls).toHaveLength(1);
    const h = calls[0]!.headers;
    expect(h.get('x-cg-pro-api-key')).toBe(TEST_KEY);
    expect(h.get('x-cg-demo-api-key')).toBeNull();
    expect(h.get('authorization')).toBeNull();
    expect(h.get('cookie')).toBeNull();
    expect(h.get('x-longtail-app')).toBeNull();
    expect(h.get('x-forwarded-for')).toBeNull();
    expect(h.get('user-agent')).toBe('longtail-seeker-proxy/1.0');
    expect(calls[0]!.url).not.toContain(TEST_KEY);
  });

  it('redacts the key if CoinGecko ever reflects it in an error body', async () => {
    mockUpstream(() => json({ error: `invalid key ${TEST_KEY} for plan` }, 401));
    const res = await call(PRICE);
    expect(res.status).toBe(401);
    const text = await res.text();
    expect(text).not.toContain(TEST_KEY);
    expect(text).toContain('[redacted]');
  });

  it('never exposes the key in any proxy-generated error or header', async () => {
    mockUpstream(() => json({ ok: true }));
    const responses: Response[] = [];
    responses.push(await call(PRICE, { app: false }));
    responses.push(await call('/cg/nope'));
    responses.push(await call('/cg/simple//price'));
    responses.push(await call(`${PRICE}&x_cg_pro_api_key=1`));
    responses.push(await call(PRICE, { method: 'POST' }));
    responses.push(await call(PRICE, { env: makeEnv({ RATE_LIMIT_PER_MINUTE: '1' }), ip: '192.0.2.1' }));
    responses.push(await call(PRICE, { env: makeEnv({ RATE_LIMIT_PER_MINUTE: '1' }), ip: '192.0.2.1' }));
    responses.push(await call(PRICE, { env: makeEnv({ COINGECKO_PLAN: 'bogus' }) }));
    for (const r of responses) {
      const dump = `${r.status} ${[...r.headers].map(([k, v]) => `${k}: ${v}`).join('\n')}\n${await r.text()}`;
      expect(dump).not.toContain(TEST_KEY);
    }
  });

  it('upstream response headers are not copied to the client', async () => {
    mockUpstream(() => json({ ok: true }, 200, { 'set-cookie': 'session=abc', 'x-secret-thing': 'boom', server: 'cloudflare', 'cf-ray': 'abc' }));
    const res = await call(PRICE);
    expect(res.headers.get('set-cookie')).toBeNull();
    expect(res.headers.get('x-secret-thing')).toBeNull();
    expect(res.headers.get('cf-ray')).toBeNull();
  });

  it('does not send CORS headers (native app only; browsers cannot reuse the relay)', async () => {
    mockUpstream();
    const res = await call(PRICE);
    expect(res.headers.get('access-control-allow-origin')).toBeNull();
  });
});

describe('misconfiguration fails closed', () => {
  it('plan=pro without a key -> 500 proxy_misconfigured (and no upstream call)', async () => {
    const { calls } = mockUpstream();
    const res = await call(PRICE, { env: makeEnv({ COINGECKO_API_KEY: '' }) });
    expect(res.status).toBe(500);
    expect(await res.json()).toMatchObject({ error: 'proxy_misconfigured' });
    expect(calls).toHaveLength(0);
  });

  it('unknown plan -> 500', async () => {
    const { calls } = mockUpstream();
    const res = await call(PRICE, { env: makeEnv({ COINGECKO_PLAN: 'enterprise-plus' }) });
    expect(res.status).toBe(500);
    expect(calls).toHaveLength(0);
  });
});
