import { expect, test, type Page } from '@playwright/test'

/**
 * `/categories` of the DA phase 4, lot 4a (GOU-4715), on the default CI server (`categoryPagesV2Enabled` on by
 * default), front-api answered by `category-navigation.json` (7 rated categories). Fails when the page loses the
 * white banner, its h1 or the count of the rated categories as meta, when the grid of the rated categories does
 * not follow the banner in the vertical order or starts below the first screen, when the category search of the
 * banner stops filtering the grid, when its meta does not count what the search finds, rated or not (GOU-4833), on a
 * hydration message in the console, on a target under 24 px in the banner or the grid, on a CLS of 0.1
 * or more, when the LCP element at 1440 px is not a text of the banner, and on a text of the banner or the grid, or
 * the placeholder of the focused search, under WCAG AA, light and dark.
 */
const APP_URL = `http://127.0.0.1:${process.env.CI_APP_PORT ?? 4108}`
const PATH = '/categories'
const VIEWPORTS = [
  { width: 390, height: 844 },
  { width: 1440, height: 900 },
]
// Rated categories of tests/ci/fixtures/category-navigation.json: enabled, with a home page, in their order.
const RATED_CATEGORIES = [
  '/televiseurs',
  '/fours',
  '/smartphones',
  '/lave-vaisselles',
  '/lave-linges',
  '/frigos',
  '/climatiseurs',
]

const HYDRATION_MESSAGE = /hydrat/i

test.use({ baseURL: APP_URL })

/** Records the layout shifts and the LCP candidates from the start of the navigation. */
const observe = (page: Page) =>
  page.addInitScript(() => {
    const state = window as unknown as {
      __cls: number
      __lcp: Array<{ tag: string; inBanner: boolean }>
    }
    state.__cls = 0
    state.__lcp = []
    new PerformanceObserver(list => {
      for (const entry of list.getEntries() as Array<
        PerformanceEntry & { value: number; hadRecentInput: boolean }
      >) {
        if (!entry.hadRecentInput) state.__cls += entry.value
      }
    }).observe({ type: 'layout-shift', buffered: true })
    new PerformanceObserver(list => {
      for (const entry of list.getEntries() as Array<
        PerformanceEntry & { element: Element | null }
      >) {
        state.__lcp.push({
          tag: entry.element?.tagName.toLowerCase() ?? '',
          inBanner: Boolean(
            entry.element?.closest('[data-testid="page-banner"]')
          ),
        })
      }
    }).observe({ type: 'largest-contentful-paint', buffered: true })
  })

const readVitals = (page: Page) =>
  page.evaluate(() => {
    const state = window as unknown as {
      __cls: number
      __lcp: Array<{ tag: string; inBanner: boolean }>
    }
    return { cls: state.__cls, lcp: state.__lcp.at(-1) }
  })

const sizes = (page: Page, selector: string) =>
  page
    .locator(selector)
    .evaluateAll(elements =>
      elements.map(element => element.getBoundingClientRect().toJSON())
    )

