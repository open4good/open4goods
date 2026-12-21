import { expect, test } from '@playwright/test'

/**
 * White banner with a rule of the DA v1 (docs/design/bandeau-en-tete.md, choice 9 A, GOU-3887), on the
 * default CI build. Fails when a page of the scope has no banner or
 * still renders a background image, when the search banner is higher than the 213 px of the mockup at
 * 1440 px, or when a text of the banner (and, on the 404, of the content under it) is under the WCAG 2.x AA
 * threshold, in light and dark A.
 */
// The default CI server renders the DA v1 (GOU-4203).
const DESIGN_V1_URL = `http://127.0.0.1:${process.env.CI_APP_PORT ?? 4108}`
const NOT_FOUND_PATH = '/cette-page-nexiste-pas-gou4007'
const PAGES = [
  '/rechercher',
  '/rechercher?q=lave-linge',
  '/comparer',
  '/impact-score',
  '/blog',
  // Contents (GOU-4006): article, guide, CMS page, docs and the ImpactScore versions.
  '/blog/quelle-taille-de-tv-choisir-pour-son-salon',
  '/televiseurs/oled-qled-ou-led-quelle-dalle-de-tv-choisir',
  '/mentions-legales',
  '/docs/impact-score/overview',
  '/impact-score/versions',
  // Error page (GOU-4007): a 404, its search as the action of the banner.
  NOT_FOUND_PATH,
]
const VIEWPORTS = [
  { width: 390, height: 844 },
  { width: 1440, height: 900 },
]
const SEARCH_BANNER_MAX_HEIGHT = 213
// Without a query, measured with the v1 title on two lines in the 1 200 px page column (GOU-4010). The v2 title,
// on by default since GOU-4820, takes one line: 209 px.
const SEARCH_NO_QUERY_BANNER_MAX_HEIGHT = 259

test.use({ baseURL: DESIGN_V1_URL })

for (const theme of ['light', 'dark'] as const) {
  for (const viewport of VIEWPORTS) {
    for (const path of PAGES) {
      test(`${path} has the white banner with a rule (${theme}, ${viewport.width} px)`, async ({
        page,
        context,
      }) => {
        await context.addCookies([
          {
            name: 'open4goods-preferred-theme',
            value: theme,
            url: DESIGN_V1_URL,
          },
        ])
        await page.setViewportSize(viewport)
        await page.goto(path, { waitUntil: 'networkidle' })

        const banner = page.getByTestId('page-banner')
        await expect(banner).toHaveCount(1)
        await expect(banner).toHaveClass(/page-banner--plain/)
        await expect(banner.locator('h1')).toHaveCount(1)
        await expect(page.locator('h1:visible')).toHaveCount(1)

        // Every crumb, "Accueil" first, is a 24 px target at least (WCAG 2.5.8, GOU-4713).
        const crumbHeights = await banner
          .locator('.category-navigation-breadcrumbs__link')
          .evaluateAll(links =>
            links.map(link => link.getBoundingClientRect().height)
          )
        if (path !== NOT_FOUND_PATH) {
          expect(crumbHeights.length).toBeGreaterThan(1)
        }
        for (const height of crumbHeights) {
          expect(height).toBeGreaterThanOrEqual(24)
        }

        const box = await banner.boundingBox()
        if (path.startsWith('/rechercher')) {
          // Without a query, the catalogue counts of the stats fixture; with one, the counts of its results
          // (search v2, on by default since GOU-4820).
          await expect(banner.locator('.page-banner__meta')).toContainText(
            path === '/rechercher' ? /11\s876/ : /910 non notés/
          )
        }
        // The 213 px of bandeau-en-tete.md are measured on the " lave-linge " search (GOU-4010).
        if (path === '/rechercher?q=lave-linge' && viewport.width === 1440) {
          expect(box!.height).toBeLessThanOrEqual(SEARCH_BANNER_MAX_HEIGHT)
        }
        if (path === '/rechercher' && viewport.width === 1440) {
          expect(box!.height).toBeLessThanOrEqual(
            SEARCH_NO_QUERY_BANNER_MAX_HEIGHT
          )
        }

        // Every visible text of the banner (WCAG 2.x), its colour blended with its alpha and the opacity of
        // the nodes up to its first fill, over its translucent fills composited down to the first opaque one.
        // On the 404, the content under the banner too: category chips and buttons (GOU-4141).
        const scope =
          path === NOT_FOUND_PATH
            ? page.locator('[data-testid="page-banner"], .error-page-v1')
            : banner
        if (path === NOT_FOUND_PATH) {
          await expect(scope).toHaveCount(2)
        }
        const failures = await scope.evaluateAll(roots => {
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
              .map(s =>
                s <= 0.03928 ? s / 12.92 : ((s + 0.055) / 1.055) ** 2.4
              )
              .reduce((sum, c, i) => sum + c * [0.2126, 0.7152, 0.0722][i]!, 0)
          const result: string[] = []
          for (const element of roots.flatMap(root => [
            root,
            ...root.querySelectorAll('*'),
          ])) {
            const style = getComputedStyle(element)
            const text = [...element.childNodes]
              .filter(node => node.nodeType === Node.TEXT_NODE)
              .map(node => node.textContent?.trim())
              .join('')
            if (
              !text ||
              !element.getClientRects().length ||
              style.visibility === 'hidden'
            ) {
              continue
            }
            const fg = rgba(style.color)
            const fills: Array<ReturnType<typeof rgba>> = []
            for (
              let node: Element | null = element;
              node && (fills.at(-1)?.a ?? 0) <= 0.99;
              node = node.parentElement
            ) {
              const fill = rgba(getComputedStyle(node).backgroundColor)
              fg.a *=
                fills.length || fill.a > 0
                  ? 1
                  : Number(getComputedStyle(node).opacity)
              if (fill.a > 0) fills.push(fill)
            }
            const bg = fills.reduceRight(
              (under, fill) => mix(fill.rgb, under, fill.a),
              [255, 255, 255]
            )
            const [high, low] = [
              luminance(mix(fg.rgb, bg, fg.a)),
              luminance(bg),
            ].sort((x, y) => y - x)
            const ratio = (high! + 0.05) / (low! + 0.05)
            const size = parseFloat(style.fontSize)
            const large =
              size >= 24 || (size >= 18.66 && Number(style.fontWeight) >= 700)
            if (fg.a > 0 && ratio < (large ? 3 : 4.5)) {
              result.push(
                `${element.className || element.tagName} "${text.slice(0, 40)}" ${ratio.toFixed(2)}:1`
              )
            }
          }
          return result
        })
        expect(failures).toEqual([])
      })
    }
  }
}

