import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { expect, test, type Page } from '@playwright/test'

import { holdNavigation } from './hold-navigation'
import { CHECKS, THEME_COOKIE, type Theme } from './page-matrix-checks'

/**
 * « Affiner votre choix » column of a category (GOU-5128). The number of products of each choice is answered here: the API
 * computes it.
 */
const MOBILE_UA =
  'Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36'
const APP_URL = `http://127.0.0.1:${process.env.CI_APP_PORT ?? 4108}`
const CATEGORY = '/televiseurs'
const SUBCATEGORY = '/televiseurs/televiseur-55-pouces'
const COLLAPSED_COOKIE = 'refine-category-page-filters-collapsed'
/** A page loaded on demand, then its list: more than the 5 s of Playwright on a busy machine. */
const SLOW = 15_000

type Counts = { counts: Array<{ key: string }> }

const fixture = <T>(file: string) =>
  JSON.parse(readFileSync(join(import.meta.dirname, 'fixtures', file), 'utf8'))
    .body as T

const choice = (page: Page, key: string) =>
  page.getByTestId(`refine-choice-${key}`)
const size55 = (page: Page) => choice(page, 'size:tv_55_inches')
const budget = (page: Page) => choice(page, 'budget:price_lower_500')
const path = (page: Page) => new URL(page.url()).pathname

const answerCounts = (page: Page, empty: string[] = []) =>
  page.route('**/api/products/counts', async route => {
    const { counts } = route.request().postDataJSON() as Counts
    await route.fulfill({
      json: Object.fromEntries(
        counts.map(({ key }) => [key, empty.includes(key) ? 0 : 1234])
      ),
    })
  })

/** Opens a page and waits for the numbers: the column is then hydrated. */
const open = async (page: Page, target: string) => {
  const response = await page.goto(target)
  expect(response?.status()).toBe(200)
  await expect(
    page.getByTestId('refine-column').getByText('1 234').first()
  ).toBeVisible({ timeout: SLOW })
}

const openDrawer = async (page: Page) => {
  await page.goto(CATEGORY, { waitUntil: 'networkidle' })
  await page.getByTestId('results-toolbar-filter-button').click()
  const drawer = page.locator('.category-page__filters-drawer')
  await expect(drawer).toHaveClass(/v-navigation-drawer--active/)
  await expect(drawer.getByText('1 234').first()).toBeVisible({ timeout: SLOW })
  return drawer
}

/** Texts of the column under AA; its surfaces are plain colours. A choice without product is inactive, hence exempt. */
const textsUnderAA = (page: Page) =>
  page.evaluate(() => {
    // A theme colour can be computed as `color(srgb 0.91 0.94 0.95)`.
    const channels = (value: string) =>
      (value.match(/[\d.]+/g) ?? [])
        .map(Number)
        .map((c, i) => (value.startsWith('color(srgb') && i < 3 ? c * 255 : c))
    const luminance = (rgb: number[]) =>
      rgb
        .slice(0, 3)
        .map(c => c / 255)
        .map(s => (s <= 0.03928 ? s / 12.92 : ((s + 0.055) / 1.055) ** 2.4))
        .reduce((sum, c, i) => sum + c * [0.2126, 0.7152, 0.0722][i]!, 0)
    const failures: string[] = []
    let measured = 0
    for (const element of document.querySelectorAll<HTMLElement>(
      '.category-page__filters-header *, .refine-column *, .category-page__filters-actions *'
    )) {
      const text = [...element.childNodes]
        .filter(node => node.nodeType === Node.TEXT_NODE)
        .map(node => node.textContent?.trim())
        .join('')
      if (!text || !element.checkVisibility()) {
        continue
      }
      let node: Element | null = element
      let fill = [0, 0, 0, 0]
      while (node && (fill[3] ?? 1) < 1) {
        fill = channels(getComputedStyle(node).backgroundColor)
        node = node.parentElement
      }
      const [high, low] = [
        luminance(channels(getComputedStyle(element).color)),
        luminance(fill),
      ].sort((a, b) => b - a)
      const ratio = (high! + 0.05) / (low! + 0.05)
      measured += 1
      if (ratio < 4.5) {
        failures.push(`${text} ${ratio.toFixed(2)}:1`)
      }
    }
    return { failures, measured }
  })

