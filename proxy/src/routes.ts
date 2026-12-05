import { ROUTE_PARAMS } from './params';

export type MinPlan = 'any' | 'paid';

export interface RouteDef {
  pattern: string;
  ttl: number;
  minPlan: MinPlan;
  maxAddresses?: number;
}

const P: MinPlan = 'paid';
const D: MinPlan = 'any';

// TTLs follow the "Cache / Update Frequency" on each endpoint page of docs.coingecko.com (paid column),
// except token and pool info, which only change when socials or authorities change.
// /key, /coins/list, WebSockets and webhooks are deliberately absent.
export const ROUTE_DEFS: readonly RouteDef[] = [
  { pattern: '/ping', ttl: 30, minPlan: D },
  { pattern: '/simple/price', ttl: 30, minPlan: D },
  { pattern: '/simple/token_price/:platform', ttl: 30, minPlan: D },
  { pattern: '/search', ttl: 600, minPlan: D },
  { pattern: '/search/trending', ttl: 600, minPlan: D },
  { pattern: '/coins/markets', ttl: 60, minPlan: D },
  { pattern: '/coins/categories/list', ttl: 3600, minPlan: D },
  { pattern: '/coins/categories', ttl: 300, minPlan: D },
  { pattern: '/coins/:coin', ttl: 60, minPlan: D },
  { pattern: '/coins/:coin/market_chart', ttl: 60, minPlan: D },
  { pattern: '/coins/:coin/ohlc', ttl: 900, minPlan: D },
  { pattern: '/coins/:platform/contract/:address', ttl: 60, minPlan: D },
  { pattern: '/coins/:platform/contract/:address/market_chart', ttl: 60, minPlan: D },
  { pattern: '/rwas/list', ttl: 1800, minPlan: D },
  { pattern: '/rwas/markets', ttl: 60, minPlan: D },
  { pattern: '/rwas/issuers/list', ttl: 1800, minPlan: D },
  { pattern: '/rwas/issuers/:issuer', ttl: 300, minPlan: D },
  { pattern: '/rwas/:rwa', ttl: 60, minPlan: D },
  { pattern: '/rwas/:rwa/tickers', ttl: 120, minPlan: P },
  { pattern: '/rwas/:rwa/market_chart', ttl: 120, minPlan: P },
  { pattern: '/onchain/search/pools', ttl: 30, minPlan: D },
  { pattern: '/onchain/simple/networks/:network/token_price/:addresses', ttl: 15, minPlan: D, maxAddresses: 100 },
  { pattern: '/onchain/tokens/info_recently_updated', ttl: 120, minPlan: D },
  { pattern: '/onchain/pools/megafilter', ttl: 60, minPlan: P },
  { pattern: '/onchain/networks/:network/pools', ttl: 60, minPlan: D },
  { pattern: '/onchain/networks/:network/new_pools', ttl: 60, minPlan: D },
  { pattern: '/onchain/networks/:network/trending_pools', ttl: 60, minPlan: D },
  { pattern: '/onchain/networks/:network/pools/multi/:addresses', ttl: 30, minPlan: D, maxAddresses: 50 },
  { pattern: '/onchain/networks/:network/pools/:address', ttl: 30, minPlan: D },
  { pattern: '/onchain/networks/:network/pools/:address/info', ttl: 900, minPlan: D },
  { pattern: '/onchain/networks/:network/pools/:address/ohlcv/:timeframe', ttl: 20, minPlan: D },
  { pattern: '/onchain/networks/:network/pools/:address/trades', ttl: 10, minPlan: D },
  { pattern: '/onchain/networks/:network/pools/:address/trades/range', ttl: 60, minPlan: P },
  { pattern: '/onchain/networks/:network/pools/:address/liquidity_events', ttl: 30, minPlan: P },
  { pattern: '/onchain/networks/:network/tokens/multi/:addresses', ttl: 20, minPlan: D, maxAddresses: 50 },
  { pattern: '/onchain/networks/:network/tokens/:address', ttl: 20, minPlan: D },
  { pattern: '/onchain/networks/:network/tokens/:address/info', ttl: 900, minPlan: D },
  { pattern: '/onchain/networks/:network/tokens/:address/pools', ttl: 60, minPlan: D },
  { pattern: '/onchain/networks/:network/tokens/:address/ohlcv/:timeframe', ttl: 20, minPlan: P },
  { pattern: '/onchain/networks/:network/tokens/:address/trades', ttl: 10, minPlan: P },
  { pattern: '/onchain/networks/:network/tokens/:address/trades/range', ttl: 60, minPlan: P },
  { pattern: '/onchain/networks/:network/tokens/:address/top_holders', ttl: 300, minPlan: P },
  { pattern: '/onchain/networks/:network/tokens/:address/holders_chart', ttl: 900, minPlan: P },
  { pattern: '/onchain/networks/:network/tokens/:address/top_traders', ttl: 300, minPlan: P },
  { pattern: '/onchain/wallets/:wallet/balances', ttl: 20, minPlan: P },
  { pattern: '/onchain/wallets/:wallet/pnl', ttl: 120, minPlan: P },
  { pattern: '/onchain/networks/:network/wallets/:wallet/transfers', ttl: 30, minPlan: P },
  { pattern: '/onchain/networks/:network/wallets/:wallet/trades', ttl: 30, minPlan: P },
];

