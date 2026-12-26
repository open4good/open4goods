import { expect, test, type BrowserContext, type Page } from '@playwright/test'
import {
  CHECKS,
  expectAlternativesTheme,
  expectServerTheme,
  expectWholePage,
  gotoAndReadHtml,
  NOT_FOUND_PATH,
  PRODUCT_PATH,
  switchTheme,
  THEME_COOKIE,
  type Check,
  type CheckName,
  type Theme,
} from './page-matrix-checks'

/**
 * One sweep of the pages for the checks of the DA v1 (GOU-4809): banner, app bar corners, dark theme, automatic
 * theme. `COVERAGE` says which check covers which pages, viewports and theme states; each page x viewport x state
 * is loaded once and plays all its checks, each in its own step, in the order of `CHECKS`. A failed check does not
 * hide the next ones. To cover a page, add it to the list of a check: the load is shared by itself.
 */
const PHONE = { width: 390, height: 844 }
const DESKTOP = { width: 1440, height: 900 }
const DEFAULT = { width: 1280, height: 720 }
type Viewport = typeof PHONE
const wide = (width: number): Viewport => ({ width, height: 900 })

/** Theme cookie and system preference, both set before the server renders the page. */
const STATES = {
  'light cookie': { cookie: 'light', system: 'light', theme: 'light' },
  'dark cookie': { cookie: 'dark', system: 'light', theme: 'dark' },
  'light cookie, dark system': {
    cookie: 'light',
    system: 'dark',
    theme: 'light',
  },
  'no cookie, light system': { cookie: null, system: 'light', theme: 'light' },
  'no cookie, dark system': { cookie: null, system: 'dark', theme: 'dark' },
} as const satisfies Record<
  string,
  { cookie: Theme | null; system: Theme; theme: Theme }
>
type State = keyof typeof STATES

const GUIDE_PATH = '/televiseurs/oled-qled-ou-led-quelle-dalle-de-tv-choisir'
const ARTICLE_PATH = '/blog/quelle-taille-de-tv-choisir-pour-son-salon'
const SEARCH_PATH = '/rechercher?q=lave-linge'
// The three recorded products: two televisions, a dishwasher.
const COMPARE_PATH = '/comparer#8718863041000Vs8718863046678Vs7333394145372'
const SUBCATEGORY_PATH = '/televiseurs/televiseur-32-pouces'

