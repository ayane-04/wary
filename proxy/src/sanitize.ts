export const MAX_QUERY_VALUE_LENGTH = 8192;
export const MAX_SEARCH_TEXT_LENGTH = 100;
export const MAX_QUERY_TOTAL_LENGTH = 12288;

const NAME_RE = /^[a-z][a-z0-9_]{0,47}$/;
const CONTROL_CHARS_RE = /[\u0000-\u001f\u007f]/;
const CREDENTIAL_NAMES = new Set(['api_key', 'apikey', 'key', 'access_token']);

export interface QueryRules {
  allowedNetworks: ReadonlySet<string>;
  allowedParams: ReadonlySet<string>;
}

export type QueryResult = { ok: true; pairs: Array<[string, string]> } | { ok: false; message: string };

const fail = (message: string): QueryResult => ({ ok: false, message });

// Left alone, an omitted network means "every network" on CoinGecko's side.
function networkValue(name: 'network' | 'networks', raw: string, allowed: ReadonlySet<string>): string | null {
  const items = [...new Set(raw.split(',').map((s) => s.trim().toLowerCase()))].sort();
  if (items.some((n) => n === '' || !allowed.has(n))) return null;
  if (name === 'network' && items.length !== 1) return null;
  return items.join(',');
}

export function sanitizeQuery(search: URLSearchParams, rules: QueryRules): QueryResult {
  const values = new Map<string, string>();
  let total = 0;

  for (const [name, raw] of search.entries()) {
    if (!NAME_RE.test(name)) return fail('invalid query parameter name');
    if (name.startsWith('x_cg_') || CREDENTIAL_NAMES.has(name)) return fail('credential-like query parameters are not accepted');
    if (!rules.allowedParams.has(name)) return fail(`query parameter "${name}" is not supported on this endpoint`);
    if (values.has(name)) return fail(`query parameter "${name}" given more than once`);

    const maxLen = name === 'query' ? MAX_SEARCH_TEXT_LENGTH : MAX_QUERY_VALUE_LENGTH;
    if (raw.length > maxLen) return fail(`query parameter "${name}" is too long`);
    if (CONTROL_CHARS_RE.test(raw)) return fail(`query parameter "${name}" contains control characters`);

    let value = raw;
    if (name === 'network' || name === 'networks') {
      const normalised = networkValue(name, raw, rules.allowedNetworks);
      if (normalised === null) {
        const list = [...rules.allowedNetworks].join(', ');
        return fail(name === 'network' ? `query parameter "network" must be one of: ${list}` : `query parameter "networks" must list only: ${list}`);
      }
      value = normalised;
    }

    total += name.length + value.length + 2;
    if (total > MAX_QUERY_TOTAL_LENGTH) return fail('query string is too long');
    values.set(name, value);
  }

  const networks = [...rules.allowedNetworks].sort();
  if (rules.allowedParams.has('networks') && !values.has('networks')) values.set('networks', networks.join(','));
  if (rules.allowedParams.has('network') && !values.has('network')) {
    if (networks.length !== 1) return fail('query parameter "network" is required');
    values.set('network', networks[0]!);
  }

  const pairs = [...values].sort((a, b) => (a[0] < b[0] ? -1 : a[0] > b[0] ? 1 : 0));
  return { ok: true, pairs };
}

// CoinGecko's docs show raw commas and colons in id lists and timestamps.
function enc(s: string): string {
  return encodeURIComponent(s).replace(/%2C/gi, ',').replace(/%3A/gi, ':');
}

export function encodeQuery(pairs: Array<[string, string]>): string {
  return pairs.map(([k, v]) => `${enc(k)}=${enc(v)}`).join('&');
}

export function encodePath(segments: string[]): string {
  return '/' + segments.map(enc).join('/');
}
