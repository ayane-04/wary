export interface LimitResult {
  ok: boolean;
  retryAfterSeconds: number;
}

const WINDOW_MS = 60_000;
const MAX_TRACKED_KEYS = 5_000;

// Isolates do not share memory, so this only limits what one isolate sees.
// Strict limits for CoinGecko-bound calls live in budget.ts.
export class MemoryLimiter {
  private readonly windows = new Map<string, { start: number; count: number }>();

  constructor(
    private readonly limit: number,
    private readonly windowMs: number = WINDOW_MS,
    private readonly now: () => number = () => Date.now(),
  ) {}

  peek(key: string): LimitResult {
    const t = this.now();
    const w = this.windows.get(key);
    if (!w || t - w.start >= this.windowMs || w.count < this.limit) return { ok: true, retryAfterSeconds: 0 };
    return { ok: false, retryAfterSeconds: Math.max(1, Math.ceil((w.start + this.windowMs - t) / 1000)) };
  }

  hit(key: string): void {
    const t = this.now();
    let w = this.windows.get(key);
    if (!w || t - w.start >= this.windowMs) {
      w = { start: t, count: 0 };
      this.windows.set(key, w);
      if (this.windows.size > MAX_TRACKED_KEYS) this.sweep(t);
    }
    w.count += 1;
  }

  check(key: string): LimitResult {
    const result = this.peek(key);
    if (result.ok) this.hit(key);
    return result;
  }

  private sweep(t: number): void {
    for (const [k, w] of this.windows) {
      if (t - w.start >= this.windowMs) this.windows.delete(k);
    }
    if (this.windows.size > MAX_TRACKED_KEYS) {
      let drop = Math.floor(this.windows.size / 2);
      for (const k of this.windows.keys()) {
        if (drop-- <= 0) break;
        this.windows.delete(k);
      }
    }
  }
}

// A device can rotate through its whole IPv6 /64 and a home connection often holds a /56, so IPv6 clients are keyed by the /56.
export function clientKey(request: Request): string {
  const raw = (request.headers.get('cf-connecting-ip') ?? '').trim();
  if (raw === '') return 'unknown';
  if (raw.includes(':')) {
    const groups = expandIPv6(raw);
    if (!groups) return raw;
    const fourth = (Number.parseInt(groups[3]!, 16) & 0xff00).toString(16);
    return `${groups.slice(0, 3).join(':')}:${fourth}::/56`;
  }
  return raw;
}

function expandIPv6(addr: string): string[] | null {
  const a = addr.toLowerCase().split('%')[0]!;
  if (!/^[0-9a-f:.]+$/.test(a)) return null;
  const halves = a.split('::');
  if (halves.length > 2) return null;
  const head = halves[0] ? halves[0].split(':') : [];
  const tail = halves.length === 2 && halves[1] ? halves[1].split(':') : [];
  if (tail.some((g) => g.includes('.')) || head.some((g) => g.includes('.'))) return null;
  const missing = 8 - head.length - tail.length;
  if (halves.length === 1 ? head.length !== 8 : missing < 0) return null;
  const full = halves.length === 1 ? head : [...head, ...Array<string>(missing).fill('0'), ...tail];
  return full.map((g) => g.replace(/^0+(?=.)/, ''));
}
