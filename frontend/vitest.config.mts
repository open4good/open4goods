import { fileURLToPath } from 'node:url'
import { defineVitestProject } from '@nuxt/test-utils/config'
import { configDefaults, defineConfig } from 'vitest/config'

/*
 * Three Vitest projects (GOU-4808). They share the Vite config that Nuxt resolves once, below:
 * aliases, auto-imports, Vue and Vuetify plugins, `mockNuxtImport`. Only the test environment
 * differs, and with it the cost of a file: the nuxt environment boots the Nuxt app before each file.
 * - node: test files of the folders of code that needs neither DOM nor Nuxt app (NODE_TESTS);
 * - happy-dom: `*.dom.spec.ts`, a test that needs the DOM but not the Nuxt app;
 * - nuxt: `*.nuxt.spec.ts` and every other test (`mountSuspended`, `registerEndpoint`, code that
 *   reads the Nuxt app). A new test outside the node folders runs there unless named `*.dom.spec.ts`.
 */

// A test file without the `.dom` or `.nuxt` suffix
const PLAIN_TEST_FILE = '!(*.dom|*.nuxt).{test,spec}.{ts,js,mjs}'
const NODE_TESTS = [
  ...[
    'server',
    'shared',
    'scripts',
    'config',
    'i18n',
    'app/utils',
    'app/services',
  ].map(folder => `${folder}/**/${PLAIN_TEST_FILE}`),
  `tests/${PLAIN_TEST_FILE}`,
  // Vitest tests of the CI browser check; its *.spec.ts are Playwright tests (excluded below)
  'tests/ci/**/*.test.ts',
]
const DOM_TESTS = '**/*.dom.spec.ts'

const nuxt = await defineVitestProject({
  test: {
    name: 'nuxt',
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
      // Vite finds no entry in tracker 0.4.5 (only a `module` field) and 0.4.6+ exports no `./plausible.js`: the file
      // path works with both. Remove this alias when the lockfile holds 0.4.6 or later.
      '@plausible-analytics/tracker': fileURLToPath(
        new URL(
          './node_modules/.pnpm/node_modules/@plausible-analytics/tracker/plausible.js',
          import.meta.url
        )
      ),
      // Nuxt Content sets this alias for Nitro only: same file as the Nitro 2 server build (GOU-4904)
      '#content/server-fetch': fileURLToPath(
        new URL(
          './node_modules/@nuxt/content/dist/runtime/internal/server-fetch.legacy.js',
          import.meta.url
        )
      ),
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
// The resolved config carries the mode of the Nuxt build ('production'), which a project would keep:
// without it, the projects run in Vitest's mode ('test', `import.meta.env.MODE`), as the root config did.
delete nuxt.mode

export default defineConfig({
  test: {
    projects: [
      {
        ...nuxt,
        test: {
          ...nuxt.test,
          name: 'node',
          environment: 'node',
          include: NODE_TESTS,
        },
      },
      {
        ...nuxt,
        test: {
          ...nuxt.test,
          name: 'happy-dom',
          environment: 'happy-dom',
          include: [DOM_TESTS],
        },
      },
      {
        ...nuxt,
        test: {
          ...nuxt.test,
          exclude: [...(nuxt.test?.exclude ?? []), DOM_TESTS, ...NODE_TESTS],
        },
      },
    ],
  },
})
