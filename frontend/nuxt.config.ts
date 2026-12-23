import { defineNuxtConfig } from 'nuxt/config'

import { fileURLToPath } from 'node:url'
import { readFileSync } from 'node:fs'

import type { ModuleOptions as PwaModuleOptions } from '@vite-pwa/nuxt'
import type { ManifestOptions } from 'vite-plugin-pwa'

import VueDevTools from 'vite-plugin-vue-devtools'
import { VueMcp } from 'vite-plugin-vue-mcp'

import {
  DEFAULT_NUXT_LOCALE,
  buildI18nLocaleDomains,
} from './shared/utils/domain-language'
import {
  APP_ROUTES_SITEMAP_KEY,
  BLOG_POSTS_SITEMAP_KEY,
  BRANDS_SITEMAP_KEY,
  QUESTIONS_SITEMAP_KEY,
  SITEMAP_PATH_PREFIX,
} from './shared/utils/sitemap-config'
import {
  LOCALIZED_ROUTE_PATHS,
  LOCALIZED_WIKI_PATHS,
  buildI18nPagesConfig,
} from './shared/utils/localized-routes'
import { collectStaticPageRouteNames } from './scripts/static-main-page-routes'
import { vuetifyThemes } from './config/theme/palettes'
import {
  stripFlaggedDynamicImports,
  stripHeavyChunkPreloads,
} from './config/manifest-preload'
import { createStyleChunkResolver } from './config/style-chunks'
import { mdiIconModulesPlugin } from './config/mdi-icon-modules'
import { addImageDimensions } from './config/content-image-dimensions'
import { applyBlogHeadingAnchors } from './shared/utils/blog-heading-anchors'
import type { BlogDocumentBody } from './shared/utils/blog-document'

/** Hostname of the resource root, or none when the variable is unset or not a valid URL. */
const resourceHostnames = (value?: string): string[] => {
  if (!value) {
    return []
  }
  try {
    return [new URL(value).hostname]
  } catch {
    return []
  }
}

const APP_PAGES_DIR = fileURLToPath(new URL('./app/pages', import.meta.url))
const manifestFile = new URL('./app/public/site.webmanifest', import.meta.url)
const nudgerManifest = JSON.parse(
  readFileSync(manifestFile, 'utf-8')
) as ManifestOptions
// Not `webmanifest`: the PWA plugin adds the manifest itself. Listed twice with two revisions, since Nitro copies the
// source file before the service worker is generated (Nuxt 4.7), Workbox rejects the whole precache (GOU-4843).
const PRECACHE_EXTENSIONS = [
  'js',
  'css',
  'html',
  'ico',
  'png',
  'svg',
  'webp',
  'json',
  'woff2',
]
const PRECACHE_PATTERN = `**/*.{${PRECACHE_EXTENSIONS.join(',')}}`
const WORKBOX_GLOB_IGNORES = [
  'videos/**/*',
  'images/**/*',
  'resources/**/*',
  'lighthouse_reports/**/*',
  'reports/**/*',
  'reports/test-coverage/**/*',
  'coverage/**/*',
  'test-results/**/*',
  'playwright-report/**/*',
  'artifacts/**/*',
  '**/_payload.json',
  '**/*.ts',
  '**/*.map',
  '**/*.pdf',
  '**/*.wasm',
  '**/*.worker.*',
  '**/*.ndjson',
  '**/node_modules/**',
  '**/.nuxt/**',
]
const PLAUSIBLE_DOMAIN = process.env.PLAUSIBLE_DOMAIN || 'nudger.fr'
const PLAUSIBLE_API_HOST =
  process.env.PLAUSIBLE_API_HOST || 'https://plausible.nudger.fr'
const PLAUSIBLE_ENABLED = process.env.NODE_ENV === 'production'
const PLAUSIBLE_IGNORED_HOSTNAMES = ['localhost', '127.0.0.1']
const HOTJAR_ENABLED = true
// ['always', 'never', 'query']
const HOTJAR_MODE = 'query'
const HOTJAR_SITE_ID = Number(process.env.HOTJAR_SITE_ID ?? 1332067)

const HOTJAR_SNIPPET_VERSION = Number(process.env.HOTJAR_SNIPPET_VERSION ?? 6)
const navigationOfflineFallbackPlugin = {
  handlerDidError: async () => {
    // Workbox stores the page under `/offline?__WB_REVISION__=…`: the search part must not count.
    const offlineResponse = await globalThis.caches?.match('/offline', {
      ignoreSearch: true,
    })
    return offlineResponse ?? Response.error()
  },
}

type RuntimeCaching = NonNullable<
  NonNullable<PwaModuleOptions['workbox']>['runtimeCaching']
>

