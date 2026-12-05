export interface CacheEntry {
  status: number;
  body: ArrayBuffer;
  contentType: string;
  storedAt: number;
  ttlMs: number;
}

export type Lookup =
  | { state: 'hit'; entry: CacheEntry }
  | { state: 'stale'; entry: CacheEntry }
  | { state: 'miss' };

export class MemoryCache {
  private readonly map = new Map<string, CacheEntry>();
  private bytes = 0;

  constructor(
    private readonly maxEntries = 300,
    private readonly maxBytes = 16 * 1024 * 1024,
    private readonly staleMs = 5 * 60_000,
    private readonly now: () => number = () => Date.now(),
  ) {}

  get(key: string): Lookup {
    const e = this.map.get(key);
    if (!e) return { state: 'miss' };
    const age = this.now() - e.storedAt;
    if (age < e.ttlMs) {
      this.map.delete(key);
      this.map.set(key, e);
      return { state: 'hit', entry: e };
    }
    if (e.status === 200 && age < e.ttlMs + this.staleMs) return { state: 'stale', entry: e };
    this.delete(key);
    return { state: 'miss' };
  }

  set(key: string, entry: CacheEntry): void {
    this.delete(key);
    if (entry.body.byteLength > this.maxBytes / 4) return;
    this.map.set(key, entry);
    this.bytes += entry.body.byteLength;
    while (this.map.size > this.maxEntries || this.bytes > this.maxBytes) {
      const oldest = this.map.keys().next();
      if (oldest.done) break;
      this.delete(oldest.value);
    }
  }

  clear(): void {
    this.map.clear();
    this.bytes = 0;
  }

  get size(): number {
    return this.map.size;
  }

  private delete(key: string): void {
    const e = this.map.get(key);
    if (e) {
      this.bytes -= e.body.byteLength;
      this.map.delete(key);
    }
  }
}

// The Cache API is keyed by URL. The host part is derived from a secret so that other tenants on
// workers.dev, if the cache is shared with them, cannot guess the keys to read or poison them.
const NAMESPACES = new Map<string, Promise<string>>();
const H_STATUS = 'x-lt-status';
const H_STORED = 'x-lt-stored-at';
const H_TTL = 'x-lt-ttl-ms';
const MAX_API_TTL_MS = 3_600_000;
const CLOCK_SKEW_MS = 5_000;

export function cacheNamespace(secret: string): Promise<string> {
  let p = NAMESPACES.get(secret);
  if (!p) {
    p = (async () => {
      const key = await crypto.subtle.importKey('raw', new TextEncoder().encode(secret), { name: 'HMAC', hash: 'SHA-256' }, false, ['sign']);
      const mac = new Uint8Array(await crypto.subtle.sign('HMAC', key, new TextEncoder().encode('longtail-cache-v1')));
      return Array.from(mac.slice(0, 16), (b) => b.toString(16).padStart(2, '0')).join('');
    })();
    NAMESPACES.set(secret, p);
  }
  return p;
}

function cacheRequest(namespace: string, key: string): Request {
  return new Request(`https://${namespace}.invalid${key}`);
}

export async function apiCacheGet(namespace: string, key: string, now: number = Date.now()): Promise<CacheEntry | null> {
  try {
    const res = await caches.default.match(cacheRequest(namespace, key));
    if (!res) return null;
    const storedAt = Number(res.headers.get(H_STORED));
    const ttlMs = Number(res.headers.get(H_TTL));
    const status = Number(res.headers.get(H_STATUS));
    if (status !== 200 && status !== 404) return null;
    if (!(ttlMs > 0 && ttlMs <= MAX_API_TTL_MS)) return null;
    if (!Number.isFinite(storedAt) || storedAt > now + CLOCK_SKEW_MS || now - storedAt >= ttlMs) return null;
    return {
      status,
      body: await res.arrayBuffer(),
      contentType: res.headers.get('content-type') ?? 'application/json; charset=utf-8',
      storedAt,
      ttlMs,
    };
  } catch {
    return null;
  }
}

export async function apiCachePut(namespace: string, key: string, entry: CacheEntry): Promise<void> {
  try {
    const seconds = Math.max(1, Math.floor(entry.ttlMs / 1000));
    await caches.default.put(
      cacheRequest(namespace, key),
      new Response(entry.body.slice(0), {
        // Stored as 200 so Cloudflare's per-status edge TTLs never apply; the real status is in a header.
        status: 200,
        headers: {
          'content-type': entry.contentType,
          'cache-control': `public, max-age=${seconds}`,
          [H_STATUS]: String(entry.status),
          [H_STORED]: String(entry.storedAt),
          [H_TTL]: String(entry.ttlMs),
        },
      }),
    );
  } catch {
    return;
  }
}
