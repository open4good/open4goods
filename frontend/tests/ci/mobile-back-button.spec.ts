import { expect, test, type Locator, type Page } from '@playwright/test'

/**
 * The back button on a phone (GOU-5083): with the menu or a filter panel open, it closes them and the page stays;
 * the next back leaves the page. Needs a browser: the previous page and its history entries are real ones.
 */
test.use({
  viewport: { width: 390, height: 844 },
  hasTouch: true,
  // `page.route` does not see the requests of the service worker.
  serviceWorkers: 'block',
})

const ACTIVE = /v-navigation-drawer--active/
const menu = (page: Page) => page.locator('.mobile-menu-drawer')
const categoryFilters = (page: Page) =>
  page.locator('.category-page__filters-drawer')
const searchFilters = (page: Page) =>
  page.locator('.search-page__filters-drawer')

const openMenu = async (page: Page) => {
  await page.getByRole('button', { name: 'Ouvrir le menu' }).click()
  await expect(menu(page)).toHaveClass(ACTIVE)
}
const openFilters = async (page: Page, drawer: Locator) => {
  await page.getByTestId('results-toolbar-filter-button').first().click()
  await expect(drawer).toHaveClass(ACTIVE)
}

/** Home page, then another page by its link: a navigation of the app, as a visitor does. */
const homeThen = async (page: Page, path: string) => {
  await page.goto('/', { waitUntil: 'networkidle' })
  await page
    .locator(`a[href="${path}"]:visible:not(.mobile-menu-drawer a)`)
    .first()
    .click()
  await expect(page).toHaveURL(url => url.pathname === path)
  await page.waitForLoadState('networkidle')
}

const expectBackCloses = async (page: Page, drawer: Locator) => {
  const url = page.url()
  await page.evaluate(() => window.history.back())
  await expect(drawer).not.toHaveClass(ACTIVE)
  // The router puts the cancelled entry back after the drawer has closed.
  await page.waitForTimeout(500)
  expect(page.url()).toBe(url)
}
const expectBackToHome = async (page: Page) => {
  await page.evaluate(() => window.history.back())
  await expect(page).toHaveURL(url => url.pathname === '/')
  await expect(page.locator('#home-assistant')).toBeAttached()
}

test('back closes the menu, then goes to the previous page', async ({
  page,
}) => {
  await homeThen(page, '/blog')
  await openMenu(page)
  await expectBackCloses(page, menu(page))
  await expectBackToHome(page)
})

test('back closes the menu of a category, then goes to the previous page', async ({
  page,
}) => {
  await homeThen(page, '/televiseurs')
  await openMenu(page)
  await expectBackCloses(page, menu(page))
  await expect(page.locator('.category-page')).toBeVisible()
  // The category adds no entry of its own (GOU-5082).
  await expectBackToHome(page)
})

test('back closes the filters of a category and keeps the ones ticked', async ({
  page,
}) => {
  // The recorded cards carry no aggregation: two brands to tick.
  const field = 'attributes.referentielAttributes.BRAND'
  const buckets = ['LG', 'SONY'].map(key => ({ key, count: 5, missing: false }))
  const aggregations = [{ name: field, field, type: 'terms', buckets }]
  await page.route('**/api/products/cards', async route => {
    const response = await route.fetch()
    await route.fulfill({
      response,
      json: { ...(await response.json()), aggregations },
    })
  })

  await homeThen(page, '/televiseurs')
  const drawer = categoryFilters(page)
  const activeFilters = page.locator('.category-active-filters__chip')
  await openFilters(page, drawer)
  await drawer.getByRole('heading', { name: 'Marque' }).click()
  for (const [index, brand] of ['LG', 'SONY'].entries()) {
    const previousUrl = page.url()
    await drawer.getByRole('checkbox', { name: brand }).check()
    await expect(page).not.toHaveURL(previousUrl)
    await expect(activeFilters).toHaveCount(index + 1)
    // A ticked filter does not close the panel (GOU-4911).
    await expect(drawer).toHaveClass(ACTIVE)
  }
  await page.waitForLoadState('networkidle')

  await expectBackCloses(page, drawer)
  await expect(activeFilters).toHaveCount(2)
  // A `route.fetch()` still running when a test ends fails the next one (GOU-5287).
  await page.unrouteAll({ behavior: 'ignoreErrors' })
})

test('back closes the filters of the search, then goes to the previous page', async ({
  page,
}) => {
  await page.goto('/', { waitUntil: 'networkidle' })
  const field = page.locator(
    'main input[type="text"], main input[type="search"]'
  )
  await field.first().fill('lave-linge')
  await field.first().press('Enter')
  await expect(page).toHaveURL(/\/rechercher\?q=lave-linge/)
  await openFilters(page, searchFilters(page))
  await expectBackCloses(page, searchFilters(page))
  await expectBackToHome(page)
})

const CLOSINGS: Record<string, (page: Page) => Promise<void>> = {
  'the cross': page =>
    menu(page).getByRole('button', { name: 'Fermer le menu' }).click(),
  Escape: page => page.keyboard.press('Escape'),
  'the backdrop': page =>
    page
      .locator('.v-navigation-drawer__scrim')
      .click({ position: { x: 370, y: 500 } }),
}
for (const [label, close] of Object.entries(CLOSINGS)) {
  test(`a menu closed by ${label} leaves the next back alone`, async ({
    page,
  }) => {
    await homeThen(page, '/blog')
    await openMenu(page)
    await close(page)
    await expect(menu(page)).not.toHaveClass(ACTIVE)
    await expectBackToHome(page)
  })
}

test('a link of the menu opens its page and closes the menu', async ({
  page,
}) => {
  await homeThen(page, '/televiseurs')
  await openMenu(page)
  await menu(page).locator('a[href="/blog"]').click()
  await expect(page).toHaveURL(/\/blog$/)
  await expect(menu(page)).not.toHaveClass(ACTIVE)
})