const runtimeCaching: RuntimeCaching = [
  {
    urlPattern: ({ request }) => request.destination === 'image',
    handler: 'StaleWhileRevalidate',
    options: {
      cacheName: 'nudger-images',
      expiration: {
        maxEntries: 120,
        maxAgeSeconds: 60 * 60 * 24 * 30,
      },
    },
  },
  {
    urlPattern: ({ url }) =>
      [
        'https://beta.front-api.nudger.fr',
        'https://front-api.nudger.fr',
      ].includes(url.origin),
    handler: 'NetworkFirst',
    options: {
      cacheName: 'nudger-api',
      networkTimeoutSeconds: 5,
      cacheableResponse: { statuses: [0, 200] },
      expiration: {
        maxEntries: 80,
        maxAgeSeconds: 60 * 5,
      },
    },
  },
  {
    urlPattern: ({ url }) =>
      ['https://fonts.googleapis.com'].includes(url.origin),
    handler: 'StaleWhileRevalidate',
    options: {
      cacheName: 'nudger-font-styles',
      expiration: {
        maxEntries: 20,
        maxAgeSeconds: 60 * 60 * 24 * 30,
      },
    },
  },
  {
    urlPattern: ({ url }) => ['https://fonts.gstatic.com'].includes(url.origin),
    handler: 'CacheFirst',
    options: {
      cacheName: 'nudger-font-files',
      cacheableResponse: { statuses: [0, 200] },
      expiration: {
        maxEntries: 40,
        maxAgeSeconds: 60 * 60 * 24 * 365,
      },
    },
  },
  {
    urlPattern: ({ url }) =>
      ['https://cdn.jsdelivr.net', 'https://unpkg.com'].includes(url.origin),
    handler: 'StaleWhileRevalidate',
    options: {
      cacheName: 'nudger-static-cdn',
      cacheableResponse: { statuses: [0, 200] },
      expiration: {
        maxEntries: 60,
        maxAgeSeconds: 60 * 60 * 24 * 7,
      },
    },
  },
  {
    urlPattern: ({ request }) => request.mode === 'navigate',
    handler: 'NetworkOnly',
    options: {
      cacheName: 'nudger-pages',
      plugins: [navigationOfflineFallbackPlugin],
    },
  },
]

const STATIC_MAIN_PAGE_ROUTE_NAMES = Array.from(
  new Set([
    ...collectStaticPageRouteNames(APP_PAGES_DIR, { rootDir: APP_PAGES_DIR }),
    ...Object.keys(LOCALIZED_ROUTE_PATHS),
  ])
).sort((a, b) => a.localeCompare(b))

process.env.NUXT_STATIC_MAIN_PAGE_ROUTES = JSON.stringify(
  STATIC_MAIN_PAGE_ROUTE_NAMES
)

const localeDomains = buildI18nLocaleDomains()

const VENDOR_CHUNK_MATCHERS = [
  {
    pattern: /[\\/]node_modules[\\/]echarts[\\/]/,
    chunkName: 'vendor-echarts',
  },
  {
    pattern: /[\\/]node_modules[\\/]vue-echarts[\\/]/,
    chunkName: 'vendor-echarts',
  },
  {
    pattern: /[\\/]node_modules[\\/]date-fns[\\/]/,
    chunkName: 'vendor-date-fns',
  },
  {
    pattern: /[\\/]node_modules[\\/]@hcaptcha[\\/]vue3-hcaptcha[\\/]/,
    chunkName: 'vendor-hcaptcha',
  },
  {
    pattern: /[\\/]node_modules[\\/]highlight\.js[\\/]/,
    chunkName: 'vendor-highlight',
  },
  {
    pattern: /[\\/]node_modules[\\/]markdown-it[\\/]/,
    chunkName: 'vendor-markdown',
  },
  { pattern: /[\\/]node_modules[\\/]@vueuse[\\/]/, chunkName: 'vendor-vueuse' },
  {
    pattern: /[\\/]node_modules[\\/]vue-pdf-embed[\\/]/,
    chunkName: 'vendor-pdf-viewer',
  },
]

const styleChunks = createStyleChunkResolver()

