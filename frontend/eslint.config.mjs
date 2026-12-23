/**
 * We use the Nuxt provided ESLint preset when it is available. When linting is
 * executed in an offline environment without the package cache, resolving
 * `@nuxt/eslint-config` fails. In that case we fall back to a minimal flat
 * configuration that keeps linting functional instead of throwing an error.
 */

import { designBlocks } from './config/lint/eslint-design.mjs'

const nuxtConfigModule = await import('@nuxt/eslint-config').catch(() => null)

const apiServicesRestriction = {
  regex: '^~~/shared/api-client/services/(?!auth\\.services(?:$|/))',
  allowTypeImports: true,
  message:
    'Use the Nuxt server route + composable pattern instead of importing generated backend services directly into client code.',
}

// ofetch's $fetch skips the csrf-fetch plugin: unsafe /api calls then lack the
// x-csrf-token header and get a 403 (GOU-3398).
const ofetchFetchRestriction = {
  name: 'ofetch',
  importNames: ['$fetch'],
  message:
    "Use Nuxt's global $fetch (CSRF-aware, set by plugins/csrf-fetch.ts) instead of importing $fetch from 'ofetch'.",
}

// The build holds two copies of ofetch: in a server route, `instanceof FetchError` is false once a page has been
// rendered (GOU-4888).
const ofetchErrorRestriction = {
  name: 'ofetch',
  importNames: ['FetchError'],
  allowTypeImports: true,
  message:
    'Use isOfetchError (server/utils/ofetch-error.ts): `instanceof FetchError` fails on the production build.',
}

// Nuxt's own clients skip plugins/csrf-fetch.ts: a call that fails during the render does not mark the page as
// degraded, and the shared cache keeps the incomplete HTML (GOU-4961). `useFetch` calls `useRequestFetch` on the server.
const unmarkedFetchRestrictions = [
  'useRequestFetch',
  'useFetch',
  'useLazyFetch',
].map(name => ({
  name,
  message:
    "Use the client of the request, `const { $fetch: csrfFetch } = useNuxtApp()`, with `useAsyncData` if needed: Nuxt's own client does not mark a failed render as uncacheable (GOU-4961).",
}))

// date-fns stays external in the server build: its barrels make Node load hundreds of files, every language included,
// at the first render, which blocked the worker for 6 s (GOU-4969).
const dateFnsRestrictions = ['date-fns', 'date-fns/locale'].map(name => ({
  name,
  message:
    "Import the function or the language alone ('date-fns/format', 'date-fns/locale/fr'): the whole package blocks the first server render for several seconds (GOU-4969).",
}))

const sharedOverrides = [
  {
    rules: {
      'vue/multi-word-component-names': 'off',
      // Disable ESLint rules that could conflict with Prettier formatting
      'vue/html-indent': 'off',
      'vue/html-self-closing': 'off',
      'vue/max-attributes-per-line': 'off',
      'vue/singleline-html-element-content-newline': 'off',
      'vue/multiline-html-element-content-newline': 'off',
      'vue/html-closing-bracket-newline': 'off',
      'vue/html-closing-bracket-spacing': 'off',
      indent: 'off',
      quotes: 'off',
      semi: 'off',
    },
  },
  {
    // Generated OpenAPI client only: the hand-written services and index.ts
    // are linted (GOU-3181).
    ignores: [
      'shared/api-client/apis/**',
      'shared/api-client/models/**',
      'shared/api-client/runtime.ts',
      'src/api/**',
    ],
  },
  {
    files: ['app/**/*.vue'],
    rules: {
      // Vue SSR wraps an `appear` transition in an inert <template>: its
      // content is invisible until hydration, then pushes the page down (CLS).
      'vue/no-restricted-static-attribute': [
        'error',
        {
          key: 'appear',
          element: '/^[Tt]ransition$/',
          message:
            'No appear transition: Vue SSR hides its content in an inert <template> until hydration (CLS). Animate with CSS instead.',
        },
        // Vuetify strips a leading `text-` from a text colour (composables/color.js), so
        // `color="text-neutral-secondary"` renders the missing class `text-neutral-secondary`:
        // the theme key `text-neutral-secondary` needs `text-text-neutral-secondary` (GOU-4144).
        {
          key: 'color',
          value: '/^text-(?!text-)/',
          message:
            'Vuetify strips the `text-` prefix of a colour: the theme key `text-neutral-secondary` is written `text-text-neutral-secondary` (GOU-4144).',
        },
      ],
      'vue/no-restricted-v-bind': [
        'error',
        {
          argument: 'appear',
          element: '/^[Tt]ransition$/',
          message:
            'No appear transition: Vue SSR hides its content in an inert <template> until hydration (CLS). Animate with CSS instead.',
        },
      ],
      // `text-neutral-*` is no Vuetify class: the utility of the `text-neutral-*` colour is `text-text-neutral-*`
      // (GOU-4136). The `color="text-neutral-*"` prop stays valid.
      'vue/no-restricted-class': ['error', '/^text-neutral-/'],
    },
  },
  {
    files: [
      'app/**/*.{ts,vue}',
      'app.config.ts',
      'i18n.config.ts',
      'nuxt.config.ts',
    ],
    rules: {
      'no-restricted-imports': [
        'error',
        {
          paths: [
            ofetchFetchRestriction,
            ...dateFnsRestrictions,
            {
              name: '#imports',
              importNames: unmarkedFetchRestrictions.map(({ name }) => name),
              message: unmarkedFetchRestrictions[0].message,
            },
          ],
          patterns: [apiServicesRestriction],
        },
      ],
      'no-restricted-globals': ['error', ...unmarkedFetchRestrictions],
    },
  },
  {
    // The CSRF-aware fetch is built on ofetch's $fetch.
    files: ['app/utils/_csrf-fetch.ts'],
    rules: {
      'no-restricted-imports': [
        'error',
        { paths: dateFnsRestrictions, patterns: [apiServicesRestriction] },
      ],
    },
  },
  {
    files: ['server/**/*.ts'],
    ignores: ['server/**/*.spec.ts'],
    rules: {
      'no-restricted-imports': [
        'error',
        { paths: [ofetchErrorRestriction, ...dateFnsRestrictions] },
      ],
    },
  },
  {
    files: ['shared/**/*.ts'],
    rules: {
      'no-restricted-imports': ['error', { paths: dateFnsRestrictions }],
    },
  },
  // Hard-coded design values (colours, lengths), warnings only (GOU-3880).
  ...designBlocks,
]

