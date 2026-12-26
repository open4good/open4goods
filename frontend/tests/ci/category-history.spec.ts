import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { expect, test, type Page } from '@playwright/test'

import { CATEGORY_DEFAULT_VIEW_MODE } from '../../app/constants/category'
import { buildCategoryHash } from '../../app/utils/_category-filter-state'
import { holdNavigation } from './hold-navigation'

/**
 * Only a gesture of the visitor adds a history entry on a category (GOU-5082). The page wrote its default view and
 * sort into the address as soon as it was hydrated: Chrome skips such an entry on "back", a phone looked stuck on the
 * category, then left the site. `page.goBack()` ignores that protection of Chrome, so the witness here is
 * `history.length`: opening a category or coming back to it must leave it unchanged.
 */
const CATEGORY = '/televiseurs'
const SUBCATEGORY = '/televiseurs/televiseur-32-pouces'
const PRICE = 'price.minPrice.price'
const IMPACT = 'scores.ECOSCORE.value'
const SUBSET = 'price_lower_500'
/** Server with the « Affiner votre choix » column off (playwright.ci.config.ts). Removed with the flag. */
const FORMER_URL = `http://127.0.0.1:${process.env.CI_FORMER_APP_PORT ?? 4103}`
/** A page loaded on demand, then its list: more than the 5 s of Playwright on a busy machine. */
const SLOW = 15_000

const fixture = (file: string) =>
  JSON.parse(readFileSync(join(import.meta.dirname, 'fixtures', file), 'utf8'))
    .body
const product = fixture('product-tv.json') as { gtin: number; fullSlug: string }

type ListRequest = {
  pageNumber: number
  sort?: { sorts: Array<{ field: string; order: string }> }
  filters?: { filters?: unknown[]; filterGroups?: unknown[] }
  aggs?: unknown
}

/**
 * The list requests of the page. Only the page itself, once its sortable fields are loaded, asks for the counts
 * (`aggs`): such a request says that the entry of GOU-5082, if any, is being added.
 */
const watchListRequests = async (page: Page) => {
  const requests: ListRequest[] = []
  await page.route('**/api/products/cards', async route => {
    const body = route.request().postDataJSON() as ListRequest
    const response = await route.fetch()
    const json = await response.json()
    // A card under the first screen leads to the product of the stub.
    Object.assign(json.products.data[4], {
      gtin: product.gtin,
      fullSlug: product.fullSlug,
    })
    await route.fulfill({ response, json })
    if (body.aggs) {
      requests.push(body)
    }
  })

  return {
    last: () => requests.at(-1),
    /** Runs the action, then waits for the list it asks for and for the navigations it may start. */
    after: async (action: () => Promise<unknown>) => {
      const count = requests.length
      await action()
      await expect
        .poll(() => requests.length, { timeout: SLOW })
        .toBeGreaterThan(count)
      // The debounced request of a second state change would come within 250 ms.
      await page.waitForTimeout(400)
    },
  }
}

const historyLength = (page: Page) => page.evaluate(() => history.length)
const address = (page: Page) => {
  const { pathname, search, hash } = new URL(page.url())
  return { path: `${pathname}${search}`, hash }
}
const isFiltered = (request?: ListRequest) =>
  Boolean(
    request?.filters?.filters?.length || request?.filters?.filterGroups?.length
  )
const activeCount = (page: Page) =>
  page.getByTestId('results-toolbar-active-count')
/** Opens the « Affiner votre choix » column, in the filters panel of a phone. */
const openColumn = async (page: Page) => {
  await page.getByTestId('results-toolbar-filter-button').click()
  const drawer = page.locator('.category-page__filters-drawer')
  await expect(drawer).toHaveClass(/v-navigation-drawer--active/)
  return drawer
}
const pickSubset = async (page: Page) => {
  const drawer = await openColumn(page)
  await drawer.getByTestId(`refine-choice-budget:${SUBSET}`).click()
  await drawer.getByRole('button', { name: 'Voir les produits' }).click()
  await expect(drawer).not.toHaveClass(/v-navigation-drawer--active/)
}
const clickPage = async (page: Page, number: number, filtered: boolean) => {
  const link = page.locator(
    `.category-pagination a[href*="page=${number}"]:not([rel])`
  )
  await link.scrollIntoViewIfNeeded()
  await expect(link).toHaveAttribute(
    'href',
    filtered
      ? new RegExp(`\\?page=${number}#state-`)
      : `${CATEGORY}?page=${number}`
  )
  await link.click()
}
const openFirstProduct = async (page: Page) => {
  await page.locator(`a[href="${product.fullSlug}"]`).first().click()
  await expect(page).toHaveURL(product.fullSlug)
  await expect(
    page.locator('.product-page, .product-hero').first()
  ).toBeVisible({ timeout: SLOW })
}