for (const viewport of VIEWPORTS) {
  test(`banner, grid of the rated categories and category search (${viewport.width} px)`, async ({
    page,
  }) => {
    const errors: string[] = []
    page.on('pageerror', error => errors.push(error.message))
    page.on('console', message => {
      if (HYDRATION_MESSAGE.test(message.text())) errors.push(message.text())
    })
    await observe(page)
    await page.setViewportSize(viewport)
    await page.goto(PATH, { waitUntil: 'networkidle' })

    await page.waitForFunction(() => {
      const root = document.querySelector('#__nuxt') as
        | (Element & { __vue_app__?: { $nuxt?: { isHydrating?: boolean } } })
        | null
      return root?.__vue_app__?.$nuxt?.isHydrating === false
    })
    expect(errors, 'page errors and hydration messages').toEqual([])

    const banner = page.getByTestId('page-banner')
    await expect(banner).toHaveClass(/page-banner--plain/)
    await expect(page.locator('h1:visible')).toHaveCount(1)
    await expect(banner.locator('h1')).toHaveText('Catégories de produits')
    const meta = banner.locator('.page-banner__meta')
    await expect(meta).toHaveText('7 catégories notées')
    await expect(page.locator('.category-navigation-hero')).toHaveCount(0)

    const links = page.locator('[data-testid="categories-rated"] a')
    expect(
      await links.evaluateAll(anchors =>
        anchors.map(anchor => anchor.getAttribute('href'))
      )
    ).toEqual(RATED_CATEGORIES)
    // The first row of the grid starts in the first screen, "Parcourir les catégories" after the grid.
    const [first] = await sizes(page, '[data-testid="categories-rated"] a')
    expect(first!.top).toBeLessThan(viewport.height)
    const [browse] = await sizes(page, '.category-navigation-grid')
    const [rated] = await sizes(page, '[data-testid="categories-rated"]')
    expect(browse!.top).toBeGreaterThanOrEqual(rated!.bottom)

    const vitals = await readVitals(page)
    expect(vitals.cls).toBeLessThan(0.1)
    if (viewport.width === 1440) {
      // A text of the banner (the intro, measured with GOU-4715), never a card image of the grid.
      expect(vitals.lcp).toEqual({ tag: expect.any(String), inBanner: true })
      expect(vitals.lcp?.tag).not.toBe('img')
    }

    // Targets of 24 px at least: crumbs, field, grid cards, and the clear button once the field holds a term.
    const input = banner.locator('[role="search"] input')
    await input.fill('four')
    await expect(meta).toHaveText('1 catégorie trouvée')
    await expect(links).toHaveCount(1)
    await expect(links).toHaveAttribute('href', '/fours')
    for (const box of [
      ...(await sizes(page, '.page-banner__breadcrumbs a')),
      ...(await sizes(page, '[data-testid="page-banner"] input')),
      ...(await sizes(
        page,
        '[data-testid="page-banner"] .v-field__clearable .v-icon'
      )),
      ...(await sizes(page, '[data-testid="categories-rated"] a')),
    ]) {
      expect(box.width).toBeGreaterThanOrEqual(24)
      expect(box.height).toBeGreaterThanOrEqual(24)
    }

    // Found but not rated: no grid, one card under "Parcourir les catégories", counted by the meta.
    await input.fill('maison et jardin')
    await expect(meta).toHaveText('1 catégorie trouvée')
    await expect(links).toHaveCount(0)
    await expect(page.locator('.category-navigation-grid__card')).toHaveCount(1)
    await input.fill('zzqxwvk')
    await expect(meta).toHaveText('Aucune catégorie trouvée')

    await input.fill('')
    await expect(meta).toHaveText('7 catégories notées')
    await expect(links).toHaveCount(RATED_CATEGORIES.length)
  })
}