const COVERAGE: Array<{
  checks: CheckName[]
  paths: string[]
  viewports: Viewport[]
  states: State[]
  waitUntil?: 'load'
}> = [
  {
    checks: ['banner'],
    paths: [
      '/rechercher',
      SEARCH_PATH,
      '/comparer',
      '/impact-score',
      '/blog',
      // Contents (GOU-4006): article, guide, CMS page, docs and the ImpactScore versions.
      ARTICLE_PATH,
      GUIDE_PATH,
      '/mentions-legales',
      '/auth/login',
      '/docs/ui/nudger-card',
      '/impact-score/versions',
      // Error page (GOU-4007): a 404, its search as the action of the banner.
      NOT_FOUND_PATH,
    ],
    viewports: [PHONE, DESKTOP],
    states: ['light cookie', 'dark cookie'],
  },
  {
    checks: ['bannerColumn'],
    paths: [
      '/televiseurs',
      SEARCH_PATH,
      '/comparer',
      '/impact-score',
      '/blog',
      '/contact',
      '/categories',
      '/mentions-legales',
      '/auth/login',
    ],
    viewports: [wide(360), wide(960), DESKTOP],
    states: ['light cookie'],
  },
  {
    checks: ['legalText'],
    paths: ['/mentions-legales'],
    viewports: [PHONE, DESKTOP],
    states: ['light cookie', 'dark cookie'],
  },
  {
    checks: ['signIn'],
    paths: ['/auth/login?redirect=/categories'],
    viewports: [PHONE, DESKTOP],
    states: ['light cookie', 'dark cookie'],
  },
  {
    // The stub serves the root navigation for any slug: only the layout is read.
    checks: ['categoryHeroColumn'],
    paths: ['/categories/maison-et-jardin'],
    viewports: [PHONE, DESKTOP],
    states: ['light cookie'],
  },
  {
    checks: ['wideLayout'],
    paths: [
      '/televiseurs',
      SEARCH_PATH,
      '/impact-score',
      '/blog',
      '/categories',
    ],
    viewports: [wide(960), DESKTOP],
    states: ['light cookie'],
  },
  {
    checks: ['listCards'],
    paths: ['/televiseurs'],
    viewports: [DESKTOP],
    states: ['light cookie'],
  },
  {
    checks: ['listCards'],
    paths: ['/televiseurs'],
    viewports: [wide(1280)],
    states: ['no cookie, light system'],
  },
  {
    checks: ['compareColumns'],
    paths: [COMPARE_PATH],
    viewports: [PHONE],
    states: ['dark cookie'],
  },
  {
    checks: ['notFoundLayout'],
    paths: [NOT_FOUND_PATH],
    viewports: [PHONE, DESKTOP],
    states: ['light cookie'],
  },
  {
    checks: ['notFoundPlaceholder'],
    paths: [NOT_FOUND_PATH],
    viewports: [DEFAULT],
    states: ['light cookie', 'dark cookie'],
  },
  {
    checks: ['appBarCorners'],
    paths: ['/', '/televiseurs', '/categories', SEARCH_PATH, GUIDE_PATH],
    viewports: [PHONE, DESKTOP],
    states: ['light cookie', 'dark cookie'],
  },
  {
    checks: ['detachedBanner'],
    paths: [ARTICLE_PATH, '/docs/ui/nudger-card', '/impact-score/versions'],
    viewports: [DEFAULT],
    states: ['no cookie, light system'],
    waitUntil: 'load',
  },
  {
    checks: ['darkA'],
    paths: [
      '/',
      '/televiseurs',
      SUBCATEGORY_PATH,
      PRODUCT_PATH,
      '/rechercher?q=tv',
      COMPARE_PATH,
      '/impact-score',
      '/blog/classe-energetique-a-a-g-etiquette-ou-impact-score',
    ],
    viewports: [PHONE, DESKTOP],
    states: ['dark cookie'],
  },
  {
    // The filtered listing covers the lazily hydrated filters sidebar (GOU-4088).
    checks: ['darkSystemHydration'],
    paths: ['/televiseurs', SUBCATEGORY_PATH, PRODUCT_PATH],
    viewports: [PHONE, DESKTOP],
    states: ['no cookie, dark system'],
  },
  {
    checks: ['alternatives'],
    paths: [PRODUCT_PATH],
    viewports: [PHONE, DESKTOP],
    states: ['no cookie, dark system'],
  },
  {
    checks: ['alternativesFit'],
    paths: [PRODUCT_PATH],
    viewports: [{ width: 360, height: 844 }, PHONE, DESKTOP, wide(1920)],
    states: ['no cookie, dark system'],
  },
  {
    // 1600 px is between two thresholds of the grid (GOU-5281).
    checks: ['partnersFit'],
    paths: ['/partenaires'],
    viewports: [PHONE, wide(768), wide(1280), DESKTOP, wide(1600), wide(1920)],
    states: ['light cookie'],
  },
  {
    checks: ['radarTooltip'],
    paths: [PRODUCT_PATH],
    viewports: [PHONE, wide(1024), DESKTOP],
    states: ['no cookie, dark system'],
  },
  {
    checks: ['darkSystem', 'nextPageDark'],
    paths: ['/', '/televiseurs'],
    viewports: [PHONE, DESKTOP],
    states: ['no cookie, dark system'],
  },
  {
    checks: ['lightSystem'],
    paths: ['/'],
    viewports: [DEFAULT],
    states: ['no cookie, light system'],
  },
  {
    checks: ['lightSystem'],
    paths: ['/televiseurs'],
    viewports: [wide(1280)],
    states: ['no cookie, light system'],
  },
  {
    checks: ['cookieWins'],
    paths: ['/'],
    viewports: [DEFAULT],
    states: ['light cookie, dark system', 'dark cookie'],
  },
  {
    // Theme button (GOU-5114). Each state chooses against the system: light on a dark one, dark on a light one.
    checks: ['themeButton'],
    paths: ['/', '/televiseurs'],
    viewports: [PHONE, DESKTOP],
    states: ['light cookie', 'no cookie, dark system'],
  },
  {
    // Its own load: on a product page, the checks of a dark system already take most of the test timeout.
    checks: ['themeButton'],
    paths: [PRODUCT_PATH],
    viewports: [PHONE, DESKTOP],
    states: ['light cookie'],
  },
  {
    // Header logo in the server HTML (GOU-4894).
    checks: ['headerLogo'],
    paths: ['/blog'],
    viewports: [PHONE, DESKTOP],
    states: ['light cookie', 'dark cookie'],
  },
  {
    checks: ['headerLogo'],
    paths: ['/'],
    viewports: [PHONE, DESKTOP],
    states: ['no cookie, dark system'],
  },
  {
    checks: ['homeCategories'],
    paths: ['/'],
    viewports: [PHONE, DESKTOP],
    states: ['light cookie', 'dark cookie'],
  },
  {
    checks: ['offlineSnackbar', 'errorToast'],
    paths: ['/'],
    viewports: [DEFAULT],
    states: ['light cookie', 'dark cookie'],
  },
  {
    checks: ['lateScopes'],
    paths: ['/televiseurs'],
    viewports: [DESKTOP],
    states: ['light cookie'],
  },
]