test.use({
  viewport: { width: 390, height: 844 },
  userAgent:
    'Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36',
})

// A `route.fetch()` of `watchListRequests` still running when a test ends fails the next one (GOU-5287).
test.afterEach(({ page }) => page.unrouteAll({ behavior: 'ignoreErrors' }))

test('opening a category adds no history entry', async ({ page }) => {
  await page.addInitScript(() => {
    ;(window as unknown as { __openedAt: number }).__openedAt = history.length
  })
  const list = await watchListRequests(page)
  await list.after(() => page.goto(CATEGORY))
  // The real default sort, from the sortable fields of the API.
  expect(list.last()?.sort?.sorts).toEqual([{ field: IMPACT, order: 'desc' }])

  expect(await historyLength(page)).toBe(
    await page.evaluate(
      () => (window as unknown as { __openedAt: number }).__openedAt
    )
  )
  expect(address(page)).toEqual({ path: CATEGORY, hash: '' })
})

test('home, category, subcategory: each one is a single entry, and "back" adds none', async ({
  page,
}) => {
  const list = await watchListRequests(page)
  await page.goto('/')
  await page.waitForLoadState('networkidle')
  const start = await historyLength(page)

  await list.after(() =>
    page.locator(`main a[href="${CATEGORY}"]`).first().click()
  )
  expect(address(page)).toEqual({ path: CATEGORY, hash: '' })
  expect(await historyLength(page)).toBe(start + 1)

  await list.after(async () => {
    const drawer = await openColumn(page)
    await drawer.locator(`a[href="${SUBCATEGORY}"]`).click()
  })
  expect(address(page)).toEqual({ path: SUBCATEGORY, hash: '' })
  expect(await historyLength(page)).toBe(start + 2)

  await list.after(() => page.goBack())
  expect(address(page)).toEqual({ path: CATEGORY, hash: '' })
  expect(await historyLength(page)).toBe(start + 2)

  await page.goBack()
  await expect(page).toHaveURL('/')
})

test('"back" from a product finds the list at the same place', async ({
  page,
}) => {
  const list = await watchListRequests(page)
  await list.after(() => page.goto(CATEGORY))
  const length = await historyLength(page)

  // The card in the middle of the screen: the click does not scroll.
  const scrollY = await page
    .locator(`a[href="${product.fullSlug}"]`)
    .first()
    .evaluate(card => {
      card.scrollIntoView({ block: 'center', behavior: 'instant' })
      return window.scrollY
    })
  expect(scrollY).toBeGreaterThan(0)

  await openFirstProduct(page)
  await list.after(() => page.goBack())
  expect(address(page)).toEqual({ path: CATEGORY, hash: '' })
  expect(await historyLength(page)).toBe(length + 1)
  await expect
    .poll(async () =>
      Math.abs((await page.evaluate(() => window.scrollY)) - scrollY)
    )
    .toBeLessThan(5)
})