export default defineNuxtConfig({
  compatibilityDate: '2024-11-01',
  srcDir: 'app',
  dir: {
    public: 'public',
  },
  app: {
    head: {
      link: [
        { rel: 'icon', type: 'image/svg+xml', href: '/favicon.svg' },
        {
          rel: 'icon',
          type: 'image/png',
          href: '/pwa-assets/icons/android/android-launchericon-96-96.png',
          sizes: '96x96',
        },
        { rel: 'shortcut icon', href: '/favicon.ico' },
        {
          rel: 'apple-touch-icon',
          sizes: '180x180',
          href: '/pwa-assets/icons/ios/180.png',
        },
        { rel: 'manifest', href: '/site.webmanifest' },
        // Preload the variable font (every weight, docs/design/typographie.md)
        {
          rel: 'preload',
          as: 'font',
          type: 'font/woff2',
          href: '/fonts/HankenGrotesk/HankenGrotesk-var-400-700.woff2',
          crossorigin: 'anonymous',
        },
      ],
      meta: [
        {
          name: 'theme-color',
          content: '#00DE9F',
          media: '(prefers-color-scheme: light)',
        },
        {
          name: 'theme-color',
          content: '#121212',
          media: '(prefers-color-scheme: dark)',
        },
        { name: 'mobile-web-app-capable', content: 'yes' },
        {
          name: 'apple-mobile-web-app-status-bar-style',
          content: 'black-translucent',
        },
        // Awin publisher site verification (public token, GOU-3450).
        { name: 'verification', content: '840e9205a254b0fac35ec29fc4a595b0' },
      ],
    },
  },
  site: {
    url: 'https://nudger.fr',
    name: 'Nudger',
  },
  devtools: {
    enabled: process.env.NODE_ENV !== 'production',
    timeline: {
      enabled: true,
    },
  },

  features: {
    // Component styles stay in the grouped sheets instead of <style> tags in every HTML page (GOU-2934).
    inlineStyles: false,
  },

  experimental: {
    payloadExtraction: false,
    inlineRouteRules: true,
    defaults: {
      // Prefetch on interaction only: 24 product cards must not prefetch on visibility.
      nuxtLink: { prefetchOn: { visibility: false, interaction: true } },
    },
  },

  typescript: {
    // `pnpm typecheck` checks app, server, shared and node, and blocks in CI (GOU-3178).
    // `true` would run vue-tsc again in every `nuxt build`/`nuxt dev`.
    typeCheck: false,
    tsConfig: {
      compilerOptions: {
        esModuleInterop: true,
        typeRoots: ['types', '../types', './node_modules/@types'],
      },
      // Ambient declarations of the app (PageMeta, Web Speech); paths are relative to .nuxt/.
      include: ['../types/page-meta.d.ts', '../types/web-speech.d.ts'],
    },
    // nuxt.config.ts reads `site` and `sitemap`, declared on NuxtConfig in types/.
    nodeTsConfig: {
      include: ['../types/nuxt-site-config.d.ts', '../types/nuxt-sitemap.d.ts'],
    },
  },

  routeRules: {
    '/sw.js': {
      headers: {
        'Cache-Control': 'no-cache, no-store, must-revalidate',
      },
    },
    '/workbox-*.js': {
      headers: {
        'Cache-Control': 'no-cache, no-store, must-revalidate',
      },
    },
    '/_nuxt/builds/latest.json': {
      headers: {
        'Cache-Control': 'public, max-age=0, must-revalidate',
      },
    },
    '/_nuxt/**': {
      headers: {
        'Cache-Control': 'public, max-age=31536000, immutable',
      },
    },
    '/fonts/**': {
      headers: {
        'Cache-Control': 'public, max-age=2592000',
      },
    },
    '/images/**': {
      headers: {
        'Cache-Control': 'public, max-age=2592000',
      },
    },
    '/pwa-assets/**': {
      headers: {
        'Cache-Control': 'public, max-age=2592000',
      },
    },
    // Disabled SWR for blog pages - conflicts with useCookie composable during SSR
    // When SWR returns cached responses, headers are already sent and any cookie write fails
    // '/blog/**': { swr: 60 },
    //'/blog/**': { isr: { expiration: 60 } } // regenerates every 60s
    // Pages generated once as static output
    //'/articles/**': { static: true },
    // Admin area rendered on the client side
    '/admin/**': { ssr: false },
    '/offline': { prerender: true },
    '/ecoscore': { redirect: { to: '/impact-score', statusCode: 301 } },
    '/eco-score': { redirect: { to: '/impact-score', statusCode: 301 } },
    // Page withdrawn: the donation claim is not substantiated (GOU-1993)
    '/compensation-ecologique': { redirect: { to: '/impact-score', statusCode: 301 } },
    // The 3 remaining XWiki-backed /blog/* full pages: absent from the XWiki export archive and
    // live XWiki access has been down since 2026-09-09 (incident_xwiki_blog_locked_down_sept2026)
    // -- no recoverable source, dropped rather than left broken (xwiki-editorial-content-to-nuxt-content AC2).
    '/blog/impact-score-ia': { redirect: { to: '/blog', statusCode: 301 } },
    '/blog/prioriser-durabilite': { redirect: { to: '/blog', statusCode: 301 } },
    '/blog/equilibrer-prix-impact': { redirect: { to: '/blog', statusCode: 301 } },
    // Historical URL indexed from the XWiki-era blog (triple-dash slug, served 200
    // in prod): redirect to the current Markdown post's slug (GOU-386).
    '/blog/v-0-0-1---premiere-iteration': {
      redirect: { to: '/blog/v-0-0-1-premiere-iteration', statusCode: 301 },
    },
    // Articles depublished for unsubstantiated environmental claims (compensation, GOU-1985)
    '/blog/comment-compenser-l-impact-environnemental-de-ses-achats-effectues-en-ligne': {
      redirect: { to: '/blog/comparer-l-impact-environnemental-des-produits', statusCode: 301 },
    },
    '/blog/qu-est-ce-que-la-contribution-ecologique': {
      redirect: { to: '/blog/comparer-l-impact-environnemental-des-produits', statusCode: 301 },
    },
    // The tracking token is the only credential of a question: the page is never stored, indexed or
    // cached, and the token leaves no trace in a referrer (GOU-2818).
    '/questions/suivi/**': {
      headers: {
        'Cache-Control': 'private, no-store',
        'X-Robots-Tag': 'noindex, nofollow',
        'Referrer-Policy': 'no-referrer',
      },
    },
    '/api/questions/**': { cache: false },
    // Blog slugs cut at 47 characters by an external source (no referring page in
    // Search Console), crawled as 404s in Nov 2026.
    '/blog/l-impact-environnemental-des-telephones-portabl': {
      redirect: { to: '/blog/l-impact-environnemental-des-telephones-portables', statusCode: 301 },
    },
    '/blog/cas-d-usage-ai4good-nudger-au-service-de-vos-ac': {
      redirect: { to: '/blog/cas-d-usage-ai4good-nudger-au-service-de-vos-achats', statusCode: 301 },
    },
    '/blog/neuf-ou-occasion-quelle-difference-d-impact-sur': {
      redirect: {
        to: '/blog/neuf-ou-occasion-quelle-difference-d-impact-sur-l-environnement',
        statusCode: 301,
      },
    },
    // Product PDFs are served by static.nudger.fr; older pages linked them on
    // nudger.fr, where Google still crawls them as 404s.
    '/pdfs/**': { redirect: { to: 'https://static.nudger.fr/pdfs/**', statusCode: 301 } },
    // English search route, gone with the EN config (SEO audit D4); the French
    // search page is /rechercher. The query string is kept.
    '/search': { redirect: { to: '/rechercher', statusCode: 301 } },
    // Coverage reports are published for the /opensource page, not for search:
    // keep them crawlable so Google sees the noindex (no robots.txt Disallow).
    '/reports/test-coverage/**': {
      headers: { 'X-Robots-Tag': 'noindex, nofollow' },
    },
    // Fix SWR handler error by disabling cache for assistant configs (conflicts with cookie setting)
    '/assistant-configs/**': { cache: false },
    '/api/assistant-configs/**': { cache: false },
    // Merchant favicons are stable - cache for 1 hour at CDN and browser level
    '/api/favicon**': {
      headers: { 'Cache-Control': 'public, max-age=3600, s-maxage=3600' },
    },
  },
  modules: [
    'vuetify-nuxt-module',
    '@nuxt/content',
    '@nuxtjs/i18n',
    '@nuxt/image',
    '@vueuse/nuxt',
    '@nuxt/icon',
    '@pinia/nuxt',
    '@nuxtjs/sitemap',
    '@vite-pwa/nuxt',
    '@nuxtjs/plausible',
    '@nuxtjs/device',
  ],

  content: {
    // Each cluster worker imports the content dump into its own in-memory SQLite database. A
    // shared file (the default `./contents.sqlite`) is imported by every worker at once on the
    // first content request after a deploy (GOU-3590).
    database: { type: 'sqlite', filename: ':memory:' },
  },

  mdc: {
    highlight: {
      // Engine of the code blocks <MDC> parses at render time (Nuxt Content colours its own at build time).
      // The default engine imports `shiki/wasm`, which `nitro.experimental.wasm` resolves to a raw `.wasm`
      // that Vite cannot bundle for the SSR (GOU-4904, https://github.com/nuxt/content/issues/4001).
      shikiEngine: 'javascript',
    },
  },

  vueuse: {
    // Keep browser storage in the browser. SSR cookie-backed storage emits
    // anonymous Set-Cookie headers for UI state and prevents CDN page caching.
    ssrHandlers: false,
  },

  plausible: {
    domain: PLAUSIBLE_DOMAIN,
    apiHost: PLAUSIBLE_API_HOST,
    enabled: PLAUSIBLE_ENABLED,
    autoPageviews: true,
    autoOutboundTracking: true,
    ignoredHostnames: PLAUSIBLE_IGNORED_HOSTNAMES,
  },

  pwa: {
    registerType: 'autoUpdate',
    manifest: nudgerManifest,
    manifestFilename: 'site.webmanifest',
    includeAssets: [
      'pwa-assets/icons/**/*.png',
      'pwa-assets/screenshots/*.png',
    ],
    client: {
      installPrompt: true,
      // `usePwaPrompt` is the only registration: the module plugin adds a second one, whose
      // `autoUpdate` listener reloads the page and takes no `onNeedReload` option.
      registerPlugin: false,
    },
    devOptions: {
      enabled: true,
      suppressWarnings: true,
    },
    workbox: {
      // The module sets both for `autoUpdate` only when its own plugin is on.
      skipWaiting: true,
      clientsClaim: true,
      cleanupOutdatedCaches: true,
      globPatterns: [PRECACHE_PATTERN],
      globIgnores: WORKBOX_GLOB_IGNORES,
      maximumFileSizeToCacheInBytes: 5 * 1024 * 1024,
      navigateFallback: null,
      runtimeCaching,
    },
  },

  // Themes palettes are now defined in /frontend/config/theme/palettes.ts
  vuetify: {
    moduleOptions: {
      // Enable Vuetify CSS tree-shaking (only include CSS for used components)
      styles: { configFile: 'assets/sass/vuetify-settings.scss' },
    },
    vuetifyOptions: {
      icons: {
        // Use Vuetify's native inline SVG Material Design Icons instead of the
        // remote MDI icon font.
        defaultSet: 'mdi-svg',
      },
      theme: {
        // The plugin app/plugins/vuetify-theme.ts renders the preference of the visitor (GOU-3961).
        defaultTheme: 'nudger-v1',
        themes: vuetifyThemes,
      },
    },
  },
  i18n: {
    defaultLocale: 'fr-FR',
    langDir: '../i18n/locales',
    locales: [
      {
        code: 'fr-FR',
        name: 'Français',
        file: 'fr-FR.ts',
        ...(localeDomains['fr-FR'] ?? {}),
      },
    ],
    strategy: 'no_prefix',
    detectBrowserLanguage: false,
    customRoutes: 'config',
    differentDomains: true,
    pages: buildI18nPagesConfig(),
    vueI18n: './i18n.config.ts',
  },
  // Note: Vuetify styles are now handled by moduleOptions.styles: 'sass' for tree-shaking
  css: ['~/assets/sass/main.sass'],

  sitemap: {
    credits: false,
    autoLastmod: false,
    sitemapsPathPrefix: SITEMAP_PATH_PREFIX,
    zeroRuntime: false,
    autoI18n: false,
    sitemaps: {
      [APP_ROUTES_SITEMAP_KEY]: {
        sitemapName: `${APP_ROUTES_SITEMAP_KEY}.xml`,
        includeAppSources: false,
        exclude: ['/offline', '/share/callback'],
      },
      [BLOG_POSTS_SITEMAP_KEY]: {
        sitemapName: `${BLOG_POSTS_SITEMAP_KEY}.xml`,
        includeAppSources: false,
      },
      [QUESTIONS_SITEMAP_KEY]: {
        sitemapName: `${QUESTIONS_SITEMAP_KEY}.xml`,
        includeAppSources: false,
      },
      [BRANDS_SITEMAP_KEY]: {
        sitemapName: `${BRANDS_SITEMAP_KEY}.xml`,
        includeAppSources: false,
      },
    },
  },

  vite: {
    optimizeDeps: {
      include: [
        'jwt-decode',
        'vue-hotjar',
        'lz-string',
        'isomorphic-dompurify',
        'date-fns',
        'date-fns/locale',
      ],
    },
    plugins: [
      // One module per @mdi/js icon: the paths leave the entry chunk (GOU-4343).
      mdiIconModulesPlugin,
      styleChunks.plugin,
      ...(process.env.NODE_ENV !== 'production'
        ? [
            VueMcp(),
            VueDevTools({
              launchEditor: 'code', // Antigravity is VS Code-based
            }),
          ]
        : []),
    ],
    build: {
      // Default target of Vite 7, kept: the one of Vite 8 (Safari 16.4, Chrome 111) writes `@media (width>=960px)`,
      // which Safari 16.0 to 16.3 drops with every rule inside (GOU-4843).
      target: ['chrome107', 'edge107', 'firefox104', 'safari16.0'],
      cssMinify: 'lightningcss',
      // Per-chunk CSS, grouped into four sheets by `createStyleChunkResolver` (GOU-2849, GOU-2934).
      cssCodeSplit: true,
      chunkSizeWarningLimit: 3000,
    },
    // Client only, as the `$initial` group: the server loads its chunks from the disk.
    $client: {
      build: {
        rolldownOptions: {
          output: {
            codeSplitting: {
              groups: [
                {
                  name: (id, context) =>
                    styleChunks.chunkName(id, context) ??
                    VENDOR_CHUNK_MATCHERS.find(({ pattern }) =>
                      pattern.test(id)
                    )?.chunkName,
                },
                // Nuxt's own group, which it leaves out once an app sets `codeSplitting`. Without it, the entry is cut
                // into 80 files that every page loads before hydration (GOU-4843).
                { name: 'entry', tags: ['$initial'] },
              ],
            },
          },
        },
      },
    },
  },

  build: {
    transpile: ['vuetify'],
  },
  nitro: {
    // One primary process forks NITRO_CLUSTER_WORKERS render workers (GOU-3590): a single
    // Node process queued concurrent SSR renders. Without that variable Nitro forks one
    // worker per CPU of the host, so every environment must set it
    // (docs/operations/frontend-ssr-cluster.md).
    preset: 'node-cluster',
    publicAssets: [{ dir: 'app/public' }],
    // Cached handlers live in the `cache` mount, which is an unbounded Map in
    // memory by default: bound it so caches can never fill the heap (GOU-2093).
    storage: {
      cache: {
        driver: 'lru-cache',
        max: 1000,
        maxSize: 128 * 1024 * 1024,
      },
    },
    experimental: {
      wasm: true,
    },
  },
  image: {
    dir: fileURLToPath(new URL('./app/public', import.meta.url)),
    // Product images live on the static host (api.resource-root-path of front-api):
    // IPX only resizes remote images from allowed hosts. The beta host is listed as such, not through a
    // build variable: the release train promotes to prod the artefact built for the beta (GOU-4034).
    domains: [
      'static.nudger.fr',
      'beta.static.nudger.fr',
      ...resourceHostnames(process.env.FRONT_RESOURCE_ROOT_PATH),
    ],
    // The screen sizes predefined by `@nuxt/image`:
    screens: {
      xs: 320,
      sm: 640,
      md: 768,
      lg: 1024,
      xl: 1280,
      xxl: 1536,
      '2xl': 1536,
    },
    // IPX outputs are cached 7 days by browsers and CDNs (IPX default: 60 s, so every visit encoded
    // the images again, GOU-3395). Remote images keep the max-age of their origin when it sends one.
    ipx: {
      maxAge: 604800,
      http: { maxAge: 604800 },
    },
  },
  ssr: true, // Disable SSR if you generate a static site
  components: [
    {
      path: '~/components',
      pathPrefix: false,
    },
  ],
  // Runtime configuration for environment variables
  // These can be overridden via a .env file
  runtimeConfig: {
    // Shared token for server-to-server authentication (server-only)
    // NUXT_MACHINE_TOKEN is the canonical path on prod, but we keep MACHINE_TOKEN as fallback
    machineToken: process.env.NUXT_MACHINE_TOKEN || process.env.MACHINE_TOKEN || 'CHANGE_ME_SHARED_TOKEN',
    apiUrl: process.env.API_URL || 'http://localhost:8082',
    // Edge cache of anonymous HTML pages (GOU-2700), in seconds. Overridable at
    // runtime with NUXT_HTML_CACHE_S_MAXAGE / NUXT_HTML_CACHE_STALE_WHILE_REVALIDATE.
    htmlCache: {
      sMaxAge: 600,
      staleWhileRevalidate: 3600,
    },
    // Google OAuth client id for the confidential "Web" client (GOU-317): the code
    // exchange happens server-side with client_secret, PKCE is kept as defense in
    // depth. The client id itself is not a secret, but must match front-api's
    // front.security.google-sso.client-id (ID token audience check).
    googleOauthClientId: process.env.GOOGLE_OAUTH_CLIENT_ID || '',
    // Redirect URI registered with Google for the OAuth client. Must match
    // exactly what's configured on Google's side (e.g. http://127.0.0.1:4100/auth/google/callback).
    googleOauthRedirectUri: process.env.GOOGLE_OAUTH_REDIRECT_URI || '',
    // Client secret for the confidential "Web" OAuth client (GOU-317). Server-only:
    // never expose this under `public`.
    googleOauthClientSecret: process.env.GOOGLE_OAUTH_CLIENT_SECRET || '',
    // Runtime directory holding the weekly Metriks reports (deployed by open4goods-config).
    // Falls back to the bundled public dir during local dev when unset.
    metriksDataDir: process.env.METRIKS_DATA_DIR || '',
    // Metriks keys for the api and front-api (server only, rendered by
    // render-service-secrets.sh as NUXT_METRIKS_API_KEY and NUXT_METRIKS_FRONT_API_KEY, GOU-4574).
    metriksApiKey: '',
    metriksFrontApiKey: '',
    // api as seen from the Nuxt server (`/metriks` reads `GET /api/metriks/live`, GOU-4575): on beta and prod
    // the frontend runs with `network_mode: host` and api listens on 8081. Not a secret, overridable with
    // NUXT_METRIKS_API_URL (docs/operations/prod-service-secrets.md).
    metriksApiUrl: 'http://localhost:8081',
    // Content drafts (`draft: true` blog posts and guides) are served at their URL for review,
    // with a banner, noindex and no-store, but stay out of the listings, sitemap and RSS. Read at
    // runtime: NUXT_BLOG_SHOW_DRAFTS=true in open4goods-config's configs/beta/frontend/.env only,
    // never on prod. The guide listings come from the verticals module, which skips drafts.
    blogShowDrafts: false,
    // Category hub editorial blocks with `published: false` (content/category-hubs/) are rendered
    // for review. Read at runtime: NUXT_CATEGORY_HUBS_PREVIEW=true on beta or in dev only, never
    // on prod (GOU-2716).
    categoryHubsPreview: false,
    // Shared secret used by front-api to sign JWTs (front.security.jwt-secret /
    // FRONT_SECURITY_JWT_SECRET, same .env as front-api). Server-only: lets the
    // frontend verify the access token's signature before trusting its roles
    // claim (GOU-438), instead of decoding it without verification.
    jwtSecret: process.env.FRONT_SECURITY_JWT_SECRET || '',
    // Beta gate (GOU-3897, D2 of GOU-3820): Caddy's forward_auth calls /_beta-access/check,
    // which answers 404 while this is off. Server-only, read at runtime:
    // NUXT_BETA_ACCESS_ENABLED=true on beta only (open4goods-config), never on prod.
    // Also the only place where a read-only service session is accepted (GOU-4879, server/utils/auth.ts).
    betaAccessEnabled: false,
    // Roles of the front-api access token that open the beta, comma separated
    // (NUXT_BETA_ACCESS_ROLES). Distinct from the edit roles: one is granted without the other.
    betaAccessRoles: 'ROLE_BETA_ACCESS',
    // Extra user-agent substrings (comma separated, case-insensitive) refused on
    // /contrib/ in addition to isbot. Overridden by NUXT_AFFILIATION_BLOCKED_USER_AGENTS.
    affiliationBlockedUserAgents: '',
    // Client IPs refused on /contrib/ (GOU-2577): comma separated exact IPs or CIDR
    // prefixes, IPv4 and IPv6 (e.g. 2a01:4f8:210:1459::/64). Client IP = CF-Connecting-IP,
    // else the request IP. Overridden by NUXT_AFFILIATION_BLOCKED_IPS.
    affiliationBlockedIps: '',
    // /contrib/ only redirects requests carrying the navigation-signal cookie
    // (GOU-1184); a site Referer alone is refused (GOU-1520). Kill switch, no
    // rebuild needed: NUXT_AFFILIATION_REQUIRE_NAVIGATION_SIGNAL=false.
    affiliationRequireNavigationSignal: true,
    // Google crawlers (user-agent tokens, comma separated) that /contrib/ redirects
    // to the merchant once their IP is verified as Google's (reverse then forward
    // DNS), and that robots.txt lets into /contrib/ (GOU-4563). Overridden by
    // NUXT_AFFILIATION_VERIFIED_CRAWLERS; empty closes /contrib/ to every crawler.
    affiliationVerifiedCrawlers: 'Storebot-Google',
    // Cloudflare edge ranges: the crawler check reads CF-Connecting-IP only from a
    // peer inside them (GOU-4563). Same list as mcp-server's
    // mcp.rate-limit.cloudflare-ranges, published at https://www.cloudflare.com/ips-v4
    // and /ips-v6 (read 2026-12-19, unchanged since 2026-11-28). Override with
    // NUXT_AFFILIATION_CLOUDFLARE_RANGES (comma separated CIDR); empty never
    // trusts the header.
    affiliationCloudflareRanges: [
      '173.245.48.0/20',
      '103.21.244.0/22',
      '103.22.200.0/22',
      '103.31.4.0/22',
      '141.101.64.0/18',
      '108.162.192.0/18',
      '190.93.240.0/20',
      '188.114.96.0/20',
      '197.234.240.0/22',
      '198.41.128.0/17',
      '162.158.0.0/15',
      '104.16.0.0/13',
      '104.24.0.0/14',
      '172.64.0.0/13',
      '131.0.72.0/22',
      '2400:cb00::/32',
      '2606:4700::/32',
      '2803:f800::/32',
      '2405:b500::/32',
      '2405:8100::/32',
      '2a06:98c0::/29',
      '2c0f:f248::/32',
    ],
    staticMainPageRoutes: STATIC_MAIN_PAGE_ROUTE_NAMES,
    sitemapLocalFiles: {
      fr: [
        // blog-posts.xml and wiki-pages.xml removed: ui's SitemapGenerationService never wrote
        // real content into them (blog-posts.xml was never written at all; wiki-pages.xml was
        // always an empty urlset since no vertical or top-level wiki page mapping was ever
        // configured), so these proxy entries always 404'd or pointed at an empty file.
        // server/plugins/sitemap-blog-posts.ts now generates blog URLs directly from Nuxt Content.
        // guides.xml removed (GOU-1366): ui only writes it for guides under
        // verticals/src/main/resources/guides/default/, which holds none, so the
        // public /sitemap/fr/guides.xml answered 404. Add it back with the first guide.
        `${process.env.SITEMAP_BASE_PATH || '/opt/open4goods/sitemap'}/fr/category-pages.xml`,
        `${process.env.SITEMAP_BASE_PATH || '/opt/open4goods/sitemap'}/fr/product-pages.xml`,
      ],
    },

    // Public keys (exposed to the client side)
    public: {
      // Share (0..1) of page loads reporting Core Web Vitals to Plausible (GOU-2703)
      webVitalsSampleRate: process.env.WEB_VITALS_SAMPLE_RATE || '0.1',
      // Name of the cookie storing the JWT
      tokenCookieName: process.env.TOKEN_COOKIE_NAME || 'access_token',
      // Name of the cookie storing the refresh token
      refreshCookieName: process.env.REFRESH_COOKIE_NAME || 'refresh_token',
      // Master switch for the Google SSO login button and server routes. Must stay
      // false outside an explicitly authorized environment; defaults to disabled.
      googleSsoEnabled: process.env.GOOGLE_SSO_ENABLED === 'true',

      // Base URL of the backend API
      // Roles allowed to edit content blocks (defaults to backend role names)
      editRoles: (
        process.env.EDITOR_ROLES || 'ROLE_SITEEDITOR,XWIKIADMINGROUP'
      ).split(','),
      hcaptchaSiteKey: process.env.HCAPTCHA_SITE_KEY || '',
      // Visitor questions funnel (ADR 0023, GOU-2818). Off by default; NUXT_PUBLIC_QUESTIONS_ENABLED=true
      // on beta only, same switch as front.questions.enabled on front-api.
      questionsEnabled: false,
      // Brand pages /marques/<slug> (GOU-3433 lot 1, GOU-3475). Off by default: the page and /api/brands answer 404;
      // NUXT_PUBLIC_BRAND_PAGES_ENABLED=true on beta only, with front.brands.enabled on front-api.
      brandPagesEnabled: false,
      // "Top rated" inset after the standfirst of articles and guides (DA lot 3, GOU-4641). On by default
      // (GOU-4643); NUXT_PUBLIC_TOP_RATED_INSET_ENABLED=false hides it, flag removed once the lab check is clean.
      topRatedInsetEnabled: true,
      // Search results of the DA phase 4, lot 5a (GOU-4709): reduced banner, one-line group headers, compact list bar,
      // full width. On by default (GOU-4820); NUXT_PUBLIC_SEARCH_PAGE_V2_ENABLED=false brings the previous page back,
      // removed by 5c.
      searchPageV2Enabled: true,
      // Category and sub-category pages and /categories of the DA phase 4, lot 4 (4b GOU-4714, 4a GOU-4715). On by
      // default since GOU-4715; NUXT_PUBLIC_CATEGORY_PAGES_V2_ENABLED=false brings back the former pages, removed by 4d.
      categoryPagesV2Enabled: true,
      // Price verdict only against the shown merchant's usual price (GOU-3205). Off by default: it hides almost every
      // verdict until the history records each merchant's prices; NUXT_PUBLIC_USUAL_PRICE_MERCHANT_ONLY=true on beta.
      // Same rule as mcp.usual-price-merchant-only on the MCP server, which is on.
      usualPriceMerchantOnly: false,
      staticServer: process.env.STATIC_SERVER || 'https://static.nudger.fr',
      plausible: {
        domain: PLAUSIBLE_DOMAIN,
        apiHost: PLAUSIBLE_API_HOST,
        enabled: PLAUSIBLE_ENABLED,
        autoPageviews: true,
        autoOutboundTracking: true,
        ignoredHostnames: PLAUSIBLE_IGNORED_HOSTNAMES,
      },
      hotjar: {
        enabled: HOTJAR_ENABLED,
        mode: HOTJAR_MODE,
        siteId: HOTJAR_SITE_ID,
        snippetVersion: HOTJAR_SNIPPET_VERSION,
      },
      siteUrl: process.env.SITE_URL || 'https://nudger.fr',
      // Public Nudger MCP server shown on /assistant-ia (ADR 0022). Overridden at runtime by
      // NUXT_PUBLIC_MCP_SERVER_URL, e.g. https://beta.mcp.nudger.fr/mcp on beta.
      mcpServerUrl: 'https://mcp.nudger.fr/mcp',
    },
  },
  hooks: {
    // Nuxt 4.7 auto-imports `$fetch`, bound once to Nuxt's own client. Without that import, `$fetch` is read from
    // `globalThis` at each call: the CSRF-aware client of `app/plugins/csrf-fetch.ts`, which the unsafe calls to
    // `/api` need (contact, feedback, assistant).
    'imports:sources'(presets) {
      const index = presets.findIndex(
        preset => 'from' in preset && preset.from === '#build/fetch'
      )
      if (index !== -1) {
        presets.splice(index, 1)
      }
    },
    // The reading sheet, built by Vite before the server bundle, is written into the pages instead of linked
    // (`server/plugins/inline-stylesheets.ts`, GOU-4330): bundle it with the server, from the client output.
    'nitro:config'(nitroConfig) {
      const clientAssets = nitroConfig.publicAssets?.find(asset =>
        /[\\/]dist[\\/]client[\\/]_nuxt[\\/]?$/.test(asset?.dir ?? '')
      )
      if (clientAssets?.dir) {
        nitroConfig.serverAssets = [
          ...(nitroConfig.serverAssets ?? []),
          {
            baseName: 'inline-stylesheets',
            dir: clientAssets.dir,
            pattern: 'styles-reading.*.css',
          },
        ]
      }
    },
    // ECharts and the PDF reader are loaded on demand: never preload them in the SSR head (GOU-2711).
    // A module behind a feature flag is not prefetched on every page (GOU-4007).
    'build:manifest'(manifest) {
      stripHeavyChunkPreloads(manifest)
      stripFlaggedDynamicImports(manifest)
    },
    // Width and height of the local body images, read with sharp at build time: no layout shift
    // when they load (GOU-3379, config/content-image-dimensions.ts).
    async 'content:file:afterParse'({ content, collection }) {
      const body = content.body as { value?: unknown } | undefined
      if (!Array.isArray(body?.value)) {
        return
      }
      const slug =
        collection.name === 'blog'
          ? String(content.path ?? '').split('/').filter(Boolean).pop()
          : undefined
      if (collection.name === 'blog') {
        // Accent-free heading ids and matching toc, not MDC's slugs (GOU-3388).
        applyBlogHeadingAnchors(body as BlogDocumentBody)
      }
      await addImageDimensions(body.value, slug)
    },
    'pages:extend'(pages) {
      const normalizePath = (file?: string) => file?.split('\\').join('/')

      const wikiSourcePage = pages.find(page =>
        normalizePath(page.file)?.includes('/app/pages/cms-fullpage.vue')
      )

      if (!wikiSourcePage) {
        return
      }

      Object.entries(LOCALIZED_WIKI_PATHS).forEach(([routeName, locales]) => {
        if (
          routeName === wikiSourcePage.name ||
          pages.some(page => page.name === routeName)
        ) {
          return
        }

        const clonedPage = structuredClone(wikiSourcePage)
        const defaultLocalePath =
          locales[DEFAULT_NUXT_LOCALE]?.path ?? `/${routeName}`
        const existingAliases = Array.isArray(wikiSourcePage.alias)
          ? wikiSourcePage.alias
          : wikiSourcePage.alias
            ? [wikiSourcePage.alias]
            : []
        const localizedAliases = Object.values(locales)
          .map(config => config.path)
          .filter(path => path && path !== defaultLocalePath)

        clonedPage.name = routeName
        clonedPage.path = defaultLocalePath
        clonedPage.alias = Array.from(
          new Set([...existingAliases, ...localizedAliases])
        )

        pages.push(clonedPage)
      })
    },
  },
})
