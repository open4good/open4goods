import { expect, test, type Page, type Route } from '@playwright/test'

/**
 * Automatic dark theme (GOU-3961). The server only sees the theme cookie: without it, it renders the
 * light theme. A visitor whose system is dark used to get a mixed page: the client switched the
 * Vuetify theme before hydration, `:root` and the logos went dark, the class of `.v-application` (and
 * so every surface under it) stayed light. The client now hydrates the light page, then switches the
 * whole page and stores the cookie, so the next pages are rendered dark by the server.
 *
 * Sections hydrated on scroll (`defineLazyHydratedComponent`) hydrate in the rendered theme, then
 * follow the page theme (GOU-4086), without losing the scoped styles of the page around them (GOU-4087).
 */
const COOKIE_NAME = 'open4goods-preferred-theme'
// The default CI server renders the DA v1 (GOU-4203); this one runs with NUXT_PUBLIC_DESIGN_V1_ENABLED=false.
const DESIGN_V1_OFF_URL = `http://127.0.0.1:${process.env.CI_APP_DESIGN_V1_OFF_PORT ?? 4106}`
const PAGES = ['/', '/televiseurs']
const VIEWPORTS = [
  { width: 390, height: 844 },
  { width: 1440, height: 900 },
]

const THEMES = {
  off: { light: 'v-theme--light', dark: 'v-theme--dark' },
  on: { light: 'v-theme--nudger-v1', dark: 'v-theme--dark-v1' },
} as const

// Theme class of the root, and the background variable seen by the root and by `:root`: a mixed page
// has the class of one theme and the `:root` variables of the other.
const readTheme = (page: Page) =>
  page.evaluate(() => {
    const app = document.querySelector('.v-application')!
    const variable = (element: Element) =>
      getComputedStyle(element).getPropertyValue('--v-theme-background').trim()
    return {
      classes: [...app.classList].filter(name => name.startsWith('v-theme--')),
      appBackground: variable(app),
      rootBackground: variable(document.documentElement),
    }
  })

const expectWholePage = async (page: Page, themeClass: string) => {
  await expect
    .poll(async () => (await readTheme(page)).classes)
    .toEqual([themeClass])
  const theme = await readTheme(page)
  expect(theme.appBackground).toBe(theme.rootBackground)
}

// Sections hydrated on scroll (`hydrateOnVisible`) keep the server HTML until then: the product cards of
// the alternatives section kept the light theme class once the page had switched to dark (GOU-4089).
const PRODUCT_PATH =
  '/televiseurs/8718863041000-television-philips-40pfs600912-2024'

const switchTheme = (page: Page, name: string) =>
  page.evaluate(value => {
    const app = (
      document.querySelector('#__nuxt') as Element & {
        __vue_app__: {
          config: {
            globalProperties: {
              $vuetify: { theme: { global: { name: { value: string } } } }
            }
          }
        }
      }
    ).__vue_app__
    app.config.globalProperties.$vuetify.theme.global.name.value = value
  }, name)

// Theme classes inside the alternatives section, scrolled into view so that it hydrates.
const expectAlternativesTheme = async (page: Page, themeClass: string) => {
  const section = page.locator('#alternatives')
  await section.scrollIntoViewIfNeeded()
  await expect(section.locator('.v-card').first()).toBeVisible()
  await expect
    .poll(() =>
      section.evaluate(element => [
        ...new Set(
          [element, ...element.querySelectorAll('[class*="v-theme--"]')]
            .flatMap(node => [...node.classList])
            .filter(name => name.startsWith('v-theme--'))
        ),
      ])
    )
    .toEqual([themeClass])
}

// Scope attributes (`data-v-…`) of the scoped styles that apply to an element.
const scopeIds = (page: Page, selector: string) =>
  page
    .locator(selector)
    .first()
    .evaluate(element =>
      element.getAttributeNames().filter(name => name.startsWith('data-v-'))
    )

const themeCookie = async (page: Page) =>
  (await page.context().cookies()).find(cookie => cookie.name === COOKIE_NAME)
    ?.value ?? null

