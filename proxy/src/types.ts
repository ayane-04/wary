import type { BudgetLimits, BudgetResult } from './budget';

export interface BudgetStub {
  take(client: string, limits: BudgetLimits): Promise<BudgetResult>;
}

export interface BudgetBinding {
  getByName(name: string): BudgetStub;
}

export interface Env {
  COINGECKO_API_KEY?: string;
  COINGECKO_PLAN?: string;
  APP_CLIENT_IDS?: string;
  APP_CHECK?: string;
  ALLOWED_NETWORKS?: string;
  RATE_LIMIT_PER_MINUTE?: string;
  CLIENT_UPSTREAM_PER_MINUTE?: string;
  CLIENT_UPSTREAM_PER_DAY?: string;
  UPSTREAM_MAX_PER_MINUTE?: string;
  UPSTREAM_MAX_PER_DAY?: string;
  UPSTREAM_TIMEOUT_MS?: string;
  CACHE_API?: string;
  BUDGET?: BudgetBinding;
  BUDGET_NAME?: string;
}

export type Plan = 'pro' | 'demo' | 'public';
