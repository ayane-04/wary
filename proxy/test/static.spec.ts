import { createExecutionContext, waitOnExecutionContext } from 'cloudflare:test';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import worker, { __setIconForTests } from '../src/index';
import { CONTACT_EMAIL, LEGAL_UPDATED } from '../src/legal';
import { ASSET_LINKS_BODY } from '../src/static';
import { TEST_KEY, call, makeEnv, mockUpstream, resetAll } from './helpers';

beforeEach(() => resetAll());
afterEach(() => {
  __setIconForTests(undefined);
  resetAll();
});

const EXPECTED_ASSETLINKS =
  '[{"relation":["delegate_permission/common.handle_all_urls"],"target":{"namespace":"android_app","package_name":"app.wary","sha256_cert_fingerprints":["FB:16:90:18:D7:38:A8:D5:6E:0C:9A:EC:34:B5:56:94:FD:78:8C:9F:EF:B2:8B:D6:1C:6F:24:A5:11:23:7A:05"]}}]';

const TINY_PNG_BASE64 = 'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==';

async function anonymous(path: string, method = 'GET'): Promise<Response> {
  const ctx = createExecutionContext();
  const res = await worker.fetch!(new Request(`https://proxy.test${path}`, { method }), {}, ctx);
  await waitOnExecutionContext(ctx);
  return res;
}

describe('GET /.well-known/assetlinks.json (Digital Asset Links for MWA identity)', () => {
  it('serves the exact JSON with Content-Type application/json, no header or config needed', async () => {
    const { calls } = mockUpstream();
    const res = await anonymous('/.well-known/assetlinks.json');
    expect(res.status).toBe(200);
    expect(res.headers.get('content-type')).toBe('application/json');
    expect(await res.text()).toBe(EXPECTED_ASSETLINKS);
    expect(calls).toHaveLength(0);
  });

  it('the constant in the source is the same string', () => {
    expect(ASSET_LINKS_BODY).toBe(EXPECTED_ASSETLINKS);
  });

  it('parses to the structure the MWA verifier checks (handle_all_urls, android_app, app.wary, one SHA-256 fingerprint)', async () => {
    const parsed = JSON.parse(await (await anonymous('/.well-known/assetlinks.json')).text()) as Array<{
      relation: string[];
      target: { namespace: string; package_name: string; sha256_cert_fingerprints: string[] };
    }>;
    expect(parsed).toHaveLength(1);
    expect(parsed[0]!.relation).toEqual(['delegate_permission/common.handle_all_urls']);
    expect(parsed[0]!.target.namespace).toBe('android_app');
    expect(parsed[0]!.target.package_name).toBe('app.wary');
    const [fp] = parsed[0]!.target.sha256_cert_fingerprints;
    expect(parsed[0]!.target.sha256_cert_fingerprints).toHaveLength(1);
    expect(fp).toMatch(/^([0-9A-F]{2}:){31}[0-9A-F]{2}$/);
  });

  it('is GET only', async () => {
    for (const method of ['POST', 'PUT', 'DELETE', 'PATCH', 'OPTIONS', 'HEAD']) {
      const res = await anonymous('/.well-known/assetlinks.json', method);
      expect(res.status, method).toBe(405);
      expect(res.headers.get('allow')).toBe('GET');
    }
  });

  it('ignores a query string, answers only the exact path, does not redirect', async () => {
    expect((await anonymous('/.well-known/assetlinks.json?x=1')).status).toBe(200);
    for (const p of ['/.well-known/assetlinks.json/', '/.well-known/assetlinks', '/.well-known/AssetLinks.json', '/.well-known/']) {
      expect((await anonymous(p)).status, p).toBe(404);
    }
    const res = await anonymous('/.well-known/assetlinks.json');
    expect(res.redirected).toBe(false);
    expect(res.headers.get('location')).toBeNull();
  });

  it('has no CORS headers, no cookies and never contains the CoinGecko key', async () => {
    const res = await call('/.well-known/assetlinks.json', { env: makeEnv() });
    expect(res.status).toBe(200);
    expect(res.headers.get('set-cookie')).toBeNull();
    const dump = `${[...res.headers].map(([k, v]) => `${k}: ${v}`).join('\n')}\n${await res.text()}`;
    expect(dump).not.toContain(TEST_KEY);
  });
});