/**
 * Page column of the banner (GOU-4010): its background and rule span the window, its content sits on the
 * content edge of the page column (1 200 px, 16 px gutter), 136 px at 1440 px. Under 1 216 px
 * the banner padding still sets the edge, as before: 16 px, then 24 px from 960 px. The category content (filters,
 * grid) shares the column (GOU-4020), as the content container of the PageHeader and ImpactScore pages
 * (`.page-column`) from 1145 px, Vuetify's lg breakpoint (GOU-4021). Two pages are full width (choice B of
 * GOU-4593): the category page v2 (GOU-4714, on by default since GOU-4715) and the search page v2 (on by default
 * since GOU-4820); their edge is the banner padding at every width. Fails when a block of the banner, or from
 * 1 216 px the content of the page, is more than 1 px off that edge, or when the page scrolls sideways.
 */
const COLUMN_WIDTH = 1200
const COLUMN_GUTTER = 16
const ALIGNMENT_PAGES = [
  '/televiseurs',
  '/rechercher?q=lave-linge',
  '/comparer',
  '/impact-score',
  '/blog',
  '/contact',
]
// Fluid content, no page column: comparison table.
const FLUID_CONTENT_PAGES = ['/comparer']
// Full width: the page column is the window (`--layout-content-max-width: 100vw`). Category page v2 (GOU-4715)
// and search page v2 (GOU-4820).
const FULL_WIDTH_PAGES = ['/televiseurs', '/rechercher?q=lave-linge']
const BANNER_BLOCKS = [
  '.page-banner__breadcrumbs .category-navigation-breadcrumbs__link',
  '.page-banner__title',
  '.page-banner__meta',
  '.page-banner__intro',
  // The one action: the sub-category chips of the category banner, or the action slot.
  '.page-banner__chip',
  '.page-banner__action > *',
]
const paddingEdge = (width: number) => (width >= 960 ? 24 : 16)
const contentEdge = (width: number, fullWidth = false) =>
  fullWidth
    ? paddingEdge(width)
    : Math.max(paddingEdge(width), (width - COLUMN_WIDTH) / 2 + COLUMN_GUTTER)