const expectAA = async (page: Page) => {
  // The colours of a choice change over 120 ms.
  await page.waitForTimeout(300)
  const { failures, measured } = await textsUnderAA(page)
  expect(failures).toEqual([])
  expect(measured).toBeGreaterThan(20)
}

const setTheme = (page: Page, theme: Theme) =>
  page
    .context()
    .addCookies([{ name: THEME_COOKIE, value: theme, url: APP_URL }])

// `page.route` does not see the requests of the service worker.
test.use({ baseURL: APP_URL, serviceWorkers: 'block' })

test.describe('desktop', () => {
  test.use({ viewport: { width: 1440, height: 1200 } })

  test('the groups of the configuration replace the fast filters', async ({
    page,
  }) => {
    await answerCounts(page)
    await open(page, CATEGORY)

    const groups = await page
      .locator('[data-testid^="refine-group-"]')
      .evaluateAll(sections =>
        sections.map(section =>
          section.getAttribute('data-testid')!.replace('refine-group-', '')
        )
      )
    expect(groups).toEqual(
      fixture<{ refineGroups: Array<{ id: string }> }>(
        'category-tv.json'
      ).refineGroups.map(({ id }) => id)
    )
    await expect(page.locator('.category-page__fast-filters')).toHaveCount(0)
    await expect(page.getByRole('heading', { name: /^Taille/ })).toHaveCount(1)
    await expect(
      page.getByRole('link', { name: 'Quelle taille choisir ?' })
    ).toHaveCount(1)
  })

  test('budget, then 55 inches: each choice is kept, and one "back" undoes each', async ({
    page,
  }) => {
    await answerCounts(page)
    await open(page, CATEGORY)

    await budget(page).click()
    await expect(budget(page)).toHaveAttribute('aria-pressed', 'true')
    await expect(page).toHaveURL(/#state-/)
    const { hash } = new URL(page.url())

    // The link of the page stays bare, for a new tab and for search engines.
    await expect(size55(page)).toHaveAttribute('href', SUBCATEGORY)
    await size55(page).click()
    await expect(page).toHaveURL(`${SUBCATEGORY}${hash}`, { timeout: SLOW })
    await expect(size55(page)).toHaveAttribute('aria-current', 'page')
    await expect(budget(page)).toHaveAttribute('aria-pressed', 'true')

    await page.goBack()
    await expect(page).toHaveURL(`${CATEGORY}${hash}`)
    await expect(budget(page)).toHaveAttribute('aria-pressed', 'true')
    await expect(size55(page)).not.toHaveAttribute('aria-current')

    await page.goBack()
    await expect(page).toHaveURL(CATEGORY)
    await expect(budget(page)).toHaveAttribute('aria-pressed', 'false')
  })

  test('on a sub-category, the other groups filter in place and "all sizes" keeps them', async ({
    page,
  }) => {
    await answerCounts(page)
    await open(page, SUBCATEGORY)

    const oled = choice(page, 'panel:tv_oled')
    await oled.click()
    await expect(oled).toHaveAttribute('aria-pressed', 'true')
    expect(path(page)).toBe(SUBCATEGORY)

    await page.getByTestId('refine-all-size').click()
    await expect.poll(() => path(page), { timeout: SLOW }).toBe(CATEGORY)
    // The panel is a page of its own from the category: a link, checked.
    await expect(choice(page, 'panel:tv_oled')).toHaveAttribute(
      'aria-current',
      'true'
    )
  })

  test('Ctrl+click opens the bare address of the sub-category in a new tab', async ({
    page,
    context,
  }) => {
    await answerCounts(page)
    await open(page, CATEGORY)
    await budget(page).click()
    await expect(page).toHaveURL(/#state-/)

    const opened = context.waitForEvent('page')
    await size55(page).click({ modifiers: ['ControlOrMeta'] })
    const tab = await opened
    await tab.waitForURL(`${APP_URL}${SUBCATEGORY}`)
    expect(path(page)).toBe(CATEGORY)
  })

  test('a choice is taken and removed from the keyboard; without product it stays shown and does nothing', async ({
    page,
  }) => {
    await answerCounts(page, ['condition:OCCASION'])
    await open(page, CATEGORY)

    await budget(page).focus()
    await page.keyboard.press('Enter')
    await expect(budget(page)).toHaveAttribute('aria-pressed', 'true')
    await page.keyboard.press('Space')
    await expect(budget(page)).toHaveAttribute('aria-pressed', 'false')
    await expect(budget(page)).toBeFocused()

    const used = choice(page, 'condition:OCCASION')
    await expect(used).toHaveAttribute('aria-disabled', 'true')
    await used.focus()
    await page.keyboard.press('Enter')
    await expect(used).toHaveAttribute('aria-pressed', 'false')
  })

  test('a choice removed before its address is written stays removed', async ({
    page,
  }) => {
    await answerCounts(page)
    await open(page, CATEGORY)
    const length = await page.evaluate(() => history.length)
    const release = await holdNavigation(page)

    // The loading overlay of a long navigation takes the mouse, not the keyboard.
    await budget(page).press('Enter')
    await expect(budget(page)).toHaveAttribute('aria-pressed', 'true')
    await budget(page).press('Space')
    await expect(budget(page)).toHaveAttribute('aria-pressed', 'false')
    await expect(page).toHaveURL(CATEGORY)
    await release()

    await expect(budget(page)).toHaveAttribute('aria-pressed', 'false')
    await expect(page).toHaveURL(CATEGORY)
    expect(await page.evaluate(() => history.length)).toBe(length)
  })

  test('« Autre taille » opens the folded filter', async ({ page }) => {
    await answerCounts(page)
    await open(page, CATEGORY)
    await page.getByTestId('refine-other-size').click()
    const fold = page.getByTestId('refine-fold-DIAGONALE_POUCES')
    await expect(fold).toHaveAttribute('aria-expanded', 'true')
    await expect(fold).toBeFocused()
  })

  test('the choices stay usable when the numbers cannot be read', async ({
    page,
  }) => {
    await page.route('**/api/products/counts', route =>
      route.fulfill({ status: 503, json: {} })
    )
    const failed = page.waitForResponse('**/api/products/counts')
    await page.goto(CATEGORY)
    await failed
    await expect(page.locator('.refine-choice__count')).toHaveCount(0)
    await budget(page).click()
    await expect(budget(page)).toHaveAttribute('aria-pressed', 'true')
  })

  test('the column forgets the former collapsed state, then keeps its own', async ({
    page,
    context,
  }) => {
    await context.addCookies([
      { name: 'category-page-filters-collapsed', value: 'true', url: APP_URL },
    ])
    await answerCounts(page)
    await open(page, CATEGORY)
    const column = page.getByTestId('refine-column')
    const reopen = page.getByTestId('results-toolbar-reopen-filters')
    await expect(reopen).toHaveCount(0)

    await page.getByTestId('category-filters-collapse').click()
    await expect(column).toBeHidden()
    await expect(reopen).toBeFocused()
    expect(await context.cookies()).toContainEqual(
      expect.objectContaining({ name: COLLAPSED_COOKIE, value: 'true' })
    )

    await page.reload()
    await expect(reopen).toBeVisible()
    await expect(column).toBeHidden()

    // Hydrated: the click has its handler.
    await page.waitForLoadState('networkidle')
    await reopen.click()
    await expect(column).toBeVisible()
    await expect(page.getByTestId('category-filters-collapse')).toBeFocused()

    await page.reload()
    await expect(column).toBeVisible()
    await expect(reopen).toHaveCount(0)
  })

  test('freezers: neither sub-category nor budget, no empty group', async ({
    page,
  }) => {
    await answerCounts(page)
    await open(page, '/congelateurs')
    await expect(page.locator('[data-testid^="refine-group-"]')).toHaveCount(2)
    for (const id of ['condition', 'impactscore']) {
      await expect(
        page.getByTestId(`refine-group-${id}`).locator('.refine-choice').first()
      ).toBeVisible()
    }
  })

  for (const theme of ['light', 'dark'] as const) {
    test(`texts at AA in ${theme}, a choice made and under the pointer included`, async ({
      page,
    }) => {
      await setTheme(page, theme)
      await answerCounts(page)
      await open(page, SUBCATEGORY)
      await budget(page).click()
      await expect(budget(page)).toHaveAttribute('aria-pressed', 'true')
      await choice(page, 'impactscore:impact_low').click()
      await expectAA(page)
      await choice(page, 'panel:tv_oled').hover()
      await expectAA(page)
      if (theme === 'dark') {
        await CHECKS.darkA.run({ page } as Parameters<
          typeof CHECKS.darkA.run
        >[0])
      }
    })
  }
})

test.describe('phone', () => {
  test.use({
    viewport: { width: 390, height: 844 },
    userAgent: MOBILE_UA,
    hasTouch: true,
    isMobile: true,
  })

  test('the same column behind « Filtres », with 44 px targets', async ({
    page,
  }) => {
    await answerCounts(page)
    const drawer = await openDrawer(page)
    await expect(page.locator('#category-filters-close')).toBeFocused()

    const small = await drawer
      .locator(
        '.category-page__filters-header button, .refine-column a, .refine-column button, .category-page__filters-actions button'
      )
      .evaluateAll(targets =>
        targets
          .map(target => ({
            text: target.textContent?.trim(),
            height: target.getBoundingClientRect().height,
          }))
          .filter(({ height }) => height < 44)
      )
    expect(small).toEqual([])

    await budget(page).click()
    await expect(budget(page)).toHaveAttribute('aria-pressed', 'true')
    await drawer.getByRole('button', { name: 'Voir les produits' }).click()
    await expect(drawer).not.toHaveClass(/v-navigation-drawer--active/)
    await expect(page.locator('#category-filters-drawer')).toBeFocused()
  })

  test('a sub-category opened from the panel is on screen, choices kept', async ({
    page,
  }) => {
    await answerCounts(page)
    const drawer = await openDrawer(page)
    await budget(page).click()
    await expect(page).toHaveURL(/#state-/)
    await size55(page).click()
    await expect.poll(() => path(page), { timeout: SLOW }).toBe(SUBCATEGORY)
    expect(new URL(page.url()).hash).toMatch(/^#state-/)
    await expect(drawer).not.toHaveClass(/v-navigation-drawer--active/)
  })

  for (const theme of ['light', 'dark'] as const) {
    test(`texts of the panel at AA in ${theme}`, async ({ page }) => {
      await setTheme(page, theme)
      await answerCounts(page)
      await openDrawer(page)
      await budget(page).click()
      await expect(budget(page)).toHaveAttribute('aria-pressed', 'true')
      await expectAA(page)
    })
  }

  // The column holds those of its category only: for search engines, the footer links every one.
  test('the server HTML links every sub-category of the open categories', async ({
    request,
  }) => {
    const categories = fixture<
      Array<{
        enabled?: boolean
        verticalHomeUrl: string
        subCategories?: Array<{ slug: string }>
      }>
    >('category-list.json')
    const expected = categories
      .filter(({ enabled }) => enabled)
      .flatMap(({ verticalHomeUrl, subCategories }) =>
        (subCategories ?? []).map(({ slug }) => `/${verticalHomeUrl}/${slug}`)
      )
    expect(expected.length).toBeGreaterThanOrEqual(35)

    for (const target of [CATEGORY, '/congelateurs']) {
      const response = await request.get(target, {
        headers: { 'user-agent': MOBILE_UA },
      })
      const html = await response.text()
      expect(
        expected.filter(href => !html.includes(`href="${href}"`)),
        target
      ).toEqual([])
    }
  })
})

/** The sort shrank to 53 px beside the filter counts, label and value hidden (GOU-5646). */
test.describe('360 px, sort of a filtered list', () => {
  test.use({
    viewport: { width: 360, height: 800 },
    userAgent: MOBILE_UA,
    hasTouch: true,
    isMobile: true,
  })

  for (const keys of [
    ['budget:price_lower_500'],
    ['budget:price_lower_500', 'impactscore:impact_low', 'condition:OCCASION'],
  ]) {
    test(`${keys.length} choice(s): the sort is read and changed, nothing is cut`, async ({
      page,
    }) => {
      await answerCounts(page)
      const drawer = await openDrawer(page)
      for (const key of keys) {
        await choice(page, key).click()
        await expect(choice(page, key)).toHaveAttribute('aria-pressed', 'true')
      }
      await drawer.getByRole('button', { name: 'Voir les produits' }).click()
      await expect(drawer).not.toHaveClass(/v-navigation-drawer--active/)

      const toolbar = page.locator('.category-results-toolbar')
      const select = page.getByTestId('results-toolbar-sort-select')
      const value = select.locator('.v-select__selection-text')
      await expect(toolbar.getByText('2 252 produits')).toBeVisible()
      await expect(value).toHaveText('Impact Score (par défaut)')
      expect(
        await value.evaluate(text => text.scrollWidth - text.clientWidth)
      ).toBeLessThanOrEqual(0)
      // The badge of the button holds the number.
      await expect(
        page.getByTestId('results-toolbar-filter-button').locator('.v-badge')
      ).toBeVisible()
      await expect(
        page.getByTestId('results-toolbar-active-count')
      ).toBeHidden()

      const bar = (await toolbar.boundingBox())!
      const box = (await select.boundingBox())!
      expect(box.x).toBeGreaterThanOrEqual(bar.x)
      expect(box.x + box.width).toBeLessThanOrEqual(bar.x + bar.width)
      expect(
        await page.evaluate(
          () =>
            document.documentElement.scrollWidth -
            document.documentElement.clientWidth
        )
      ).toBeLessThanOrEqual(0)

      await select.click()
      await page.getByRole('option', { name: 'Prix', exact: true }).click()
      await expect(value).toHaveText('Prix')
    })
  }
})

/** GOU-5129: with the column, the banner of a category holds its trail, its title and one sentence. */
test.describe('reduced banner', () => {
  const FREEZERS = '/congelateurs'
  const { comparisonCriteria } = fixture<{ comparisonCriteria: string }>(
    'category-tv.json'
  )
  // The thousands separator is a no-break space, as the one before the colon.
  const plain = (text: string | null) => text?.replace(/\s+/g, ' ').trim()
  const SENTENCE = `2 252 produits : comparez ${comparisonCriteria}.`
  const sentence = (page: Page) => page.locator('.category-hero__sentence')
  const top = async (page: Page, selector: string) =>
    (await page.locator(selector).first().boundingBox())!.y
  const FIRST_PRODUCT = '.list-product-grid__cell'

  const RESERVED_PLACES = '[data-testid="results-note-reserved-places"]'

  // The approved mockup puts the first product at 334 px and 320 px, without the reserved places sentence: the
  // freezers keep the rule off in the stub, the televisions have it on (GOU-5766).
  for (const { width, first } of [
    { width: 390, first: 325 },
    { width: 1440, first: 339 },
  ]) {
    test(`the first product shows higher at ${width} px, the title stays in place on a sub-category`, async ({
      page,
    }) => {
      await page.setViewportSize({ width, height: 900 })
      await answerCounts(page)
      await page.goto(FREEZERS)
      await expect(page.locator(RESERVED_PLACES)).toHaveCount(0)
      expect(await top(page, FIRST_PRODUCT)).toBeLessThanOrEqual(first)

      await page.goto(CATEGORY)
      await expect(page.locator('.page-banner__chip')).toHaveCount(0)
      expect(plain(await sentence(page).textContent())).toBe(SENTENCE)
      // Rule on: the first product comes right under the sentence.
      const note = (await page.locator(RESERVED_PLACES).boundingBox())!
      expect(
        (await top(page, FIRST_PRODUCT)) - (note.y + note.height)
      ).toBeLessThanOrEqual(32)
      const title = await top(page, 'h1')

      await page.goto(SUBCATEGORY)
      await expect(sentence(page)).toHaveCount(0)
      await expect(page.locator('.page-banner__intro')).toBeVisible()
      await expect(page.locator('.page-banner__aside')).toBeVisible()
      expect(await top(page, 'h1')).toBe(title)
    })
  }

  test('the number is the total of the category, whatever the filters', async ({
    page,
  }) => {
    await answerCounts(page)
    await page.route('**/api/products/cards', async route => {
      const { filters } = route.request().postDataJSON() as {
        filters?: { filterGroups?: unknown[] }
      }
      const response = await route.fetch()
      const json = await response.json()
      // The list asked for on load keeps its total: "12 produits" then says that the filtered one is shown.
      if (filters?.filterGroups?.length) {
        json.products.page.totalElements = 12
      }
      await route.fulfill({ response, json })
    })
    await open(page, CATEGORY)
    await budget(page).click()
    await expect(
      page.locator('.category-results-toolbar').getByText('12 produits')
    ).toBeVisible({ timeout: SLOW })
    expect(plain(await sentence(page).textContent())).toBe(SENTENCE)
    // A `route.fetch()` still running when a test ends fails the next one (GOU-5287).
    await page.unrouteAll({ behavior: 'ignoreErrors' })
  })

  test('the server HTML holds the sentence, and the former text under the list when no block replaces it', async ({
    request,
  }) => {
    const text = (file: string) =>
      fixture<{ verticalHomeDescription: string }>(file).verticalHomeDescription
    // The markup of the page, without the payload that follows it.
    const read = async (target: string) => {
      const html = await (await request.get(target)).text()
      return html
        .slice(html.indexOf('<body'), html.lastIndexOf('</main>'))
        .replaceAll('&#39;', "'")
    }

    const tv = await read(CATEGORY)
    expect(plain(tv)).toContain(SENTENCE)
    expect(tv).toContain('class="category-hub__intro"')
    expect(tv).not.toContain('category-hub__fallback')

    const freezers = await read(FREEZERS)
    expect(plain(freezers)).toMatch(/[\d ]+ produits : comparez /)
    const former = freezers.indexOf(text('category-freezer.json').slice(0, 60))
    expect(former).toBeGreaterThan(freezers.indexOf('category-hero__sentence'))
    expect(former).toBeGreaterThan(
      freezers.lastIndexOf('list-product-grid__cell')
    )
  })

  for (const theme of ['light', 'dark'] as const) {
    test(`the sentence is at AA on both ends of the gradient in ${theme}`, async ({
      page,
    }) => {
      await setTheme(page, theme)
      await page.goto(CATEGORY)
      const ratios = await sentence(page).evaluate(element => {
        const luminance = (rgb: string) =>
          rgb
            .match(/[\d.]+/g)!
            .slice(0, 3)
            .map(value => Number(value) / 255)
            .map(c => (c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4))
            .reduce((sum, c, i) => sum + c * [0.2126, 0.7152, 0.0722][i]!, 0)
        const text = luminance(getComputedStyle(element).color)
        const banner = getComputedStyle(element.closest('.page-banner')!)
        return banner.backgroundImage.match(/rgba?\([^)]*\)/g)!.map(stop => {
          const [high, low] = [text, luminance(stop)].sort((a, b) => b - a)
          return (high! + 0.05) / (low! + 0.05)
        })
      })
      expect(ratios).toHaveLength(2)
      expect(Math.min(...ratios)).toBeGreaterThanOrEqual(4.5)
    })
  }
})

test('the server renders the column; its collapsed state is never cached', async ({
  request,
}) => {
  const read = async (cookie = '') => {
    const response = await request.get(`${APP_URL}${CATEGORY}`, {
      headers: { cookie },
    })
    const html = await response.text()
    const body = html.slice(html.indexOf('<body'), html.lastIndexOf('</main>'))
    return {
      cacheControl: response.headers()['cache-control'],
      blocks: [
        'data-testid="refine-column"',
        'category-hero__sentence',
        'category-page__fast-filters',
        'page-banner__chip',
      ].filter(block => body.includes(block)),
    }
  }
  const collapsed = 'category-page-filters-collapsed=true'

  expect((await read()).blocks).toEqual([
    'data-testid="refine-column"',
    'category-hero__sentence',
  ])
  // The cookie of the page before the column is ignored: its visitors get the public page.
  expect((await read(collapsed)).cacheControl).toMatch(/^public/)
  expect((await read(`refine-${collapsed}`)).cacheControl).toBe(
    'private, no-store'
  )
})

// 1145 px is the narrowest screen with the column, then 260 px wide at least.
for (const width of [390, 1024, 1145, 1440]) {
  test.describe(`${width} px`, () => {
    test.use({ viewport: { width, height: 900 } })

    test('nothing sticks out, nothing moves', async ({ page }) => {
      await page.addInitScript(() => {
        ;(window as unknown as { __cls: number }).__cls = 0
        new PerformanceObserver(list => {
          for (const entry of list.getEntries() as unknown as Array<{
            value: number
            hadRecentInput: boolean
          }>) {
            if (!entry.hadRecentInput) {
              ;(window as unknown as { __cls: number }).__cls += entry.value
            }
          }
        }).observe({ type: 'layout-shift', buffered: true })
        document.addEventListener('DOMContentLoaded', () => {
          ;(window as unknown as { __column: Element | null }).__column =
            document.querySelector('.refine-column')
        })
      })
      await answerCounts(page)
      await page.goto(CATEGORY, { waitUntil: 'networkidle' })
      expect(
        await page.evaluate(
          () => (window as unknown as { __cls: number }).__cls
        )
      ).toBeLessThan(0.1)

      if (width < 1145) {
        await page.getByTestId('results-toolbar-filter-button').click()
      } else {
        const surface = await page
          .locator('.category-page__filters-surface')
          .boundingBox()
        expect(surface?.width).toBeGreaterThanOrEqual(260)
        // The column of the server HTML is hydrated, not emptied and rendered again.
        expect(
          await page.evaluate(
            () =>
              (window as unknown as { __column: Element | null }).__column
                ?.isConnected
          )
        ).toBe(true)
        // The narrowest width a visitor can give the column.
        await page.addStyleTag({
          content:
            '.category-page__filters-surface { width: 260px !important; min-width: 0 !important }',
        })
      }
      await expect(page.getByTestId('refine-column')).toBeVisible()

      const outside = await page.evaluate(() => {
        const column = document.querySelector('.refine-column')!
        const { left, right } = column.getBoundingClientRect()
        // The rows and their hover background run 4 px over the text column.
        return [...column.querySelectorAll('*')]
          .filter(element => {
            const box = element.getBoundingClientRect()
            return (
              box.width > 1 && (box.left < left - 5 || box.right > right + 5)
            )
          })
          .map(element => element.className)
      })
      expect(outside).toEqual([])
      expect(
        await page.evaluate(
          () =>
            document.documentElement.scrollWidth -
            document.documentElement.clientWidth
        )
      ).toBeLessThanOrEqual(0)
    })
  })
}