describe('GET /icon.png (app icon shown by wallets)', () => {
  it('answers 404 until an icon has been embedded (npm run embed-icon)', async () => {
    __setIconForTests(null);
    const res = await anonymous('/icon.png');
    expect(res.status).toBe(404);
    expect(await res.json()).toMatchObject({ error: 'not_found' });
  });

  it('serves the embedded PNG byte for byte with Content-Type image/png, no header or config needed', async () => {
    __setIconForTests(TINY_PNG_BASE64);
    const { calls } = mockUpstream();
    const res = await anonymous('/icon.png');
    expect(res.status).toBe(200);
    expect(res.headers.get('content-type')).toBe('image/png');
    const bytes = new Uint8Array(await res.arrayBuffer());
    const expected = Uint8Array.from(atob(TINY_PNG_BASE64), (c) => c.charCodeAt(0));
    expect(bytes).toEqual(expected);
    expect([...bytes.slice(0, 8)]).toEqual([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]);
    expect(res.headers.get('content-length')).toBe(String(expected.byteLength));
    expect(res.headers.get('cache-control')).toContain('max-age=');
    expect(calls).toHaveLength(0);
  });

  it('is GET only and exact-path only', async () => {
    __setIconForTests(TINY_PNG_BASE64);
    expect((await anonymous('/icon.png', 'POST')).status).toBe(405);
    expect((await anonymous('/icon.png?v=2')).status).toBe(200);
    for (const p of ['/icon.png/', '/Icon.png', '/icon.PNG', '/icon']) expect((await anonymous(p)).status, p).toBe(404);
  });
});

describe.each([
  { path: '/privacy', title: 'Privacy policy', other: '/terms' },
  { path: '/terms', title: 'Terms of use', other: '/privacy' },
])('GET $path (page linked from the app and the store listing)', ({ path, title, other }) => {
  it('serves an HTML page with no header or config needed', async () => {
    const { calls } = mockUpstream();
    const res = await anonymous(path);
    expect(res.status).toBe(200);
    expect(res.headers.get('content-type')).toBe('text/html; charset=utf-8');
    const html = await res.text();
    expect(html.startsWith('<!doctype html>')).toBe(true);
    expect(html).toContain('<html lang="en">');
    expect(html).toContain('<meta name="viewport"');
    expect(html).toContain(`<title>${title} - Wary</title>`);
    expect(html).toContain(`<h1>${title}</h1>`);
    expect(html).toContain(`Last updated: ${LEGAL_UPDATED}`);
    expect(html).toContain(`href="mailto:${CONTACT_EMAIL}"`);
    expect(html).toContain(`href="${other}"`);
    expect(calls).toHaveLength(0);
  });

  it('is cacheable for minutes, not served with CORS headers or cookies', async () => {
    const res = await anonymous(path);
    expect(res.headers.get('cache-control')).toBe('public, max-age=300');
    expect(res.headers.get('access-control-allow-origin')).toBeNull();
    expect(res.headers.get('set-cookie')).toBeNull();
  });

  it('sends headers that keep the page inert: nosniff, no referrer, a CSP that allows no script', async () => {
    const res = await anonymous(path);
    expect(res.headers.get('x-content-type-options')).toBe('nosniff');
    expect(res.headers.get('referrer-policy')).toBe('no-referrer');
    const csp = res.headers.get('content-security-policy') ?? '';
    expect(csp).toContain("default-src 'none'");
    expect(csp).toContain("frame-ancestors 'none'");
    expect(csp).not.toMatch(/script-src|unsafe-eval/);
  });

  it('contains no script, no remote resources and only https links to other sites', async () => {
    const html = await (await anonymous(path)).text();
    expect(html).not.toMatch(/<script|<iframe|<form|javascript:|onerror=|onclick=/i);
    expect(html).not.toMatch(/(?:src|srcset)="(?!\/icon\.png")/);
    const hrefs = [...html.matchAll(/href="([^"]+)"/g)].map((m) => m[1]!);
    expect(hrefs.length).toBeGreaterThan(1);
    for (const href of hrefs) {
      expect(href.startsWith('/') || href.startsWith('mailto:') || href.startsWith('https://'), href).toBe(true);
    }
  });

  it('answers HEAD with the same headers and no body, so link checkers can verify it', async () => {
    const get = await anonymous(path);
    const head = await anonymous(path, 'HEAD');
    expect(head.status).toBe(200);
    expect(head.headers.get('content-type')).toBe(get.headers.get('content-type'));
    expect(head.headers.get('content-security-policy')).toBe(get.headers.get('content-security-policy'));
    expect(await head.text()).toBe('');
  });

  it('rejects other methods with 405 and Allow: GET, HEAD', async () => {
    for (const method of ['POST', 'PUT', 'DELETE', 'PATCH', 'OPTIONS']) {
      const res = await anonymous(path, method);
      expect(res.status, method).toBe(405);
      expect(res.headers.get('allow'), method).toBe('GET, HEAD');
    }
  });

  it('ignores a query string and answers only the exact path, with no redirect', async () => {
    expect((await anonymous(`${path}?utm_source=store`)).status).toBe(200);
    for (const p of [`${path}/`, `${path}.html`, path.toUpperCase(), `${path}/x`, `/x${path}`]) {
      expect((await anonymous(p)).status, p).toBe(404);
    }
    const res = await anonymous(path);
    expect(res.redirected).toBe(false);
    expect(res.headers.get('location')).toBeNull();
  });

  it('never contains the CoinGecko key', async () => {
    const res = await call(path, { env: makeEnv() });
    expect(res.status).toBe(200);
    expect(await res.text()).not.toContain(TEST_KEY);
  });
});

