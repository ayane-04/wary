import { APP_HEADER, loadConfig, type Config } from './config';
import { MemoryCache, apiCacheGet, apiCachePut, cacheNamespace, type CacheEntry } from './cache';
import { MemoryLimiter, clientKey } from './ratelimit';
import { errorResponse, jsonResponse, safeEqual } from './respond';
import { NOT_FOUND_TTL_SECONDS, matchRoute, parseCgPath, type RouteDef } from './routes';
import { encodePath, encodeQuery, sanitizeQuery } from './sanitize';
import { isPagePath, staticResponse } from './static';
import { callUpstream, type UpstreamFailure, type UpstreamResult } from './upstream';
import type { BudgetResult } from './budget';
import type { Env } from './types';

export { Budget } from './budget';
export { __setIconForTests } from './static';
export { ROUTE_DEFS } from './routes';
export type { Env } from './types';

interface BudgetDenied {
  kind: 'denied';
  reason: NonNullable<BudgetResult['reason']>;
  retryAfterSeconds: number;
}
type Outcome = UpstreamResult | UpstreamFailure | BudgetDenied;
type CacheState = 'HIT' | 'MISS' | 'STALE' | 'BYPASS';
type CacheLayer = 'memory' | 'cache-api';

const BUDGET_TIMEOUT_MS = 2_000;
const BUDGET_RETRY_MS = 15_000;
const DEGRADED_DIVISOR = 4;
const INFLIGHT_GRACE_MS = BUDGET_TIMEOUT_MS + 1_000;
const FOLLOWER_POLL_MS = 25;
const FOLLOWER_ATTEMPTS = 3;

const memoryCache = new MemoryCache();
const memoryLimiters = new Map<string, MemoryLimiter>();
interface Flight {
  startedAt: number;
  client: string;
  done: boolean;
  outcome: Outcome | null;
}

const inflight = new Map<string, Flight>();
let budgetDownUntil = 0;

function memoryLimiter(name: string, limit: number): MemoryLimiter {
  const k = `${name}:${limit}`;
  let l = memoryLimiters.get(k);
  if (!l) {
    l = new MemoryLimiter(limit);
    memoryLimiters.set(k, l);
  }
  return l;
}

function budgetLimiters(cfg: Config, divisor: number): { perClient: MemoryLimiter; overall: MemoryLimiter } {
  const scaled = (n: number) => Math.max(1, Math.floor(n / divisor));
  return {
    perClient: memoryLimiter('client-upstream', scaled(cfg.clientUpstreamPerMinute)),
    overall: memoryLimiter('upstream', scaled(cfg.upstreamLimitPerMinute)),
  };
}

function memoryDenied(cfg: Config, client: string, divisor: number): BudgetResult | null {
  const { perClient, overall } = budgetLimiters(cfg, divisor);
  const c = perClient.peek(client);
  if (!c.ok) return { ok: false, reason: 'client', retryAfterSeconds: c.retryAfterSeconds };
  const g = overall.peek('coingecko');
  if (!g.ok) return { ok: false, reason: 'global_minute', retryAfterSeconds: g.retryAfterSeconds };
  return null;
}

function memoryCharge(cfg: Config, client: string, divisor: number): void {
  const { perClient, overall } = budgetLimiters(cfg, divisor);
  perClient.hit(client);
  overall.hit('coingecko');
}

function withTimeout<T>(promise: Promise<T>, ms: number): Promise<T> {
  let timer: ReturnType<typeof setTimeout> | undefined;
  const timeout = new Promise<never>((_, reject) => {
    timer = setTimeout(() => reject(new Error('timeout')), ms);
  });
  return Promise.race([promise, timeout]).finally(() => clearTimeout(timer));
}

// The Durable Object decides. Memory counters only charge calls that got through, so denied requests
// cannot use up this isolate's allowance. If the object is unreachable the request is still served,
// under a quarter of the memory limits, and the object is not tried again for a few seconds.
async function takeUpstreamBudget(env: Env, cfg: Config, client: string): Promise<BudgetResult> {
  if (!env.BUDGET) {
    const denied = memoryDenied(cfg, client, 1);
    if (denied) return denied;
    memoryCharge(cfg, client, 1);
    return { ok: true, retryAfterSeconds: 0 };
  }

  if (Date.now() >= budgetDownUntil) {
    const denied = memoryDenied(cfg, client, 1);
    if (denied) return denied;
    try {
      const result = await withTimeout(
        env.BUDGET.getByName(env.BUDGET_NAME || 'global').take(client, {
          clientPerMinute: cfg.clientUpstreamPerMinute,
          clientPerDay: cfg.clientUpstreamPerDay,
          globalPerMinute: cfg.upstreamLimitPerMinute,
          globalPerDay: cfg.upstreamLimitPerDay,
        }),
        BUDGET_TIMEOUT_MS,
      );
      if (result.ok) memoryCharge(cfg, client, 1);
      return result;
    } catch {
      budgetDownUntil = Date.now() + BUDGET_RETRY_MS;
      console.error('budget_unavailable');
    }
  }

  const denied = memoryDenied(cfg, client, 1) ?? memoryDenied(cfg, client, DEGRADED_DIVISOR);
  if (denied) return denied;
  memoryCharge(cfg, client, 1);
  memoryCharge(cfg, client, DEGRADED_DIVISOR);
  return { ok: true, retryAfterSeconds: 0 };
}