const config = await resolveConfig()

export default config

async function resolveConfig() {
  if (nuxtConfigModule?.createConfigForNuxt) {
    return nuxtConfigModule
      .createConfigForNuxt({
        features: {
          typescript: true,
        },
      })
      .append(...sharedOverrides)
  }

  console.warn(
    'Using local fallback ESLint configuration because @nuxt/eslint-config could not be resolved.'
  )
  const fallback = await createFallbackConfig()
  const overrides = fallback.hasVuePlugin
    ? sharedOverrides
    : sharedOverrides.map(entry =>
        entry.rules
          ? {
              ...entry,
              rules: Object.fromEntries(
                Object.entries(entry.rules).filter(
                  ([ruleName]) => !ruleName.startsWith('vue/')
                )
              ),
            }
          : entry
      )

  return [...fallback.configs, ...overrides]
}

async function createFallbackConfig() {
  const [jsModule, globalsModule, vueModule, tsParserModule] =
    await Promise.all([
      import('@eslint/js').catch(() => null),
      import('globals').catch(() => null),
      import('eslint-plugin-vue').catch(() => null),
      import('@typescript-eslint/parser').catch(() => null),
    ])

  const globals = globalsModule?.default || globalsModule || {}
  const resolvedGlobals = {
    browser: globals.browser || {},
    es2021: globals.es2021 || {},
    node: globals.node || {},
  }
  const recommendedJsConfig = jsModule?.configs?.recommended || {}
  const vuePlugin = vueModule?.default || vueModule || null
  const tsParser = tsParserModule?.default || tsParserModule || null

  const baseConfig = {
    name: 'nudger/fallback/javascript',
    ...recommendedJsConfig,
    languageOptions: {
      ecmaVersion: 2022,
      sourceType: 'module',
      globals: {
        ...resolvedGlobals.browser,
        ...resolvedGlobals.es2021,
        ...resolvedGlobals.node,
      },
      parserOptions: {
        ecmaVersion: 2022,
        sourceType: 'module',
      },
    },
  }

  if (!recommendedJsConfig.rules) {
    baseConfig.rules = {}
  }

  const configs = [baseConfig]

  if (tsParser) {
    configs.push({
      name: 'nudger/fallback/typescript',
      files: ['**/*.{ts,tsx,vue}'],
      languageOptions: {
        parser: tsParser,
        parserOptions: {
          extraFileExtensions: ['.vue'],
          project: false,
          sourceType: 'module',
        },
      },
    })
  }

  if (vuePlugin) {
    const vueFlatConfig =
      vuePlugin.configs?.['flat/vue3-recommended'] ||
      vuePlugin.configs?.['flat/recommended']

    if (vueFlatConfig) {
      const normalized = Array.isArray(vueFlatConfig)
        ? vueFlatConfig
        : [vueFlatConfig]
      normalized.forEach((entry, index) => {
        configs.push({
          name: entry.name || `nudger/fallback/vue-${index}`,
          ...entry,
        })
      })
    } else {
      configs.push({
        name: 'nudger/fallback/vue-basic',
        files: ['**/*.vue'],
        plugins: {
          vue: vuePlugin,
        },
        rules: {},
      })
    }
  }

  return {
    configs,
    hasVuePlugin: Boolean(vuePlugin),
  }
}
