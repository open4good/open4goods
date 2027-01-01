import { defineConfig, devices } from '@playwright/test'

// Browser checks run in CI on the production build (GOU-3078): `pnpm build`, then
// `pnpm test:ci:browser`. front-api is replaced by tests/ci/stub-front-api.mjs, which serves the
// recorded fixtures of tests/ci/fixtures/. In tests/ci, `*.spec.ts` are Playwright tests and
// `*.test.ts` are Vitest tests.
const STUB_PORT = Number(process.env.STUB_FRONT_API_PORT ?? 4107)
const APP_PORT = Number(process.env.CI_APP_PORT ?? 4108)
// Same build with the other editions closed, their default: edition-guides.spec.ts and edition-indexing.spec.ts.
const FORMER_APP_PORT = Number(process.env.CI_FORMER_APP_PORT ?? 4103)
// Same build with the former home page (GOU-5949): the `home-former` project below.
const FORMER_HOME_PORT = Number(process.env.CI_FORMER_HOME_PORT ?? 4101)
const APP_URL = `http://127.0.0.1:${APP_PORT}`

const appServer = (port: number, log: string) => ({
  // The server log goes to the artifact: unstubbed routes (product grids) log long stacks.
  command: `mkdir -p test-results && node .output/server/index.mjs > test-results/${log} 2>&1`,
  url: `http://127.0.0.1:${port}/robots.txt`,
  reuseExistingServer: false,
  timeout: 60000,
  env: {
    HOST: '127.0.0.1',
    PORT: String(port),
    NODE_ENV: 'production',
    // Two workers, as the cluster preset forks one per CPU without it.
    NITRO_CLUSTER_WORKERS: '2',
    // runtimeConfig.apiUrl is read from API_URL at build time; NUXT_API_URL overrides it at run time.
    NUXT_API_URL: `http://127.0.0.1:${STUB_PORT}`,
    // As on beta (GOU-4086). The hubs are published since GOU-4605: no preview notice is left to render.
    NUXT_CATEGORY_HUBS_PREVIEW: 'true',
    // As in production: the sign-in page has its sentence and its button (GOU-5341).
    NUXT_PUBLIC_GOOGLE_SSO_ENABLED: 'true',
    // Host map of tests/ci/edition-hosts.spec.ts (GOU-4379): read at run time, not in the build.
    NUXT_PUBLIC_EDITION_HOSTS:
      'nudger.fr=fr-FR,beta.nudger.fr=fr-FR,127.0.0.1=fr-FR,nudger.at=de-AT,nudger.be=fr-BE',
    // The other servers keep the default of the build: the "Vitrine" home page.
    ...(port === FORMER_HOME_PORT && {
      NUXT_PUBLIC_HOME_VITRINE_ENABLED: 'false',
    }),
    // Open here, closed by default on the former server: tests/ci/edition-indexing.spec.ts needs both.
    ...(port !== FORMER_APP_PORT && {
      NUXT_PUBLIC_EDITION_STATUSES: 'de-AT=live,fr-BE=live',
    }),
  },
})

export default defineConfig({
  testDir: 'tests/ci',
  testMatch: '**/*.spec.ts',
  timeout: 30000,
  retries: 0,
  // One app server and one stub for all of them (GOU-4809). A file runs in one worker, except page-matrix.spec.ts.
  workers: 4,
  forbidOnly: !!process.env.CI,
  outputDir: 'test-results/ci',
  use: {
    baseURL: APP_URL,
    headless: true,
    trace: 'retain-on-failure',
    launchOptions: {
      // No third-party host for the browser (GOU-4809): `load` and `networkidle` wait for an external image whose
      // host does not answer. Merchant images fail at once. Our own static.nudger.fr stays reachable (category
      // images); `/_ipx/` images are fetched by the app server.
      // nudger.at and nudger.be are the app server too, for the pages of the other editions (edition-hosts.spec.ts).
      args: [
        '--host-resolver-rules=MAP nudger.at 127.0.0.1, MAP nudger.be 127.0.0.1, MAP * ~NOTFOUND, EXCLUDE 127.0.0.1, EXCLUDE static.nudger.fr',
      ],
    },
  },
  webServer: [
    {
      command: `node tests/ci/stub-front-api.mjs ${STUB_PORT}`,
      url: `http://127.0.0.1:${STUB_PORT}/category`,
      reuseExistingServer: false,
      stdout: 'pipe',
      timeout: 30000,
    },
    appServer(APP_PORT, 'ci-app-server.log'),
    appServer(FORMER_APP_PORT, 'ci-former-app-server.log'),
    appServer(FORMER_HOME_PORT, 'ci-former-home-app-server.log'),
  ],
  projects: [
    {
      name: 'chromium',
      use: { ...devices['Desktop Chrome'] },
    },
    // The former home page stays one switch away (GOU-5949): its own suites, and its rows in the three lists of pages.
    // Goes away with HomeFormer.vue.
    {
      name: 'home-former',
      testMatch: [
        '**/home-assistant.spec.ts',
        '**/home-reduced-motion.spec.ts',
        '**/page-matrix.spec.ts',
        '**/mobile-overflow.spec.ts',
        '**/blocking-stylesheets.spec.ts',
      ],
      grep: /home-[\w-]+\.spec\.ts| \/ (\(|links |is not wider than the screen)/,
      use: {
        ...devices['Desktop Chrome'],
        baseURL: `http://127.0.0.1:${FORMER_HOME_PORT}`,
      },
    },
  ],
  reporter: [
    ['list'],
    ...(process.env.CI ? [['github'] as const] : []),
    // Freezes of Chromium replayed by `replayOnFreeze`, in the step summary (GOU-5582).
    ['./tests/ci/chromium-freeze-reporter.ts'],
  ],
})
