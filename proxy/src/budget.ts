import { DurableObject } from 'cloudflare:workers';

export interface BudgetLimits {
  clientPerMinute: number;
  clientPerDay: number;
  globalPerMinute: number;
  globalPerDay: number;
}

export interface BudgetResult {
  ok: boolean;
  reason?: 'client' | 'client_day' | 'global_minute' | 'global_day';
  retryAfterSeconds: number;
}

const MINUTE_MS = 60_000;
const MAX_CLIENTS = 5_000;
const GLOBAL = '*';

interface Window {
  start: number;
  count: number;
}

// One named instance holds the counters for every isolate. Cloudflare's Rate Limiting binding was not
// usable here: 200 calls spread over 20 requests against a limit of 100 a minute were all allowed.
// The minute windows stay in memory (losing them on eviction only loosens the limit); day counts are stored,
// so a client that spaces its calls out cannot reset its allowance by letting the object go idle.
export class Budget extends DurableObject {
  private readonly clients = new Map<string, Window>();
  private minute: Window = { start: 0, count: 0 };
  private today = '';

  constructor(ctx: DurableObjectState, env: unknown) {
    super(ctx, env as never);
    ctx.storage.sql.exec(
      'CREATE TABLE IF NOT EXISTS day_counts (day TEXT NOT NULL, client TEXT NOT NULL, n INTEGER NOT NULL, PRIMARY KEY (day, client)) WITHOUT ROWID',
    );
  }

  async take(client: string, limits: BudgetLimits): Promise<BudgetResult> {
    const now = Date.now();
    const day = new Date(now).toISOString().slice(0, 10);
    if (this.today !== day) {
      this.ctx.storage.sql.exec('DELETE FROM day_counts WHERE day <> ?', day);
      this.today = day;
    }

    if (now - this.minute.start >= MINUTE_MS) this.minute = { start: now, count: 0 };

    let c = this.clients.get(client);
    if (!c || now - c.start >= MINUTE_MS) {
      c = { start: now, count: 0 };
      this.clients.set(client, c);
      if (this.clients.size > MAX_CLIENTS) this.prune(now);
    }

    if (c.count >= limits.clientPerMinute) {
      return { ok: false, reason: 'client', retryAfterSeconds: secondsLeft(c.start, now) };
    }
    if (this.count(day, client) >= limits.clientPerDay) {
      return { ok: false, reason: 'client_day', retryAfterSeconds: secondsUntilMidnight(now) };
    }
    if (this.minute.count >= limits.globalPerMinute) {
      return { ok: false, reason: 'global_minute', retryAfterSeconds: secondsLeft(this.minute.start, now) };
    }
    if (this.count(day, GLOBAL) >= limits.globalPerDay) {
      return { ok: false, reason: 'global_day', retryAfterSeconds: secondsUntilMidnight(now) };
    }

    this.ctx.storage.transactionSync(() => {
      this.bump(day, client);
      this.bump(day, GLOBAL);
    });
    c.count += 1;
    this.minute.count += 1;
    return { ok: true, retryAfterSeconds: 0 };
  }

  private count(day: string, client: string): number {
    const rows = this.ctx.storage.sql.exec<{ n: number }>('SELECT n FROM day_counts WHERE day = ? AND client = ?', day, client).toArray();
    return rows[0]?.n ?? 0;
  }

  private bump(day: string, client: string): void {
    this.ctx.storage.sql.exec(
      'INSERT INTO day_counts (day, client, n) VALUES (?, ?, 1) ON CONFLICT (day, client) DO UPDATE SET n = n + 1',
      day,
      client,
    );
  }

  private prune(now: number): void {
    for (const [k, w] of this.clients) {
      if (now - w.start >= MINUTE_MS) this.clients.delete(k);
    }
    if (this.clients.size > MAX_CLIENTS) {
      let drop = Math.floor(this.clients.size / 2);
      for (const k of this.clients.keys()) {
        if (drop-- <= 0) break;
        this.clients.delete(k);
      }
    }
  }
}

function secondsLeft(start: number, now: number): number {
  return Math.max(1, Math.ceil((start + MINUTE_MS - now) / 1000));
}

function secondsUntilMidnight(now: number): number {
  const d = new Date(now);
  const midnight = Date.UTC(d.getUTCFullYear(), d.getUTCMonth(), d.getUTCDate() + 1);
  return Math.max(1, Math.ceil((midnight - now) / 1000));
}