for (const width of [360, 960, 1440]) {
  for (const path of ALIGNMENT_PAGES) {
    test(`${path} lines the banner content up on the page column (${width} px)`, async ({
      page,
    }) => {
      await page.setViewportSize({ width, height: 900 })
      await page.goto(path, { waitUntil: 'networkidle' })

      const layout = await page.evaluate(blocks => {
        const banner = document.querySelector<HTMLElement>('.page-banner')!
        const results = document.querySelector<HTMLElement>(
          '.search-page__results, .category-page__container, .page-column'
        )
        return {
          viewport: document.documentElement.clientWidth,
          overflow:
            document.documentElement.scrollWidth -
            document.documentElement.clientWidth,
          banner: banner.getBoundingClientRect().toJSON(),
          blocks: blocks.flatMap(selector => {
            const element = banner.querySelector(selector)
            return element
              ? [{ selector, left: element.getBoundingClientRect().left }]
              : []
          }),
          results: results
            ? results.getBoundingClientRect().left +
              parseFloat(getComputedStyle(results).paddingLeft)
            : null,
        }
      }, BANNER_BLOCKS)

      expect(layout.overflow).toBeLessThanOrEqual(0)
      expect(layout.banner.left).toBe(0)
      expect(layout.banner.width).toBe(layout.viewport)
      expect(layout.blocks.map(block => block.selector)).toEqual(
        expect.arrayContaining(
          path === '/televiseurs'
            ? [...BANNER_BLOCKS.slice(0, 2), '.page-banner__chip']
            : BANNER_BLOCKS.slice(0, 2)
        )
      )
      const edge = contentEdge(layout.viewport, FULL_WIDTH_PAGES.includes(path))
      for (const block of layout.blocks) {
        expect(
          Math.abs(block.left - edge),
          `${block.selector} at ${block.left} px`
        ).toBeLessThanOrEqual(1)
      }
      if (!FLUID_CONTENT_PAGES.includes(path)) {
        expect(layout.results, 'page content container').not.toBeNull()
      }
      if (layout.results !== null && layout.viewport >= 1216) {
        expect(Math.abs(layout.results - edge)).toBeLessThanOrEqual(1)
      }
    })
  }
}

/**
 * Wide layout of the accessibility mode (`applyAccessibilityLayout`): the containers take the window minus twice
 * the gap, the banner follows them, the category banner (GOU-4020) as the plain one (GOU-4021). Fails when the
 * title of the banner and the content edge of the page are more than 1 px apart, or when the page scrolls sideways.
 */
const WIDE_LAYOUT_PAGES = [
  '/televiseurs',
  '/rechercher?q=lave-linge',
  '/impact-score',
  '/blog',
]
for (const width of [960, 1440]) {
  for (const path of WIDE_LAYOUT_PAGES) {
    test(`${path} keeps the banner on the content edge in the wide layout (${width} px)`, async ({
      page,
    }) => {
      await page.setViewportSize({ width, height: 900 })
      await page.goto(path, { waitUntil: 'networkidle' })

      const layout = await page.evaluate(() => {
        const root = document.documentElement
        root.style.fontSize = '120%'
        root.classList.add('accessibility-layout', 'accessibility-layout--wide')
        const container = document.querySelector<HTMLElement>(
          '.search-page__results, .category-page__container, .page-column'
        )!
        return {
          overflow: root.scrollWidth - root.clientWidth,
          title: document
            .querySelector('.page-banner .page-banner__title')!
            .getBoundingClientRect().left,
          content:
            container.getBoundingClientRect().left +
            parseFloat(getComputedStyle(container).paddingLeft),
        }
      })

      expect(layout.overflow).toBeLessThanOrEqual(0)
      expect(Math.abs(layout.title - layout.content)).toBeLessThanOrEqual(1)
    })
  }
}

/**
 * List view of the category page in the page column (GOU-4073), rendered by the list card B since GOU-4362
 * (`ListProductCard`). Fails when no card renders (stubbed `/products/cards`), when a card is wider than its
 * box or its grid cell, or when a price or the compare button leaves the card or its price box: they would be cut.
 */
for (const width of [1280, 1440]) {
  test(`/televiseurs fits each list card in the page column (${width} px)`, async ({
    page,
  }) => {
    await page.setViewportSize({ width, height: 900 })
    await page.goto('/televiseurs', { waitUntil: 'networkidle' })
    const cards = page.locator('.list-product-card')
    await expect(cards.first()).toBeVisible()

    const layout = await cards.evaluateAll(elements => {
      const failures: string[] = []
      elements.forEach((card, index) => {
        const box = card.getBoundingClientRect()
        const cell = card
          .closest('.list-product-grid__cell')!
          .getBoundingClientRect()
        const outside = (inner: DOMRect, outer: DOMRect) =>
          inner.left < outer.left - 0.5 || inner.right > outer.right + 0.5
        if (card.scrollWidth > card.clientWidth) {
          failures.push(
            `card ${index}: ${card.scrollWidth - card.clientWidth} px wider than its box`
          )
        }
        if (outside(box, cell)) failures.push(`card ${index}: out of its cell`)
        for (const part of card.querySelectorAll(
          '.product-price-rows__amount, .list-product-card__compare'
        )) {
          const rect = part.getBoundingClientRect()
          const priceBox = part.closest('.product-price-rows')
          if (
            outside(rect, box) ||
            (priceBox && outside(rect, priceBox.getBoundingClientRect())) ||
            part.scrollWidth > part.clientWidth
          ) {
            failures.push(`card ${index}: ${part.className} cut`)
          }
        }
      })
      return {
        cards: elements.length,
        prices: elements.filter(card =>
          card.querySelector('.product-price-rows__amount')
        ).length,
        failures,
      }
    })

    expect(layout.cards).toBeGreaterThan(0)
    // The stubbed cards all carry a new offer: a card without its price would hide a cut.
    expect(layout.prices).toBe(layout.cards)
    expect(layout.failures).toEqual([])
  })
}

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

