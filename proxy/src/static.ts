import { ICON_PNG_BASE64 } from './icon.generated';
import { PAGES } from './legal';

export const ASSET_LINKS_PATH = '/.well-known/assetlinks.json';
export const ICON_PATH = '/icon.png';

const PAGE_HEADERS = {
  'content-type': 'text/html; charset=utf-8',
  'cache-control': 'public, max-age=300',
  'x-content-type-options': 'nosniff',
  'referrer-policy': 'no-referrer',
  'content-security-policy': "default-src 'none'; style-src 'unsafe-inline'; img-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'",
};

export function isPagePath(pathname: string): boolean {
  return PAGES.has(pathname);
}

// Served byte for byte as requested for the app (package app.wary, release certificate SHA-256, both public).
export const ASSET_LINKS_BODY =
  '[{"relation":["delegate_permission/common.handle_all_urls"],"target":{"namespace":"android_app","package_name":"app.wary","sha256_cert_fingerprints":["FB:16:90:18:D7:38:A8:D5:6E:0C:9A:EC:34:B5:56:94:FD:78:8C:9F:EF:B2:8B:D6:1C:6F:24:A5:11:23:7A:05"]}}]';

let iconOverride: string | null | undefined;
let iconCache: { source: string | null; bytes: Uint8Array | null } | undefined;

export function __setIconForTests(base64: string | null | undefined): void {
  iconOverride = base64;
  iconCache = undefined;
}

function iconBytes(): Uint8Array | null {
  const source = iconOverride !== undefined ? iconOverride : ICON_PNG_BASE64;
  if (iconCache && iconCache.source === source) return iconCache.bytes;
  let bytes: Uint8Array | null = null;
  if (source) {
    const bin = atob(source);
    bytes = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
  }
  iconCache = { source, bytes };
  return bytes;
}

export function staticResponse(pathname: string, method = 'GET'): Response | null {
  const html = PAGES.get(pathname);
  if (html !== undefined) {
    return new Response(method === 'HEAD' ? null : html, { status: 200, headers: PAGE_HEADERS });
  }
  if (pathname === ASSET_LINKS_PATH) {
    return new Response(ASSET_LINKS_BODY, {
      status: 200,
      headers: {
        'content-type': 'application/json',
        'cache-control': 'public, max-age=300',
        'x-content-type-options': 'nosniff',
      },
    });
  }
  if (pathname === ICON_PATH) {
    const bytes = iconBytes();
    if (!bytes) {
      return new Response(JSON.stringify({ error: 'not_found', message: 'No app icon has been published yet.' }), {
        status: 404,
        headers: { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store', 'x-content-type-options': 'nosniff' },
      });
    }
    return new Response(bytes, {
      status: 200,
      headers: {
        'content-type': 'image/png',
        'content-length': String(bytes.byteLength),
        'cache-control': 'public, max-age=86400',
        'x-content-type-options': 'nosniff',
      },
    });
  }
  return null;
}
