export type ErrorCode =
  | 'not_found'
  | 'method_not_allowed'
  | 'app_not_allowed'
  | 'invalid_path'
  | 'invalid_query'
  | 'plan_restricted'
  | 'rate_limited'
  | 'upstream_unavailable'
  | 'upstream_timeout'
  | 'proxy_misconfigured';

const BASE_HEADERS: Record<string, string> = {
  'content-type': 'application/json; charset=utf-8',
  'cache-control': 'no-store',
  'x-content-type-options': 'nosniff',
};

export function errorResponse(status: number, error: ErrorCode, message: string, extra: Record<string, string> = {}): Response {
  return new Response(JSON.stringify({ error, message }), {
    status,
    headers: { ...BASE_HEADERS, 'x-proxy-error': error, ...extra },
  });
}

export function jsonResponse(status: number, body: unknown, extra: Record<string, string> = {}): Response {
  return new Response(JSON.stringify(body), { status, headers: { ...BASE_HEADERS, ...extra } });
}

export function safeEqual(a: string, b: string): boolean {
  const ea = new TextEncoder().encode(a);
  const eb = new TextEncoder().encode(b);
  let diff = ea.length ^ eb.length;
  const n = Math.max(ea.length, eb.length);
  for (let i = 0; i < n; i++) diff |= (ea[i] ?? 0) ^ (eb[i] ?? 0);
  return diff === 0;
}