/**
 * Error page of the DA v1 (GOU-4007): a 404 keeps its status in SSR, its search field becomes the action of
 * the banner and the category links follow the banner. Fails when the search or the categories move, when
 * the old status card is still rendered, or when the hydrated app bar hides the title of the banner, or when the categories leave its content edge.
 */
for (const viewport of VIEWPORTS) {
  test(`a 404 puts its search in the banner and the categories under it (${viewport.width} px)`, async ({
    page,
  }) => {
    await page.setViewportSize(viewport)
    const response = await page.goto(NOT_FOUND_PATH, {
      waitUntil: 'networkidle',
    })
    expect(response?.status()).toBe(404)

    const banner = page.getByTestId('page-banner')
    await expect(banner.locator('h1')).toHaveText(
      'Nous ne trouvons pas cette page'
    )
    await expect(
      banner.locator('.page-banner__action').getByTestId('error-page-search')
    ).toHaveAttribute('action', '/rechercher')
    await expect(page.locator('.error-page__status-card')).toHaveCount(0)

    const categories = page.getByTestId('error-page-categories')
    expect(await categories.locator('a').count()).toBeGreaterThan(0)
    await expect(
      banner.locator('[data-testid="error-page-categories"]')
    ).toHaveCount(0)
    const [appBarBox, titleBox, bannerBox, categoriesBox] = await Promise.all([
      page.locator('.main-menu-app-bar').boundingBox(),
      banner.locator('h1').boundingBox(),
      banner.boundingBox(),
      categories.boundingBox(),
    ])
    expect(titleBox!.y).toBeGreaterThanOrEqual(appBarBox!.y + appBarBox!.height)
    expect(categoriesBox!.y).toBeGreaterThanOrEqual(
      bannerBox!.y + bannerBox!.height
    )
    expect(Math.abs(categoriesBox!.x - titleBox!.x)).toBeLessThanOrEqual(1)
  })
}

/**
 * Placeholder of the 404 search (GOU-4147): Vuetify dims it to 0.38 (light) and 0.5 (dark), 1.85:1 and
 * 3.29:1 in the v1 themes. Fails when the placeholder of the focused, empty field, its colour blended with its
 * alpha and opacity over the fills of the field composited down to the first opaque one, is under 4.5:1, or
 * when the placeholder shows under the label of the field before the focus.
 */
for (const theme of ['light', 'dark'] as const) {
  test(`the 404 search placeholder passes AA (${theme})`, async ({
    page,
    context,
  }) => {
    await context.addCookies([
      { name: 'open4goods-preferred-theme', value: theme, url: DESIGN_V1_URL },
    ])
    await page.goto(NOT_FOUND_PATH, { waitUntil: 'networkidle' })
    const input = page.locator(
      '[data-testid="error-page-search"] input[name="q"]'
    )
    // Before the focus the label sits in the field: Vuetify hides the placeholder under it.
    expect(
      await input.evaluate(
        element => getComputedStyle(element, '::placeholder').opacity
      )
    ).toBe('0')
    await input.click()
    await expect(input).toBeFocused()
    await expect(input).toHaveValue('')

    const { ratio, opacity } = await input.evaluate(element => {
      const rgba = (value: string) => {
        const [r = 0, g = 0, b = 0, a = 1] = (value.match(/[\d.]+/g) ?? []).map(
          Number
        )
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
        node && (fills.at(-1)?.a ?? 0) <= 0.99;
        node = node.parentElement
      ) {
        const fill = rgba(getComputedStyle(node).backgroundColor)
        if (fill.a > 0) fills.push(fill)
      }
      const bg = fills.reduceRight(
        (under, fill) => mix(fill.rgb, under, fill.a),
        [255, 255, 255]
      )
      const [high, low] = [
        luminance(mix(fg.rgb, bg, fg.a)),
        luminance(bg),
      ].sort((x, y) => y - x)
      return {
        ratio: (high! + 0.05) / (low! + 0.05),
        opacity: Number(placeholder.opacity),
      }
    })

    expect(opacity).toBe(1)
    expect(ratio).toBeGreaterThanOrEqual(4.5)
  })
}