export const NOT_FOUND_TTL_SECONDS = 10;

type Seg = { kind: 'lit'; value: string } | { kind: 'param'; name: string };

const COMPILED = ROUTE_DEFS.map((def) => ({
  def,
  queryParams: new Set(ROUTE_PARAMS[def.pattern] ?? []),
  segs: def.pattern
    .split('/')
    .filter((s) => s.length > 0)
    .map<Seg>((s) => (s.startsWith(':') ? { kind: 'param', name: s.slice(1) } : { kind: 'lit', value: s })),
}));

const COIN_ID_RE = /^[a-z0-9][a-z0-9._-]{0,99}$/;
const ADDRESS_RE = /^[A-Za-z0-9]{20,100}$/;
const NETWORK_RE = /^[a-z0-9_-]{1,40}$/;
const TIMEFRAMES = new Set(['day', 'hour', 'minute', 'second']);
const DEFAULT_MAX_ADDRESSES = 100;

// Other endpoints that share a prefix with an id route, so they must never match as an id.
// Only the part before the first dot is compared, so "list.json" is no way around it.
const RESERVED_COIN_IDS = new Set(['list', 'markets', 'categories', 'top_gainers_losers', 'megafilter']);
const RESERVED_RWA_IDS = new Set(['list', 'markets', 'issuers']);
const RESERVED_ISSUER_IDS = new Set(['list']);

const isId = (value: string, reserved: Set<string>): boolean => COIN_ID_RE.test(value) && !reserved.has(value.split('.')[0]!);

function validParam(name: string, value: string, allowedNetworks: Set<string>, maxAddresses: number): boolean {
  switch (name) {
    case 'network':
    case 'platform':
      return NETWORK_RE.test(value) && allowedNetworks.has(value);
    case 'coin':
      return isId(value, RESERVED_COIN_IDS);
    case 'rwa':
      return isId(value, RESERVED_RWA_IDS);
    case 'issuer':
      return isId(value, RESERVED_ISSUER_IDS);
    case 'address':
    case 'wallet':
      return ADDRESS_RE.test(value);
    case 'addresses': {
      const items = value.split(',');
      return items.length <= maxAddresses && items.every((a) => ADDRESS_RE.test(a));
    }
    case 'timeframe':
      return TIMEFRAMES.has(value);
    default:
      return false;
  }
}

export interface RouteMatch {
  route: RouteDef;
  params: Record<string, string>;
  queryParams: ReadonlySet<string>;
}

export function matchRoute(segments: string[], allowedNetworks: Set<string>): RouteMatch | null {
  for (const c of COMPILED) {
    if (c.segs.length !== segments.length) continue;
    const maxAddresses = c.def.maxAddresses ?? DEFAULT_MAX_ADDRESSES;
    const params: Record<string, string> = {};
    let ok = true;
    for (let i = 0; i < c.segs.length; i++) {
      const seg = c.segs[i]!;
      const value = segments[i]!;
      if (seg.kind === 'lit') {
        if (seg.value !== value) {
          ok = false;
          break;
        }
      } else if (validParam(seg.name, value, allowedNetworks, maxAddresses)) {
        params[seg.name] = value;
      } else {
        ok = false;
        break;
      }
    }
    if (ok) return { route: c.def, params, queryParams: c.queryParams };
  }
  return null;
}

// 100 base58 addresses of 44 characters plus commas make 4,499 characters.
const SEGMENT_RE = /^[A-Za-z0-9._,-]{1,5000}$/;
const MAX_PATH_LENGTH = 8192;

export type PathParse = { ok: true; segments: string[] } | { ok: false; reason: 'invalid_path' };

export function parseCgPath(rest: string): PathParse {
  if (rest.length === 0 || rest.length > MAX_PATH_LENGTH || !rest.startsWith('/') || rest.endsWith('/')) {
    return { ok: false, reason: 'invalid_path' };
  }
  const segments: string[] = [];
  for (const raw of rest.slice(1).split('/')) {
    let decoded: string;
    try {
      decoded = decodeURIComponent(raw);
    } catch {
      return { ok: false, reason: 'invalid_path' };
    }
    if (decoded === '.' || decoded === '..' || !SEGMENT_RE.test(decoded)) {
      return { ok: false, reason: 'invalid_path' };
    }
    segments.push(decoded);
  }
  return { ok: true, segments };
}
