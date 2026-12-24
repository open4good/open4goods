import { devices, expect, test } from '@playwright/test'

/**
 * What only a browser on the production build shows, first checked with Nuxt 4.7 (GOU-4843): the client
 * `$fetch` of the pages, the precache of the service worker, a browser library loaded on demand.
 */
test('an unsafe $fetch of the app carries the CSRF token', async ({ page }) => {
  // The assistant of the home page has its section under the first screen: its code comes with it (GOU-4982).
  const scripts: string[] = []
  page.on('request', request => {
    if (request.resourceType() === 'script') scripts.push(request.url())
  })
  await page.goto('/', { waitUntil: 'networkidle' })
  const atLoad = scripts.length
  await expect(page.locator('#home-assistant h2')).toBeAttached()
  await expect(page.locator('.nudge-wizard')).toHaveCount(0)

  await page.locator('#home-assistant').scrollIntoViewIfNeeded()
  await expect(page.locator('#home-assistant .nudge-wizard')).toBeVisible()
  expect(scripts.length).toBeGreaterThan(atLoad)

  // The assistant posts its search with a bare `$fetch`, which must be the client of
  // `app/plugins/csrf-fetch.ts`: Nuxt's own client sends no token and the server refuses the call.
  const posted = page.waitForResponse(
    response =>
      response.request().method() === 'POST' &&
      new URL(response.url()).pathname === '/api/products/cards'
  )
  await page
    .locator('.nudge-step-category__card')
    .filter({ hasText: 'Téléviseurs' })
    .first()
    .click()

  // The first question of the category, not the last steps: they come with its detail, that the list leaves out.
  await expect(
    page.locator('#home-assistant').getByRole('heading', { level: 2 }).last()
  ).toHaveText('Budget')

  const response = await posted
  expect(response.status()).toBe(200)
  expect(await response.request().headerValue('x-csrf-token')).toBeTruthy()
})

test('the service worker fills its precache', async ({ page }) => {
  await page.goto('/blog', { waitUntil: 'load' })

  // Two entries of one file with two revisions, and Workbox drops the list: the worker is active, its cache empty.
  await expect
    .poll(
      () =>
        page.evaluate(async () => {
          const name = (await caches.keys()).find(key =>
            key.startsWith('workbox-precache')
          )
          return name ? (await (await caches.open(name)).keys()).length : 0
        }),
      { timeout: 20000 }
    )
    .toBeGreaterThan(100)
})

test('a navigation without network shows the offline page', async ({
  page,
  context,
}) => {
  await page.goto('/blog', { waitUntil: 'load' })
  // The worker claims the page once its precache is complete: only then does it answer the navigations.
  await page.waitForFunction(() => navigator.serviceWorker.controller !== null)

  await context.setOffline(true)
  await page.goto('/contact')

  await expect(page).toHaveTitle('Hors ligne | Nudger')
  await expect(page.locator('html')).toHaveAttribute('lang', 'fr')
  await expect(
    page.getByRole('heading', { level: 1, name: 'Vous êtes hors ligne' })
  ).toBeVisible()
})

test.describe('on a phone', () => {
  const { viewport, userAgent, isMobile, hasTouch } = devices['Pixel 7']
  test.use({ viewport, userAgent, isMobile, hasTouch })

  test('the barcode scanner opens', async ({ page }) => {
    await page.goto('/', { waitUntil: 'load' })
    // The button is in the server HTML: a click before the hydration is lost, `load` does not wait for it.
    await page.waitForFunction(() => {
      const root = document.querySelector('#__nuxt') as
        | (Element & { __vue_app__?: { $nuxt?: { isHydrating?: boolean } } })
        | null
      return root?.__vue_app__?.$nuxt?.isHydrating === false
    })
    await page.locator('[data-test="search-scanner-button"]').first().click()

    // No BarcodeDetector in this Chromium: the scanner of `vue-barcode-reader`.
    await expect(
      page.locator('[data-test="pwa-barcode-fallback"] video')
    ).toBeAttached()
    await expect(page.locator('[data-test="pwa-barcode-status"]')).toHaveCount(
      0
    )
  })
})