export function __resetStateForTests(): void {
  memoryCache.clear();
  memoryLimiters.clear();
  inflight.clear();
  budgetDownUntil = 0;
}

function passthrough(
  status: number,
  body: ArrayBuffer,
  contentType: string,
  state: CacheState,
  opts: { maxAge?: number; age?: number; retryAfter?: string | null; layer?: CacheLayer } = {},
): Response {
  const headers = new Headers({
    'content-type': contentType,
    'x-content-type-options': 'nosniff',
    'x-proxy-cache': state,
    'cache-control': status === 200 && opts.maxAge && opts.maxAge > 0 ? `public, max-age=${opts.maxAge}` : 'no-store',
  });
  if (opts.age !== undefined) headers.set('age', String(opts.age));
  if (opts.layer) headers.set('x-proxy-cache-layer', opts.layer);
  if (status === 429 && opts.retryAfter) headers.set('retry-after', opts.retryAfter);
  // 204, 205 and 304 must not carry a body.
  const noBody = status === 204 || status === 205 || status === 304;
  return new Response(noBody ? null : body.slice(0), { status, headers });
}

function fromEntry(entry: CacheEntry, state: 'HIT' | 'STALE', now: number, layer: CacheLayer = 'memory'): Response {
  const ageMs = Math.max(0, now - entry.storedAt);
  const remaining = Math.max(1, Math.ceil((entry.ttlMs - ageMs) / 1000));
  return passthrough(entry.status, entry.body, entry.contentType, state, {
    maxAge: state === 'HIT' ? remaining : 0,
    age: Math.floor(ageMs / 1000),
    layer,
  });
}

function entryFor(result: UpstreamResult, route: RouteDef, now: number): CacheEntry | null {
  let ttlMs: number;
  if (result.status === 200) ttlMs = route.ttl * 1000;
  else if (result.status === 404) ttlMs = NOT_FOUND_TTL_SECONDS * 1000;
  else return null;
  return { status: result.status, body: result.body, contentType: result.contentType, storedAt: now, ttlMs };
}