/** Texts of `scope` under WCAG 2.x AA, colour blended with its opacity over the fills down to an opaque one. */
const textsUnderAA = (page: Page, scope: string) =>
  page.locator(scope).evaluateAll(roots => {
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
    const opacity = (element: Element) => {
      let value = 1
      for (let node: Element | null = element; node; node = node.parentElement)
        value *= Number(getComputedStyle(node).opacity)
      return value
    }
    const failures: string[] = []
    let measured = 0
    for (const element of roots.flatMap(root => [
      root,
      ...root.querySelectorAll('*'),
    ])) {
      const text = [...element.childNodes]
        .filter(node => node.nodeType === Node.TEXT_NODE)
        .map(node => node.textContent?.trim())
        .join('')
      const style = getComputedStyle(element)
      if (
        !text ||
        element.getClientRects().length === 0 ||
        style.visibility === 'hidden' ||
        element.closest('svg, [aria-hidden="true"], :disabled')
      ) {
        continue
      }
      const fg = rgba(style.color)
      fg.a *= opacity(element)
      const fills: Array<ReturnType<typeof rgba>> = []
      for (
        let node: Element | null = element;
        node;
        node = node.parentElement
      ) {
        const fill = rgba(getComputedStyle(node).backgroundColor)
        if (fill.a > 0) fills.push(fill)
        if (fill.a >= 0.99) break
      }
      const background = fills.reduceRight(
        (below, fill) => mix(fill.rgb, below, fill.a),
        [255, 255, 255]
      )
      const [high, low] = [
        luminance(mix(fg.rgb, background, fg.a)),
        luminance(background),
      ].sort((x, y) => y - x)
      const ratio = (high! + 0.05) / (low! + 0.05)
      const size = parseFloat(style.fontSize)
      const large =
        size >= 24 || (size >= 18.66 && Number(style.fontWeight) >= 700)
      measured += 1
      if (ratio < (large ? 3 : 4.5)) {
        failures.push(
          `${element.tagName.toLowerCase()}.${[...element.classList].slice(0, 2).join('.')} "${text.slice(0, 40)}" ${ratio.toFixed(2)}:1`
        )
      }
    }
    return { failures, measured }
  })

for (const theme of ['light', 'dark'] as const) {
  for (const viewport of VIEWPORTS) {
    test(`no text under AA in the banner and the grid, nor in the focused search, ${theme} (${viewport.width} px)`, async ({
      page,
      context,
    }) => {
      await context.addCookies([
        { name: 'open4goods-preferred-theme', value: theme, url: APP_URL },
      ])
      await page.emulateMedia({ colorScheme: theme })
      await page.setViewportSize(viewport)
      await page.goto(PATH, { waitUntil: 'networkidle' })

      const texts = await textsUnderAA(
        page,
        '[data-testid="page-banner"], [data-testid="categories-rated"]'
      )
      expect(texts.failures).toEqual([])
      expect(texts.measured).toBeGreaterThan(RATED_CATEGORIES.length)

      // Vuetify dims the placeholder of the focused field (GOU-4147): measured on the field fill.
      const input = page.locator(
        '[data-testid="page-banner"] [role="search"] input'
      )
      await input.click()
      await expect(input).toBeFocused()
      const ratio = await input.evaluate(element => {
        const rgba = (value: string) => {
          const [r = 0, g = 0, b = 0, a = 1] = (
            value.match(/[\d.]+/g) ?? []
          ).map(Number)
          return { rgb: [r, g, b], a }
        }
        const mix = (top: number[], under: number[], a: number) =>
          top.map((c, i) => c * a + under[i]! * (1 - a))
        const luminance = (rgb: number[]) =>
          rgb
            .map(c => c / 255)
            .map(s => (s <= 0.03928 ? s / 12.92 : ((s + 0.055) / 1.055) ** 2.4))
            .reduce((sum, c, i) => sum + c * [0.2126, 0.7152, 0.0722][i]!, 0)
        const placeholder = getComputedStyle(element, '::placeholder')
        const fg = rgba(placeholder.color)
        fg.a *= Number(placeholder.opacity)
        const fills: Array<ReturnType<typeof rgba>> = []
        for (
          let node: Element | null = element;
          node;
          node = node.parentElement
        ) {
          const fill = rgba(getComputedStyle(node).backgroundColor)
          if (fill.a > 0) fills.push(fill)
          if (fill.a >= 0.99) break
        }
        const background = fills.reduceRight(
          (below, fill) => mix(fill.rgb, below, fill.a),
          [255, 255, 255]
        )
        const [high, low] = [
          luminance(mix(fg.rgb, background, fg.a)),
          luminance(background),
        ].sort((x, y) => y - x)
        return (high! + 0.05) / (low! + 0.05)
      })
      expect(ratio).toBeGreaterThanOrEqual(4.5)
    })
  }
}
