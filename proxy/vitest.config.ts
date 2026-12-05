import { cloudflareTest } from '@cloudflare/vitest-plugin';
import { defineConfig } from 'vitest/config';

// No wrangler config on purpose: that would load .dev.vars, and with it the real key.
export default defineConfig({
  plugins: [
    cloudflareTest({
      main: './src/index.ts',
      miniflare: {
        compatibilityDate: '2026-12-01',
        durableObjects: { BUDGET: { className: 'Budget', useSQLite: true } },
      },
    }),
  ],
  test: {
    include: ['test/**/*.spec.ts'],
  },
});