interface Load {
  path: string
  viewport: Viewport
  state: State
  waitUntil: 'load' | 'networkidle'
  checks: Set<CheckName>
}

const loads = new Map<string, Load>()
for (const entry of COVERAGE) {
  for (const path of entry.paths) {
    for (const viewport of entry.viewports) {
      for (const state of entry.states) {
        const title = `${path} (${state}, ${viewport.width} x ${viewport.height} px)`
        const load = loads.get(title) ?? {
          path,
          viewport,
          state,
          waitUntil: entry.waitUntil ?? 'networkidle',
          checks: new Set<CheckName>(),
        }
        entry.checks.forEach(check => load.checks.add(check))
        loads.set(title, load)
      }
    }
  }
}

const applyState = async (
  page: Page,
  context: BrowserContext,
  { cookie, system }: { cookie: Theme | null; system: Theme }
) => {
  if (cookie) {
    await context.addCookies([
      {
        name: THEME_COOKIE,
        value: cookie,
        url: test.info().project.use.baseURL!,
      },
    ])
  }
  await page.emulateMedia({ colorScheme: system })
}

// Playwright runs the tests of a file in one worker unless told otherwise.
test.describe.configure({ mode: 'parallel' })

// The PWA service worker installs after the first page. Once active, it serves the next navigation
// itself, out of reach of `page.route`, and the server HTML is no longer seen (GOU-4080). It is not
// under test here.
test.use({ serviceWorkers: 'block' })

for (const [title, load] of loads) {
  test(title, async ({ page, context }) => {
    const { path, viewport, state, waitUntil } = load
    const checks = (Object.entries(CHECKS) as Array<[CheckName, Check]>)
      .filter(([name]) => load.checks.has(name))
      .map(([, check]) => check)
    await applyState(page, context, STATES[state])
    await page.setViewportSize(viewport)
    const visit = {
      page,
      path,
      width: viewport.width,
      theme: STATES[state].theme,
      serverTheme: STATES[state].cookie ?? 'light',
      ...(checks.some(check => check.readsHtml)
        ? await gotoAndReadHtml(page, path)
        : {
            status: (await page.goto(path, { waitUntil }))?.status(),
            html: '',
          }),
    }

    const failures: Array<{ title: string; error: Error }> = []
    for (const check of checks) {
      try {
        await test.step(check.title, () => check.run(visit))
      } catch (error) {
        failures.push({ title: check.title, error: error as Error })
      }
    }
    if (failures.length) {
      throw new Error(
        failures
          .map(({ title, error }) => `[${title}]\n${error.stack}`)
          .join('\n\n')
      )
    }
  })
}