describe('privacy policy content', () => {
  it('names every service that receives data and the data it receives', async () => {
    const html = await (await anonymous('/privacy')).text();
    for (const word of [
      'Cloudflare',
      'CoinGecko',
      'GeckoTerminal',
      'api.mainnet-beta.solana.com',
      'solana.api.pocket.network',
      'Jupiter',
      'api.jup.ag',
      'Google ML Kit',
      'Durable Object',
      'point-in-time recovery',
      "does not turn off Android's backup",
      'IP address',
      'wallet',
      'clipboard',
    ]) {
      expect(html, word).toContain(word);
    }
  });

  it('states that the proxy writes no request logs and that Wary has no accounts or ads', async () => {
    const html = await (await anonymous('/privacy')).text();
    expect(html).toContain('writes no request logs');
    expect(html).toContain('no accounts, no ads');
    expect(html).toContain('never sees your private keys');
  });

  it('links to the privacy policy of each service', async () => {
    const html = await (await anonymous('/privacy')).text();
    for (const host of ['www.coingecko.com', 'developers.jup.ag', 'pocket.network', 'www.cloudflare.com', 'developers.google.com']) {
      expect(html, host).toContain(`href="https://${host}/`);
    }
  });
});

describe('terms of use content', () => {
  it('says the app gives no financial advice, swaps are final, and Wary takes no fee', async () => {
    const html = await (await anonymous('/terms')).text();
    expect(html).toContain('not financial, investment, tax or legal advice');
    expect(html).toContain('cannot be undone');
    expect(html).toContain('Wary adds no fee of its own');
    expect(html).toContain('not affiliated with, sponsored or endorsed by CoinGecko');
  });
});

describe('static routes do not weaken the proxy', () => {
  it('/cg still requires the app header and the allowlist', async () => {
    mockUpstream();
    expect((await call('/cg/simple/price?ids=solana&vs_currencies=usd', { app: false })).status).toBe(403);
    expect((await call('/cg/.well-known/assetlinks.json')).status).toBe(404);
    expect((await call('/cg/icon.png')).status).toBe(404);
    expect((await call('/cg/privacy')).status).toBe(404);
    expect((await call('/cg/terms')).status).toBe(404);
  });

  it('HEAD is still refused everywhere except the two pages', async () => {
    for (const p of ['/health', '/.well-known/assetlinks.json', '/icon.png', '/cg/ping']) {
      const res = await anonymous(p, 'HEAD');
      expect(res.status, p).toBe(405);
      expect(res.headers.get('allow'), p).toBe('GET');
    }
  });
});