// WCAG contrast of each visible category chip under the home search: computed text colour over the chip
// fills, composited down to the first opaque one.
const chipContrasts = (page: Page) =>
  page.locator('.category-badges-row__chip:visible').evaluateAll(chips => {
    // Chromium writes some computed colours as `color(srgb r g b / a)`, channels from 0 to 1.
    const rgba = (value: string) => {
      const scale = value.startsWith('color(srgb') ? 255 : 1
      const [r = 0, g = 0, b = 0, a = 1] = (value.match(/[\d.]+/g) ?? []).map(
        Number
      )
      return { rgb: [r, g, b].map(c => c * scale), a }
    }
    const mix = (top: number[], under: number[], a: number) =>
      top.map((c, i) => c * a + under[i]! * (1 - a))
    const luminance = (rgb: number[]) =>
      rgb
        .map(c => c / 255)
        .map(s => (s <= 0.03928 ? s / 12.92 : ((s + 0.055) / 1.055) ** 2.4))
        .reduce((sum, c, i) => sum + c * [0.2126, 0.7152, 0.0722][i]!, 0)

    return chips.map(chip => {
      const fills: Array<ReturnType<typeof rgba>> = []
      for (
        let node: Element | null = chip;
        node && (fills.at(-1)?.a ?? 0) <= 0.99;
        node = node.parentElement
      ) {
        const fill = rgba(getComputedStyle(node).backgroundColor)
        if (fill.a > 0) fills.push(fill)
      }
      const background = fills.reduceRight(
        (under, fill) => mix(fill.rgb, under, fill.a),
        [255, 255, 255]
      )
      const text = rgba(getComputedStyle(chip).color)
      const [high, low] = [
        luminance(mix(text.rgb, background, text.a)),
        luminance(background),
      ].sort((x, y) => y - x)
      return {
        label: chip.textContent?.trim(),
        ratio: Number(((high! + 0.05) / (low! + 0.05)).toFixed(2)),
      }
    })
  })

const underAA = (contrasts: Array<{ label?: string; ratio: number }>) =>
  contrasts.filter(({ ratio }) => ratio < 4.5)

const renderedRootClass = (html: string) =>
  /class="v-application([^"]*)"/.exec(html)?.[1] ?? ''

// The PWA service worker installs after the first page. Once active, it serves the next navigation
// itself, out of reach of `page.route`, and the server HTML is no longer seen (GOU-4080). It is not
// under test here.
test.use({ serviceWorkers: 'block' })

// Navigates and returns the HTML the server sent for the document. The body is kept from the
// intercepted fetch, not read from the browser afterwards: Chromium drops the body of a document the
// page has navigated away from, and `response.text()` after `networkidle` then fails (GOU-3995).
const gotoAndReadHtml = async (page: Page, path: string) => {
  let html: string | undefined
  const handler = async (route: Route) => {
    const request = route.request()
    if (
      html !== undefined ||
      !request.isNavigationRequest() ||
      request.frame() !== page.mainFrame()
    ) {
      return route.fallback()
    }
    const response = await route.fetch()
    html = await response.text()
    await route.fulfill({ response })
  }
  const matcher = (url: URL) => url.pathname === path
  await page.route(matcher, handler)
  try {
    const response = await page.goto(path, { waitUntil: 'networkidle' })
    if (html === undefined) {
      throw new Error(
        `The navigation to ${path} was not intercepted (from service worker: ${response?.fromServiceWorker()})`
      )
    }
    return { status: response?.status(), html }
  } finally {
    await page.unroute(matcher, handler)
  }
}

