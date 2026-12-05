import { env as workerdEnv } from 'cloudflare:workers';
import { runInDurableObject } from 'cloudflare:test';
import { afterEach, describe, expect, it, vi } from 'vitest';
import type { BudgetLimits } from '../src/budget';
import type { BudgetBinding } from '../src/types';

const realBudget = (workerdEnv as unknown as { BUDGET: BudgetBinding }).BUDGET;
const LIMITS: BudgetLimits = { clientPerMinute: 100, clientPerDay: 2, globalPerMinute: 100, globalPerDay: 100 };

afterEach(() => vi.useRealTimers());

function freshObject() {
  const stub = realBudget.getByName(`test-${crypto.randomUUID()}`);
  return { stub, raw: stub as unknown as DurableObjectStub };
}

describe('Budget day counts in storage', () => {
  it('drops the rows of earlier days, so yesterday does not count against today', async () => {
    const { stub, raw } = freshObject();
    await runInDurableObject(raw, async (_instance, state) => {
      state.storage.sql.exec("INSERT INTO day_counts (day, client, n) VALUES ('2026-01-01', '*', 99999), ('2026-01-01', 'a', 99999)");
    });

    expect((await stub.take('a', LIMITS)).ok).toBe(true);

    const today = new Date().toISOString().slice(0, 10);
    const rows = await runInDurableObject(raw, async (_instance, state) =>
      state.storage.sql.exec<{ day: string; client: string; n: number }>('SELECT day, client, n FROM day_counts ORDER BY client').toArray(),
    );
    expect(rows).toEqual([
      { day: today, client: '*', n: 1 },
      { day: today, client: 'a', n: 1 },
    ]);
  });

  it('keeps one row per client and one for the total, however many calls are made', async () => {
    const { stub, raw } = freshObject();
    const limits = { ...LIMITS, clientPerDay: 50 };
    for (let i = 0; i < 5; i++) await stub.take('a', limits);
    await stub.take('b', limits);
    const rows = await runInDurableObject(raw, async (_instance, state) =>
      state.storage.sql.exec<{ client: string; n: number }>('SELECT client, n FROM day_counts ORDER BY client').toArray(),
    );
    expect(rows).toEqual([
      { client: '*', n: 6 },
      { client: 'a', n: 5 },
      { client: 'b', n: 1 },
    ]);
  });

  it('does not store refused calls', async () => {
    const { stub, raw } = freshObject();
    for (let i = 0; i < 6; i++) await stub.take('a', LIMITS);
    const rows = await runInDurableObject(raw, async (_instance, state) =>
      state.storage.sql.exec<{ client: string; n: number }>('SELECT client, n FROM day_counts ORDER BY client').toArray(),
    );
    expect(rows).toEqual([
      { client: '*', n: 2 },
      { client: 'a', n: 2 },
    ]);
  });
});

describe('Budget across the UTC day boundary', () => {
  it('tells a refused client to wait until midnight UTC', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-05T23:59:30Z'));
    const { stub } = freshObject();
    const limits = { ...LIMITS, clientPerDay: 1 };
    expect((await stub.take('a', limits)).ok).toBe(true);
    expect(await stub.take('a', limits)).toEqual({ ok: false, reason: 'client_day', retryAfterSeconds: 30 });
  });

  it('starts a new count on the next day and forgets the old one', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-12-05T23:59:59Z'));
    const { stub, raw } = freshObject();
    const limits = { ...LIMITS, clientPerDay: 1, globalPerDay: 1 };
    expect((await stub.take('a', limits)).ok).toBe(true);
    expect((await stub.take('a', limits)).ok).toBe(false);

    vi.setSystemTime(new Date('2026-12-06T00:00:01Z'));
    expect((await stub.take('a', limits)).ok).toBe(true);
    const rows = await runInDurableObject(raw, async (_instance, state) =>
      state.storage.sql.exec<{ day: string; client: string; n: number }>('SELECT day, client, n FROM day_counts ORDER BY client').toArray(),
    );
    expect(rows).toEqual([
      { day: '2026-12-06', client: '*', n: 1 },
      { day: '2026-12-06', client: 'a', n: 1 },
    ]);
  });
});