test('switched before the alternatives hydrate, their cards follow both ways', async ({
  page,
  context,
}) => {
  await applyState(page, context, STATES['no cookie, light system'])
  await page.goto(PRODUCT_PATH, { waitUntil: 'networkidle' })
  await expectWholePage(page, 'light')

  await switchTheme(page, 'dark')
  await expectWholePage(page, 'dark')
  await expectAlternativesTheme(page, 'dark')

  await switchTheme(page, 'light')
  await expectWholePage(page, 'light')
  await expectAlternativesTheme(page, 'light')
})

test('cookie dark: alternatives are dark, then follow a switch made before they hydrate', async ({
  page,
  context,
}) => {
  await applyState(page, context, STATES['dark cookie'])

  const { html } = await gotoAndReadHtml(page, PRODUCT_PATH)
  expectServerTheme(html, 'dark')
  await expectWholePage(page, 'dark')
  await expectAlternativesTheme(page, 'dark')

  // Server HTML rendered dark, switched to light before the section hydrates, then back to dark.
  await page.reload({ waitUntil: 'networkidle' })
  await expectWholePage(page, 'dark')
  await switchTheme(page, 'light')
  await expectWholePage(page, 'light')
  await expectAlternativesTheme(page, 'light')

  await switchTheme(page, 'dark')
  await expectWholePage(page, 'dark')
  await expectAlternativesTheme(page, 'dark')
})

/**
 * The edge cache shares one HTML between the visitors without cookie and those who chose the light theme: it cannot
 * tell them apart (GOU-5114). Only a dark cookie, never shared, may change the page.
 */
test('the server HTML is the same without cookie and with a light one', async ({
  request,
}) => {
  const read = async (theme?: Theme) => {
    const response = await request.get('/blog', {
      headers: theme ? { Cookie: `${THEME_COOKIE}=${theme}` } : {},
    })
    expect(response.status()).toBe(200)
    return response.text()
  }
  const colours = (html: string) =>
    [...html.matchAll(/<meta name="theme-color"[^>]*>/g)].map(([tag]) => tag)
  const tag = (colour: string, scheme: Theme) =>
    `<meta name="theme-color" content="${colour}" media="(prefers-color-scheme: ${scheme})">`

  const shared = await read()
  expect(await read('light')).toBe(shared)
  expect(colours(shared)).toEqual([
    tag('#00DE9F', 'light'),
    tag('#16232A', 'dark'),
  ])
  expect(shared).toContain('aria-label="Passer au thème sombre"')

  const dark = await read('dark')
  expect(colours(dark)).toEqual([
    tag('#16232A', 'light'),
    tag('#16232A', 'dark'),
  ])
  expect(dark).toContain('aria-label="Passer au thème clair"')
})

/**
 * Error page of the DA v1 without JS (GOU-4007): the server HTML of a 404 has its status, and the title and
 * the search field in the banner. Fails when the v1 page renders only on the client.
 */
test('a 404 renders its banner and its search in the server HTML', async ({
  request,
}) => {
  const response = await request.get(NOT_FOUND_PATH, {
    headers: { Accept: 'text/html' },
  })
  expect(response.status()).toBe(404)

  const html = await response.text()
  const bannerStart = html.indexOf('data-testid="page-banner"')
  const bannerEnd = html.indexOf('data-testid="error-page-categories"')
  expect(bannerStart).toBeGreaterThan(-1)
  expect(bannerEnd).toBeGreaterThan(bannerStart)
  const banner = html.slice(bannerStart, bannerEnd)
  expect(banner).toMatch(/<h1[^>]*>\s*Nous ne trouvons pas cette page\s*<\/h1>/)
  expect(banner).toContain('data-testid="error-page-search"')
  expect(banner).toMatch(/<input[^>]*name="q"/)
})