for (const [flag, baseURL] of [
  ['off', DESIGN_V1_OFF_URL],
  ['on', undefined],
] as const) {
  test.describe(`design v1 flag ${flag}`, () => {
    test.use({ baseURL })
    const themes = THEMES[flag]

    for (const path of PAGES) {
      for (const viewport of VIEWPORTS) {
        test(`dark system, no cookie: ${path} at ${viewport.width} px is dark throughout`, async ({
          page,
        }, testInfo) => {
          await page.setViewportSize(viewport)
          await page.emulateMedia({ colorScheme: 'dark' })

          const first = await gotoAndReadHtml(page, path)
          expect(first.status).toBe(200)
          // The server cannot know the system preference: the first page is rendered light.
          expect(renderedRootClass(first.html)).toContain(themes.light)
          await expectWholePage(page, themes.dark)
          expect(await themeCookie(page)).toBe('dark')
          await testInfo.attach(
            `${flag}-dark${path.replace(/\W/g, '-')}${viewport.width}`,
            {
              body: await page.screenshot(),
              contentType: 'image/png',
            }
          )

          // The cookie now gets the next page rendered dark by the server, without any switch.
          const next = await gotoAndReadHtml(page, path)
          expect(next.status).toBe(200)
          expect(renderedRootClass(next.html)).toContain(themes.dark)
          await expectWholePage(page, themes.dark)
        })
      }

      test(`light system, no cookie: ${path} stays light, no cookie stored`, async ({
        page,
      }) => {
        await page.emulateMedia({ colorScheme: 'light' })
        await page.goto(path, { waitUntil: 'networkidle' })

        await expectWholePage(page, themes.light)
        expect(await themeCookie(page)).toBeNull()
      })
    }

    // Category chips under the home search: `text-neutral-secondary` is no Vuetify class (the utility of that key
    // is `.text-text-neutral-secondary`), so "Toutes les catégories" kept the flat chip's `on-surface-variant`,
    // #000000 on #0F172A in dark (1.18:1, GOU-3989) and #EEEEEE on #F4F4F4 in light (1.05:1); the other chips
    // were `secondary`, #00A1C2 on #F4F4F4 in light (2.78:1, GOU-4135).
    for (const cookie of ['light', 'dark'] as const) {
      for (const viewport of VIEWPORTS) {
        test(`cookie ${cookie}: the category chips of the home page pass AA at ${viewport.width} px, hovered too`, async ({
          page,
          context,
        }) => {
          await context.addCookies([
            {
              name: COOKIE_NAME,
              value: cookie,
              url: baseURL ?? test.info().project.use.baseURL!,
            },
          ])
          await page.emulateMedia({ colorScheme: cookie })
          await page.setViewportSize(viewport)
          await page.goto('/', { waitUntil: 'networkidle' })
          await expectWholePage(page, themes[cookie])

          const chips = page.locator('.category-badges-row__chip:visible')
          await expect(chips.last()).toBeVisible()
          const atRest = await chipContrasts(page)
          expect(atRest.length).toBeGreaterThan(1)
          expect(underAA(atRest)).toEqual([])

          await chips.last().hover()
          await expect(chips.last()).toHaveClass(
            /category-badges-row__chip--lifted/
          )
          expect(underAA(await chipContrasts(page))).toEqual([])
        })
      }
    }

    for (const viewport of VIEWPORTS) {
      test(`dark system, no cookie: alternatives of a product page at ${viewport.width} px are dark`, async ({
        page,
      }) => {
        await page.setViewportSize(viewport)
        await page.emulateMedia({ colorScheme: 'dark' })
        await page.goto(PRODUCT_PATH, { waitUntil: 'networkidle' })

        await expectWholePage(page, themes.dark)
        await expectAlternativesTheme(page, themes.dark)
      })
    }

    test('switched before the alternatives hydrate, their cards follow both ways', async ({
      page,
    }) => {
      await page.emulateMedia({ colorScheme: 'light' })
      await page.goto(PRODUCT_PATH, { waitUntil: 'networkidle' })
      await expectWholePage(page, themes.light)

      await switchTheme(page, themes.dark.replace('v-theme--', ''))
      await expectWholePage(page, themes.dark)
      await expectAlternativesTheme(page, themes.dark)

      await switchTheme(page, themes.light.replace('v-theme--', ''))
      await expectWholePage(page, themes.light)
      await expectAlternativesTheme(page, themes.light)
    })

    test('cookie dark: alternatives are dark, then follow a switch made before they hydrate', async ({
      page,
      context,
    }) => {
      await context.addCookies([
        {
          name: COOKIE_NAME,
          value: 'dark',
          url: baseURL ?? test.info().project.use.baseURL!,
        },
      ])
      await page.emulateMedia({ colorScheme: 'light' })

      const { html } = await gotoAndReadHtml(page, PRODUCT_PATH)
      expect(renderedRootClass(html)).toContain(themes.dark)
      await expectWholePage(page, themes.dark)
      await expectAlternativesTheme(page, themes.dark)

      // Server HTML rendered dark, switched to light before the section hydrates, then back to dark.
      await page.reload({ waitUntil: 'networkidle' })
      await expectWholePage(page, themes.dark)
      await switchTheme(page, themes.light.replace('v-theme--', ''))
      await expectWholePage(page, themes.light)
      await expectAlternativesTheme(page, themes.light)

      await switchTheme(page, themes.dark.replace('v-theme--', ''))
      await expectWholePage(page, themes.dark)
      await expectAlternativesTheme(page, themes.dark)
    })

    // A section rendered through a fragment (`VThemeProvider`) loses the scope attribute of the page
    // on its root element, and with it the page styles of that root.
    test('sections hydrated late keep the scoped styles of the page on their root', async ({
      page,
    }) => {
      await page.setViewportSize({ width: 1440, height: 900 })
      await page.goto('/televiseurs', { waitUntil: 'networkidle' })

      const pageScope = await scopeIds(page, '.category-page__filters-cta')
      expect(pageScope).toHaveLength(1)
      expect(await scopeIds(page, '.category-page__assistant-cta')).toEqual(
        expect.arrayContaining(pageScope)
      )
      await expect(
        page.locator('.category-page__assistant-cta').first()
      ).not.toHaveCSS('box-shadow', 'none')
      expect(await scopeIds(page, '.category-page__pagination')).toEqual(
        expect.arrayContaining(pageScope)
      )

      const sidebarScope = await scopeIds(page, '.category-page__filters-extra')
      expect(sidebarScope).toHaveLength(1)
      expect(
        await scopeIds(page, '.category-page__documentation-block')
      ).toEqual(expect.arrayContaining(sidebarScope))
    })

    for (const [cookie, system] of [
      ['light', 'dark'],
      ['dark', 'light'],
    ] as const) {
      test(`cookie ${cookie} wins over a ${system} system`, async ({
        page,
        context,
      }) => {
        await context.addCookies([
          {
            name: COOKIE_NAME,
            value: cookie,
            url: baseURL ?? test.info().project.use.baseURL!,
          },
        ])
        await page.emulateMedia({ colorScheme: system })

        const { html } = await gotoAndReadHtml(page, '/')
        expect(renderedRootClass(html)).toContain(themes[cookie])
        await expectWholePage(page, themes[cookie])
        expect(await themeCookie(page)).toBe(cookie)
      })
    }
  })
}