async function handle(request: Request, env: Env, ctx: ExecutionContext): Promise<Response> {
  const url = new URL(request.url);

  if (request.method === 'HEAD' && isPagePath(url.pathname)) return staticResponse(url.pathname, 'HEAD')!;

  if (request.method !== 'GET') {
    const allow = isPagePath(url.pathname) ? 'GET, HEAD' : 'GET';
    return errorResponse(405, 'method_not_allowed', `Only ${allow} is supported.`, { allow });
  }

  if (url.pathname === '/health') return jsonResponse(200, { ok: true });

  const fixed = staticResponse(url.pathname);
  if (fixed) return fixed;

  if (url.pathname !== '/cg' && !url.pathname.startsWith('/cg/')) {
    return errorResponse(404, 'not_found', 'Unknown path. Use /health or /cg/{coingecko-path}.');
  }

  const loaded = loadConfig(env);
  if (!loaded.ok) {
    console.error(`proxy_misconfigured: ${loaded.reason}`);
    return errorResponse(500, 'proxy_misconfigured', 'The proxy is not configured correctly.');
  }
  const cfg = loaded.config;

  if (cfg.appCheck) {
    const supplied = request.headers.get(APP_HEADER) ?? '';
    if (!cfg.appIds.some((id) => safeEqual(id, supplied))) {
      return errorResponse(403, 'app_not_allowed', `Missing or invalid ${APP_HEADER} header.`);
    }
  }

  const client = clientKey(request);
  const rl = memoryLimiter('client', cfg.clientLimitPerMinute).check(client);
  if (!rl.ok) {
    return errorResponse(429, 'rate_limited', 'Too many requests. Slow down.', { 'retry-after': String(rl.retryAfterSeconds) });
  }

  const rest = url.pathname.slice('/cg'.length);
  if (rest === '' || rest === '/') return errorResponse(404, 'not_found', 'Path is not allowed through this proxy.');
  const parsed = parseCgPath(rest);
  if (!parsed.ok) return errorResponse(400, 'invalid_path', 'The path contains invalid characters or segments.');
  const match = matchRoute(parsed.segments, cfg.allowedNetworks);
  if (!match) return errorResponse(404, 'not_found', 'Path is not allowed through this proxy.');

  if (match.route.minPlan === 'paid' && cfg.plan !== 'pro') {
    return errorResponse(403, 'plan_restricted', 'This endpoint needs a paid CoinGecko plan. Run the proxy with COINGECKO_PLAN=pro and a paid key.');
  }

  const q = sanitizeQuery(url.searchParams, { allowedNetworks: cfg.allowedNetworks, allowedParams: match.queryParams });
  if (!q.ok) return errorResponse(400, 'invalid_query', q.message);

  const path = encodePath(parsed.segments);
  const query = encodeQuery(q.pairs);
  const cacheKey = query ? `${path}?${query}` : path;
  const now = Date.now();

  const l1 = memoryCache.get(cacheKey);
  if (l1.state === 'hit') return fromEntry(l1.entry, 'HIT', now);
  const stale: CacheEntry | null = l1.state === 'stale' ? l1.entry : null;

  const namespace = cfg.cacheApiEnabled ? await cacheNamespace(cfg.apiKey ?? cfg.appIds[0] ?? 'public') : '';
  if (cfg.cacheApiEnabled) {
    const shared = await apiCacheGet(namespace, cacheKey, now);
    if (shared) {
      memoryCache.set(cacheKey, shared);
      return fromEntry(shared, 'HIT', now, 'cache-api');
    }
  }

  const outcome = await coalesce(cacheKey, client, ctx, cfg.timeoutMs + INFLIGHT_GRACE_MS, async (): Promise<Outcome> => {
    const budget = await takeUpstreamBudget(env, cfg, client);
    if (!budget.ok) return { kind: 'denied', reason: budget.reason ?? 'global_minute', retryAfterSeconds: budget.retryAfterSeconds };
    const result = await callUpstream(cfg, path, query);
    if (result.kind === 'response') {
      const entry = entryFor(result, match.route, Date.now());
      if (entry) {
        memoryCache.set(cacheKey, entry);
        if (cfg.cacheApiEnabled) ctx.waitUntil(apiCachePut(namespace, cacheKey, entry));
      }
    }
    return result;
  });

  if (outcome.kind === 'denied') {
    if (stale) return fromEntry(stale, 'STALE', now);
    const what =
      outcome.reason === 'client'
        ? 'You are requesting fresh data too quickly.'
        : outcome.reason === 'client_day'
          ? 'This connection has used its daily allowance of fresh data.'
          : 'The data provider budget is exhausted for the moment.';
    return errorResponse(429, 'rate_limited', `${what} Retry shortly.`, { 'retry-after': String(outcome.retryAfterSeconds) });
  }

  if (outcome.kind === 'failure') {
    if (stale) return fromEntry(stale, 'STALE', now);
    return outcome.reason === 'timeout'
      ? errorResponse(504, 'upstream_timeout', 'The data provider did not answer in time.')
      : errorResponse(502, 'upstream_unavailable', 'The data provider could not be reached.');
  }

  if (stale && (outcome.status >= 500 || outcome.status === 429)) {
    return fromEntry(stale, 'STALE', now);
  }

  const cacheable = outcome.status === 200 || outcome.status === 404;
  return passthrough(outcome.status, outcome.body, outcome.contentType, cacheable ? 'MISS' : 'BYPASS', {
    maxAge: outcome.status === 200 ? match.route.ttl : 0,
    retryAfter: outcome.retryAfter,
  });
}

const sleep = (ms: number) => new Promise<void>((resolve) => setTimeout(resolve, ms));

// Followers poll the leader's finished result from their own timer instead of awaiting its promise: Workers has
// failed or cancelled requests that wait on a promise another request settles. The leader runs under waitUntil,
// a flight older than maxAgeMs is not joined, and a refusal about the leader's own limits is not inherited.
async function coalesce(key: string, client: string, ctx: ExecutionContext, maxAgeMs: number, work: () => Promise<Outcome>): Promise<Outcome> {
  for (let attempt = 0; attempt < FOLLOWER_ATTEMPTS; attempt++) {
    const flight = inflight.get(key);
    if (!flight || Date.now() - flight.startedAt >= maxAgeMs) break;
    while (!flight.done && Date.now() - flight.startedAt < maxAgeMs) await sleep(FOLLOWER_POLL_MS);
    const joined = flight.outcome;
    const theirLimit = joined?.kind === 'denied' && (joined.reason === 'client' || joined.reason === 'client_day');
    if (joined && !(theirLimit && flight.client !== client)) return joined;
  }

  const flight: Flight = { startedAt: Date.now(), client, done: false, outcome: null };
  inflight.set(key, flight);
  const run = work()
    .then((outcome) => (flight.outcome = outcome))
    .finally(() => {
      flight.done = true;
      if (inflight.get(key) === flight) inflight.delete(key);
    });
  ctx.waitUntil(run.catch(() => undefined));
  return run;
}

export default {
  async fetch(request: Request, env: Env, ctx: ExecutionContext): Promise<Response> {
    try {
      return await handle(request, env, ctx);
    } catch {
      console.error('proxy_internal_error');
      return errorResponse(502, 'upstream_unavailable', 'Unexpected proxy error.');
    }
  },
} satisfies ExportedHandler<Env>;
