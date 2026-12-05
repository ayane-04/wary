import { createExecutionContext, waitOnExecutionContext } from 'cloudflare:test';
import { vi } from 'vitest';
import worker, { __resetStateForTests, type Env } from '../src/index';

export const TEST_KEY = 'CG-test-key-0123456789abcdef';
export const APP_ID = 'test-app-id-1';
export const SOL = 'So11111111111111111111111111111111111111112';
export const SKR = 'SKRbvo6Gf7GondiT3BbTfuRDPqLWei4j2Qy2NPGZhW3';
export const USDC = 'EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v';

export function makeEnv(over: Partial<Env> = {}): Env {
  return {
    COINGECKO_API_KEY: TEST_KEY,
    COINGECKO_PLAN: 'pro',
    APP_CLIENT_IDS: APP_ID,
    CACHE_API: 'off',
    ...over,
  };
}

export interface CallInit {
  env?: Env;
  headers?: Record<string, string | null>;
  method?: string;
  app?: boolean;
  ip?: string;
}

export async function call(path: string, init: CallInit = {}): Promise<Response> {
  const env = init.env ?? makeEnv();
  const headers = new Headers({ 'cf-connecting-ip': init.ip ?? '203.0.113.7' });
  if (init.app !== false) headers.set('x-longtail-app', APP_ID);
  for (const [k, v] of Object.entries(init.headers ?? {})) {
    if (v === null) headers.delete(k);
    else headers.set(k, v);
  }
  const req = new Request(`https://proxy.test${path}`, { method: init.method ?? 'GET', headers });
  const ctx = createExecutionContext();
  const res = await worker.fetch!(req, env, ctx);
  await waitOnExecutionContext(ctx);
  return res;
}

export interface UpstreamCall {
  url: string;
  headers: Headers;
  signal: AbortSignal | null | undefined;
}

export type UpstreamHandler = (call: UpstreamCall) => Response | Promise<Response>;

export function json(body: unknown, status = 200, headers: Record<string, string> = {}): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'content-type': 'application/json; charset=utf-8', ...headers } });
}

export function mockUpstream(handler: UpstreamHandler = () => json({ ok: true })) {
  const calls: UpstreamCall[] = [];
  const spy = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = typeof input === 'string' ? input : input instanceof URL ? input.href : (input as Request).url;
    const c: UpstreamCall = { url, headers: new Headers(init?.headers), signal: init?.signal };
    calls.push(c);
    return handler(c);
  });
  return { calls, spy };
}

export function resetAll(): void {
  __resetStateForTests();
  vi.restoreAllMocks();
  vi.useRealTimers();
}

export function samplePath(pattern: string): string {
  const samples: Record<string, string> = {
    network: 'solana',
    platform: 'solana',
    coin: 'seeker',
    rwa: 'tesla',
    issuer: 'xstocks-ecosystem',
    address: SKR,
    wallet: SKR,
    addresses: `${SKR},${SOL}`,
    timeframe: 'hour',
  };
  return pattern.replace(/:([a-z]+)/g, (_, name: string) => {
    const v = samples[name];
    if (v === undefined) throw new Error(`no sample for :${name}`);
    return v;
  });
}
