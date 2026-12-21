import { expect, test, type Page } from '@playwright/test'

/**
 * Search page of the DA phase 4 (lots 5a and 5b, GOU-4709, GOU-4710) on the default CI server, without
 * `NUXT_PUBLIC_SEARCH_PAGE_V2_ENABLED`: the flag is on by default since GOU-4820. front-api is answered by the
 * recorded searches of " lave-linge " (20 rated products, the cap of front-api, 910 not rated, 8 accessories)
 * and " zzqxwvk " (nothing).
 * Fails when the first product moves below the targets of GOU-4560, when the ranking criteria link leaves the
 * place under the list, when the accessories lose their one-line header, when the empty state does not give its
 * tip and the rated categories in the first screen at 390 px or loses the h1 as LCP element at 1440 px, on a CLS
 * of 0.1 or more, and on a text of the results or of the empty state under WCAG AA, light and dark.
 */
const APP_URL = `http://127.0.0.1:${process.env.CI_APP_PORT ?? 4108}`
const RESULTS_PATH = '/rechercher?q=lave-linge'
const EMPTY_PATH = '/rechercher?q=zzqxwvk'
const VIEWPORTS = [
  { width: 390, height: 844 },
  { width: 1440, height: 900 },
]
// Top of the first product card in the page (GOU-4560 targets; 301 and 341 px measured with lot 5a).
const FIRST_PRODUCT_MAX_TOP: Record<number, number> = { 390: 320, 1440: 360 }
// Rated categories of tests/ci/fixtures/category-list.json: enabled, with a home page, in their order.
const RATED_CATEGORIES = [
  '/televiseurs',
  '/fours',
  '/smartphones',
  '/lave-vaisselles',
  '/lave-linges',
  '/frigos',
  '/climatiseurs',
]

test.use({ baseURL: APP_URL })

/** Records the layout shifts and the LCP candidates from the start of the navigation. */
const observe = (page: Page) =>
  page.addInitScript(() => {
    const state = window as unknown as {
      __cls: number
      __lcp: Array<{ tag: string; className: string }>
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
          className: entry.element?.className.toString() ?? '',
        })
      }
    }).observe({ type: 'largest-contentful-paint', buffered: true })
  })

const readVitals = (page: Page) =>
  page.evaluate(() => {
    const state = window as unknown as {
      __cls: number
      __lcp: Array<{ tag: string; className: string }>
    }
    return { cls: state.__cls, lcp: state.__lcp.at(-1) }
  })

for (const viewport of VIEWPORTS) {
  test(`results: first product, ranking link under the list and one-line accessories (${viewport.width} px)`, async ({
    page,
  }) => {
    await observe(page)
    await page.setViewportSize(viewport)
    await page.goto(RESULTS_PATH, { waitUntil: 'networkidle' })

    await expect(page.locator('.search-page--v2')).toHaveCount(1)
    // 20 rated products is the cap of front-api: not a total (GOU-4710).
    await expect(page.locator('.page-banner__meta')).toHaveText(
      /^plus de 20 produits notés · 910 non notés$/
    )

    const firstTop = await page
      .locator('.search-page .list-product-card')
      .first()
      .evaluate(card => card.getBoundingClientRect().top + window.scrollY)
    expect(firstTop).toBeLessThanOrEqual(FIRST_PRODUCT_MAX_TOP[viewport.width]!)

    // The compact list bar drops the ranking criteria link (art. D111-6 C. conso): it follows the last list.
    const column = page.locator('.search-page__column').last()
    const note = column.getByTestId('results-note-ranking-link')
    await expect(note).toHaveAttribute('href', '/classement-et-referencement')
    const [listBottom, noteTop] = await Promise.all([
      column
        .locator('.list-product-grid')
        .last()
        .evaluate(grid => grid.getBoundingClientRect().bottom),
      note.evaluate(link => link.getBoundingClientRect().top),
    ])
    expect(noteTop).toBeGreaterThanOrEqual(listBottom)

    // Accessories: the compact header, title and count, without category link.
    const accessories = page.locator('[data-test="search-accessories"]')
    await expect(accessories).toHaveClass(/search-result-group--compact/)
    await expect(accessories.locator('.search-result-group__bar')).toContainText(
      'Accessoires et pièces détachées'
    )

    expect((await readVitals(page)).cls).toBeLessThan(0.1)
  })

  test(`empty state: rated categories in the first screen, h1 as LCP (${viewport.width} px)`, async ({
    page,
  }) => {
    await observe(page)
    await page.setViewportSize(viewport)
    await page.goto(EMPTY_PATH, { waitUntil: 'networkidle' })

    await expect(page.locator('h1')).toHaveText(
      'Aucun résultat pour « zzqxwvk »'
    )
    const empty = page.locator('[data-test="search-empty-state"]')
    // One tip, then the grid (GOU-4710).
    await expect(empty.locator(':scope > p')).toHaveText(
      "Vérifiez l'orthographe, essayez une marque ou une référence, ou partez d'une catégorie notée."
    )
    const grid = empty.locator('.category-illustrated-grid')
    const links = grid.locator('a')
    await expect(links).toHaveCount(RATED_CATEGORIES.length)
    expect(
      await links.evaluateAll(anchors =>
        anchors.map(anchor => anchor.getAttribute('href'))
      )
    ).toEqual(RATED_CATEGORIES)
    // The first row of the grid is in the first screen.
    const firstCardBottom = await links
      .first()
      .evaluate(link => link.getBoundingClientRect().bottom)
    expect(firstCardBottom).toBeLessThanOrEqual(viewport.height)
    for (const height of await links.evaluateAll(anchors =>
      anchors.map(anchor => anchor.getBoundingClientRect().height)
    )) {
      expect(height).toBeGreaterThanOrEqual(24)
    }

    const vitals = await readVitals(page)
    expect(vitals.cls).toBeLessThan(0.1)
    if (viewport.width === 1440) {
      // The footer text was the LCP element of the empty state (GOU-4710).
      expect(vitals.lcp).toEqual({
        tag: 'h1',
        className: expect.stringContaining('page-banner__title'),
      })
    }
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
      for (let node: Element | null = element; node; node = node.parentElement) {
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
    test(`no text under AA in the results and the empty state, ${theme} (${viewport.width} px)`, async ({
      page,
      context,
    }) => {
      await context.addCookies([
        {
          name: 'open4goods-preferred-theme',
          value: theme,
          url: APP_URL,
        },
      ])
      await page.emulateMedia({ colorScheme: theme })
      await page.setViewportSize(viewport)

      await page.goto(EMPTY_PATH, { waitUntil: 'networkidle' })
      const empty = await textsUnderAA(page, '[data-test="search-empty-state"]')
      expect(empty.failures).toEqual([])
      expect(empty.measured).toBeGreaterThan(RATED_CATEGORIES.length)

      await page.goto(RESULTS_PATH, { waitUntil: 'networkidle' })
      const headers = await textsUnderAA(
        page,
        '.search-result-group__bar, .category-results-note'
      )
      expect(headers.failures).toEqual([])
      expect(headers.measured).toBeGreaterThan(3)
    })
  }
}
