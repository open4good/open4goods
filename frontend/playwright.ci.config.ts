import { defineConfig, devices } from '@playwright/test'

// Browser checks run in CI on the production build (GOU-3078): `pnpm build`, then
// `pnpm test:ci:browser`. front-api is replaced by tests/ci/stub-front-api.mjs, which serves the
// recorded fixtures of tests/ci/fixtures/. In tests/ci, `*.spec.ts` are Playwright tests and
// `*.test.ts` are Vitest tests.
const STUB_PORT = Number(process.env.STUB_FRONT_API_PORT ?? 4107)
const APP_PORT = Number(process.env.CI_APP_PORT ?? 4108)
const APP_URL = `http://127.0.0.1:${APP_PORT}`
// Same build with the blog MDC chain on (GOU-3260), read by tests/ci/blog-mdc-render.spec.ts.
const MDC_APP_PORT = Number(process.env.CI_APP_MDC_PORT ?? 4109)
// Same build with the DA v1 themes off (GOU-4203): the default server renders the v1, this one the
// fallback that NUXT_PUBLIC_DESIGN_V1_ENABLED=false brings back, read by the flag off tests.
const DESIGN_V1_OFF_APP_PORT = Number(
  process.env.CI_APP_DESIGN_V1_OFF_PORT ?? 4106
)

export default defineConfig({
  testDir: 'tests/ci',
  testMatch: '**/*.spec.ts',
  timeout: 30000,
  retries: 0,
  workers: 1,
  forbidOnly: !!process.env.CI,
  outputDir: 'test-results/ci',
  use: {
    baseURL: APP_URL,
    headless: true,
    trace: 'retain-on-failure',
  },
  webServer: [
    {
      command: `node tests/ci/stub-front-api.mjs ${STUB_PORT}`,
      url: `http://127.0.0.1:${STUB_PORT}/category`,
      reuseExistingServer: false,
      stdout: 'pipe',
      timeout: 30000,
    },
    {
      // The server log goes to the artifact: unstubbed routes (product grids) log long stacks.
      command:
        'mkdir -p test-results && node .output/server/index.mjs > test-results/ci-app-server.log 2>&1',
      url: `${APP_URL}/robots.txt`,
      reuseExistingServer: false,
      timeout: 60000,
      env: {
        HOST: '127.0.0.1',
        PORT: String(APP_PORT),
        NODE_ENV: 'production',
        // Two workers, as the cluster preset forks one per CPU without it.
        NITRO_CLUSTER_WORKERS: '2',
        // runtimeConfig.apiUrl is read from API_URL at build time; NUXT_API_URL overrides it at run time.
        NUXT_API_URL: `http://127.0.0.1:${STUB_PORT}`,
        // As on beta: the unpublished hub of `/televiseurs` renders with its preview notice (GOU-4086).
        NUXT_CATEGORY_HUBS_PREVIEW: 'true',
      },
    },
    {
      command:
        'mkdir -p test-results && node .output/server/index.mjs > test-results/ci-app-mdc-server.log 2>&1',
      url: `http://127.0.0.1:${MDC_APP_PORT}/robots.txt`,
      reuseExistingServer: false,
      timeout: 60000,
      env: {
        HOST: '127.0.0.1',
        PORT: String(MDC_APP_PORT),
        NODE_ENV: 'production',
        NITRO_CLUSTER_WORKERS: '2',
        NUXT_API_URL: `http://127.0.0.1:${STUB_PORT}`,
        NUXT_PUBLIC_BLOG_MDC_RENDERER: 'true',
      },
    },
    {
      command:
        'mkdir -p test-results && node .output/server/index.mjs > test-results/ci-app-design-v1-off-server.log 2>&1',
      url: `http://127.0.0.1:${DESIGN_V1_OFF_APP_PORT}/robots.txt`,
      reuseExistingServer: false,
      timeout: 60000,
      env: {
        HOST: '127.0.0.1',
        PORT: String(DESIGN_V1_OFF_APP_PORT),
        NODE_ENV: 'production',
        NUXT_API_URL: `http://127.0.0.1:${STUB_PORT}`,
        NUXT_PUBLIC_DESIGN_V1_ENABLED: 'false',
        NUXT_CATEGORY_HUBS_PREVIEW: 'true',
      },
    },
  ],
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'] } }],
  reporter: process.env.CI ? [['list'], ['github']] : [['list']],
})