test('filter, page 2, product: "back" finds page 2 filtered, then page 1 filtered', async ({
  page,
}) => {
  const list = await watchListRequests(page)
  await list.after(() => page.goto(CATEGORY))
  const length = await historyLength(page)

  await list.after(() => pickSubset(page))
  const { hash } = address(page)
  expect(hash).toMatch(/^#state-/)
  expect(await historyLength(page)).toBe(length + 1)

  await list.after(() => clickPage(page, 2, true))
  expect(address(page)).toEqual({ path: `${CATEGORY}?page=2`, hash })
  expect(list.last()?.pageNumber).toBe(1)
  expect(isFiltered(list.last())).toBe(true)
  // A page click goes back to the top, filters or not.
  await expect.poll(() => page.evaluate(() => window.scrollY)).toBe(0)

  await openFirstProduct(page)
  await list.after(() => page.goBack())
  expect(address(page)).toEqual({ path: `${CATEGORY}?page=2`, hash })
  expect(list.last()?.pageNumber).toBe(1)
  expect(isFiltered(list.last())).toBe(true)
  await expect(activeCount(page)).toBeVisible()
  expect(await historyLength(page)).toBe(length + 3)

  await list.after(() => page.goBack())
  expect(address(page)).toEqual({ path: CATEGORY, hash })
  expect(list.last()?.pageNumber).toBe(0)
  expect(isFiltered(list.last())).toBe(true)
  await expect(activeCount(page)).toBeVisible()
  expect(await historyLength(page)).toBe(length + 3)
})

test('a filter picked on page 3 is one entry, on page 1', async ({ page }) => {
  const list = await watchListRequests(page)
  await list.after(() => page.goto(`${CATEGORY}?page=3`))
  const length = await historyLength(page)

  await list.after(() => pickSubset(page))
  expect(address(page)).toEqual({
    path: CATEGORY,
    hash: expect.stringMatching(/^#state-/),
  })
  expect(list.last()?.pageNumber).toBe(0)
  expect(await historyLength(page)).toBe(length + 1)

  await list.after(() => page.goBack())
  expect(address(page)).toEqual({ path: `${CATEGORY}?page=3`, hash: '' })
  expect(list.last()?.pageNumber).toBe(2)
  expect(isFiltered(list.last())).toBe(false)
})

test('a fast filter removed before its address is written stays removed, without entry nor scroll', async ({
  page,
}) => {
  // The fast filters are on the former page only; category-refine-column.spec.ts does the same for the column.
  const list = await watchListRequests(page)
  await list.after(() => page.goto(`${FORMER_URL}${CATEGORY}`))
  const length = await historyLength(page)
  const chip = page
    .locator('.category-fast-filters__chip', { hasText: '500' })
    .first()
  const scrollY = await chip.evaluate(element => {
    window.scrollTo({
      top: element.getBoundingClientRect().top + window.scrollY - 200,
      behavior: 'instant',
    })
    return window.scrollY
  })
  expect(scrollY).toBeGreaterThan(0)
  const release = await holdNavigation(page)

  // The loading overlay of a long navigation takes the mouse, not the keyboard.
  await chip.press('Enter')
  await expect(activeCount(page)).toBeVisible()
  await chip.press('Enter')
  await expect(activeCount(page)).toHaveCount(0)
  await release()

  await expect(activeCount(page)).toHaveCount(0)
  expect(address(page)).toEqual({ path: CATEGORY, hash: '' })
  expect(await historyLength(page)).toBe(length)
  expect(await page.evaluate(() => window.scrollY)).toBe(scrollY)

  // The next gesture is one entry again.
  await list.after(() => chip.click())
  expect(address(page).hash).toMatch(/^#state-/)
  expect(await historyLength(page)).toBe(length + 1)
})

for (const [label, state] of [
  // As the page wrote it before GOU-5082: links already shared.
  [
    'complete',
    {
      activeSubsets: [SUBSET],
      view: CATEGORY_DEFAULT_VIEW_MODE,
      sort: { sorts: [{ field: IMPACT, order: 'desc' }] },
    },
  ],
  // Guide, brand page, assistant.
  ['partial', { activeSubsets: [SUBSET] }],
  [
    'partial with a sort',
    {
      activeSubsets: [SUBSET],
      sort: { sorts: [{ field: PRICE, order: 'asc' }] },
    },
  ],
] as const) {
  test(`a ${label} link shows its list and is left as it is`, async ({
    page,
  }) => {
    const hash = buildCategoryHash(
      state as unknown as Parameters<typeof buildCategoryHash>[0]
    )
    const list = await watchListRequests(page)
    await page.goto('/')
    const length = await historyLength(page)
    await list.after(() => page.goto(`${CATEGORY}${hash}`))

    expect(address(page)).toEqual({ path: CATEGORY, hash })
    expect(await historyLength(page)).toBe(length + 1)
    expect(list.last()?.sort?.sorts).toEqual(
      'sort' in state ? state.sort.sorts : [{ field: IMPACT, order: 'desc' }]
    )
    expect(isFiltered(list.last())).toBe(true)
    await expect(activeCount(page)).toBeVisible()

    await page.goBack()
    await expect(page).toHaveURL('/')
  })
}

test('"back" undoes a sort and "clear the filters"', async ({ page }) => {
  const list = await watchListRequests(page)
  await list.after(() => page.goto(CATEGORY))
  const length = await historyLength(page)
  const sorts = () => list.last()?.sort?.sorts

  await list.after(() => pickSubset(page))
  await list.after(async () => {
    await page.getByTestId('results-toolbar-sort-select').click()
    await page.getByRole('option', { name: 'Prix' }).first().click()
  })
  expect(sorts()?.[0]?.field).toBe(PRICE)
  expect(await historyLength(page)).toBe(length + 2)

  await list.after(() =>
    page
      .getByTestId('category-active-filters')
      .getByRole('button', { name: /effacer/i })
      .click()
  )
  expect(address(page)).toEqual({ path: CATEGORY, hash: '' })
  expect(isFiltered(list.last())).toBe(false)
  expect(sorts()).toEqual([{ field: IMPACT, order: 'desc' }])
  expect(await historyLength(page)).toBe(length + 3)

  await list.after(() => page.goBack())
  expect(isFiltered(list.last())).toBe(true)
  expect(sorts()?.[0]?.field).toBe(PRICE)

  await list.after(() => page.goBack())
  expect(isFiltered(list.last())).toBe(true)
  expect(sorts()).toEqual([{ field: IMPACT, order: 'desc' }])
  expect(await historyLength(page)).toBe(length + 3)
})
