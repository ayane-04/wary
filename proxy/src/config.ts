import type { Env, Plan } from './types';

export const PRO_BASE_URL = 'https://pro-api.coingecko.com/api/v3';
export const PUBLIC_BASE_URL = 'https://api.coingecko.com/api/v3';
export const PRO_KEY_HEADER = 'x-cg-pro-api-key';
export const DEMO_KEY_HEADER = 'x-cg-demo-api-key';
export const APP_HEADER = 'x-longtail-app';

export interface Config {
  plan: Plan;
  baseUrl: string;
  keyHeader: string | null;
  apiKey: string | null;
  appCheck: boolean;
  appIds: string[];
  allowedNetworks: Set<string>;
  clientLimitPerMinute: number;
  clientUpstreamPerMinute: number;
  clientUpstreamPerDay: number;
  upstreamLimitPerMinute: number;
  upstreamLimitPerDay: number;
  timeoutMs: number;
  cacheApiEnabled: boolean;
}

export type ConfigResult = { ok: true; config: Config } | { ok: false; reason: string };

function intVar(raw: string | undefined, def: number, min: number, max: number): number {
  if (raw === undefined || raw.trim() === '') return def;
  const n = Number.parseInt(raw, 10);
  if (!Number.isFinite(n)) return def;
  return Math.min(max, Math.max(min, n));
}

function list(raw: string | undefined): string[] {
  return (raw ?? '')
    .split(',')
    .map((s) => s.trim())
    .filter((s) => s.length > 0);
}

export function loadConfig(env: Env): ConfigResult {
  const apiKey = (env.COINGECKO_API_KEY ?? '').trim();
  const planRaw = (env.COINGECKO_PLAN ?? (apiKey ? 'demo' : 'public')).trim().toLowerCase();
  if (planRaw !== 'pro' && planRaw !== 'demo' && planRaw !== 'public') {
    return { ok: false, reason: 'COINGECKO_PLAN must be one of: pro, demo, public' };
  }
  const plan = planRaw as Plan;
  if (plan !== 'public' && apiKey === '') {
    return { ok: false, reason: `COINGECKO_API_KEY is required when COINGECKO_PLAN=${plan}` };
  }
  const appIds = list(env.APP_CLIENT_IDS);
  const appCheck = (env.APP_CHECK ?? 'on').trim().toLowerCase() !== 'off';
  // Without ids the relay would be open, so refuse to run instead.
  if (appCheck && appIds.length === 0) {
    return { ok: false, reason: 'APP_CLIENT_IDS is required (set APP_CHECK=off only for local experiments)' };
  }
  const networks = list(env.ALLOWED_NETWORKS).map((s) => s.toLowerCase());
  return {
    ok: true,
    config: {
      plan,
      baseUrl: plan === 'pro' ? PRO_BASE_URL : PUBLIC_BASE_URL,
      keyHeader: plan === 'pro' ? PRO_KEY_HEADER : plan === 'demo' ? DEMO_KEY_HEADER : null,
      apiKey: plan === 'public' ? null : apiKey,
      appCheck,
      appIds,
      allowedNetworks: new Set(networks.length > 0 ? networks : ['solana']),
      clientLimitPerMinute: intVar(env.RATE_LIMIT_PER_MINUTE, 120, 1, 100_000),
      clientUpstreamPerMinute: intVar(env.CLIENT_UPSTREAM_PER_MINUTE, 60, 1, 100_000),
      clientUpstreamPerDay: intVar(env.CLIENT_UPSTREAM_PER_DAY, 3_000, 1, 10_000_000),
      upstreamLimitPerMinute: intVar(env.UPSTREAM_MAX_PER_MINUTE, 400, 1, 100_000),
      upstreamLimitPerDay: intVar(env.UPSTREAM_MAX_PER_DAY, 40_000, 1, 10_000_000),
      timeoutMs: intVar(env.UPSTREAM_TIMEOUT_MS, 10_000, 500, 30_000),
      cacheApiEnabled: (env.CACHE_API ?? 'on').trim().toLowerCase() !== 'off',
    },
  };
}
