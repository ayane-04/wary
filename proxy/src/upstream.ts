import type { Config } from './config';

export interface UpstreamResult {
  kind: 'response';
  status: number;
  body: ArrayBuffer;
  contentType: string;
  retryAfter: string | null;
}

export interface UpstreamFailure {
  kind: 'failure';
  reason: 'timeout' | 'network' | 'too_large' | 'redirect';
}

const MAX_BODY_BYTES = 8 * 1024 * 1024;
const REDACT_SCAN_LIMIT = 256 * 1024;
const USER_AGENT = 'longtail-seeker-proxy/1.0';

export function redactSecret(body: ArrayBuffer, secret: string | null): ArrayBuffer {
  if (!secret || body.byteLength === 0 || body.byteLength > REDACT_SCAN_LIMIT) return body;
  const text = new TextDecoder().decode(body);
  if (!text.includes(secret)) return body;
  return new TextEncoder().encode(text.split(secret).join('[redacted]')).buffer as ArrayBuffer;
}

function failureFor(err: unknown): UpstreamFailure {
  const name = err instanceof Error ? err.name : '';
  return { kind: 'failure', reason: name === 'TimeoutError' || name === 'AbortError' ? 'timeout' : 'network' };
}

export async function callUpstream(cfg: Config, path: string, query: string): Promise<UpstreamResult | UpstreamFailure> {
  const url = cfg.baseUrl + path + (query ? `?${query}` : '');
  const headers = new Headers({ accept: 'application/json', 'user-agent': USER_AGENT });
  if (cfg.keyHeader && cfg.apiKey) headers.set(cfg.keyHeader, cfg.apiKey);

  let res: Response;
  try {
    // Redirects are never followed: the key header would travel with them.
    res = await fetch(url, { method: 'GET', headers, redirect: 'manual', signal: AbortSignal.timeout(cfg.timeoutMs) });
  } catch (err) {
    return failureFor(err);
  }

  if (res.status >= 300 && res.status < 400) {
    await res.body?.cancel().catch(() => undefined);
    return { kind: 'failure', reason: 'redirect' };
  }

  const declared = Number(res.headers.get('content-length'));
  if (Number.isFinite(declared) && declared > MAX_BODY_BYTES) {
    await res.body?.cancel().catch(() => undefined);
    return { kind: 'failure', reason: 'too_large' };
  }

  let body: ArrayBuffer;
  try {
    body = await res.arrayBuffer();
  } catch (err) {
    return failureFor(err);
  }
  if (body.byteLength > MAX_BODY_BYTES) return { kind: 'failure', reason: 'too_large' };

  if (res.status >= 400) body = redactSecret(body, cfg.apiKey);

  return {
    kind: 'response',
    status: res.status,
    body,
    contentType: res.headers.get('content-type') ?? 'application/json; charset=utf-8',
    retryAfter: res.headers.get('retry-after'),
  };
}
