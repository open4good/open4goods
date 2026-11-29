import { defineVitestConfig } from '@nuxt/test-utils/config'
import { configDefaults } from 'vitest/config'

export default defineVitestConfig({
  test: {
    environment: 'nuxt',
    testTimeout: 60000,
    hookTimeout: 60000,
    exclude: [
      ...configDefaults.exclude,
      'tests/visual/**',
      // Playwright tests of the CI browser check (playwright.ci.config.ts)
      'tests/ci/**/*.spec.ts',
    ],
    setupFiles: ['./vitest-setup.ts'],
  },
  resolve: {
    alias: {
      '@plausible-analytics/tracker':
        '@plausible-analytics/tracker/plausible.js',
    },
  },
  server: {
    watch: {
      ignored: [
        '**/node_modules/**',
        '**/.git/**',
        '**/.nuxt/**',
        '**/.output/**',
      ],
    },
  },
})
