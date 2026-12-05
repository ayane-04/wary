import { createExecutionContext, waitOnExecutionContext } from 'cloudflare:test';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import worker, { __setIconForTests } from '../src/index';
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

describe('static routes do not weaken the proxy', () => {
  it('/cg still requires the app header and the allowlist', async () => {
    mockUpstream();
    expect((await call('/cg/simple/price?ids=solana&vs_currencies=usd', { app: false })).status).toBe(403);
    expect((await call('/cg/.well-known/assetlinks.json')).status).toBe(404);
    expect((await call('/cg/icon.png')).status).toBe(404);
  });
});
