import { expect, test, type Page } from '@playwright/test'

/**
 * Swatches with their price at the top of a phone page and price grid in its price section (GOU-5764). The product is
 * served by the stub from tests/ci/fixtures/product-smartphone.json, its variants by `withS25Variants`. In fr-BE the
 * stub sends no variants, as front-api where they are off.
 */
const PRODUCT_PATH = '/smartphones/8806095851143-galaxy-s25-smartphone'

/** Five capacities and prices of four digits (GOU-5979): `WIDE_VARIANTS` of the stub. */
const WIDE_PATH = '/smartphones/8806095999999-galaxy-s25-smartphone'

const selector = (page: Page) => page.getByTestId('product-variants')
const grid = (page: Page) => page.getByTestId('product-variant-grid')

test.use({ testIdAttribute: 'data-test' })

const waitForHydration = (page: Page) =>
  expect
    .poll(
      () =>
        page.evaluate(() => {
          const root = document.querySelector('#__nuxt') as
            | (Element & {
                __vue_app__?: { $nuxt?: { isHydrating?: boolean } }
              })
            | null
          return root?.__vue_app__?.$nuxt?.isHydrating === false
        }),
      { timeout: 15_000 }
    )
    .toBe(true)

test('the swatches and the grid are whole in the server HTML, without JavaScript', async ({
  browser,
  baseURL,
}) => {
  const context = await browser.newContext({
    baseURL,
    javaScriptEnabled: false,
  })
  const page = await context.newPage()
  expect((await page.goto(PRODUCT_PATH))?.status()).toBe(200)

  // The state of the headline offer, the second-hand one, as the buy box
  const colors = page.getByRole('navigation', { name: 'Couleur' })
  await expect(colors.getByRole('link')).toHaveCount(5)
  await expect(
    colors.getByRole('link', {
      name: /Bleu nuit ?, 128 Go, 399,00 € d'occasion/,
    })
  ).toHaveAttribute('href', /8806095852393/)
  await expect(
    colors.getByRole('link', {
      name: /Vert ?, 128 Go, sans offre d'occasion\. .*Vert, 256 Go, 470,00/,
    })
  ).toHaveAttribute('href', /8806095851150/)
  await expect(
    page.getByRole('navigation', { name: 'Capacité' }).getByRole('link')
  ).toHaveCount(3)

  await expect(grid(page).locator('tbody tr')).toHaveCount(5)
  await expect(grid(page).locator('.product-variant-link--lowest')).toHaveCount(
    3
  )
  await expect(page.locator('[data-test^="product-variant"]')).not.toHaveCount(
    0
  )
  await context.close()
})

test('nothing is added where the variants are off', async ({ request }) => {
  const html = async (host: string) =>
    (
      await request.get(PRODUCT_PATH, {
        headers: { host, 'x-forwarded-host': host },
      })
    ).text()

  expect(await html('nudger.fr')).toContain('product-variants')
  const off = await html('nudger.be')
  expect(off).toContain('Galaxy S25')
  expect(off).not.toContain('product-variant')
})

for (const width of [360, 1280]) {
  test(`one state for the swatches, the buy box and the grid, without layout shift (${width} px)`, async ({
    page,
  }) => {
    const messages: string[] = []
    page.on('console', message => {
      if (/hydrat|mismatch/i.test(message.text())) messages.push(message.text())
    })
    await page.addInitScript(() => {
      const state = window as unknown as { __cls: number }
      state.__cls = 0
      new PerformanceObserver(list => {
        for (const entry of list.getEntries() as Array<
          PerformanceEntry & { value: number }
        >) {
          state.__cls += entry.value
        }
      }).observe({ type: 'layout-shift', buffered: true })
    })
    await page.setViewportSize({ width, height: 800 })
    await page.goto(PRODUCT_PATH)
    await waitForHydration(page)
    const cls = () =>
      page.evaluate(() => (window as unknown as { __cls: number }).__cls)
    const before = await cls()

    // One choice of state at the top: the tabs of the buy box
    await expect(selector(page).getByRole('button')).toHaveCount(0)
    await expect(selector(page)).toContainText("Prix d'occasion")

    // By keyboard, before the price section is hydrated
    await page.getByRole('tab', { name: /Neuf/ }).focus()
    await page.keyboard.press('Enter')
    await expect(
      selector(page).getByRole('link', {
        name: /Bleu nuit ?, 128 Go, 469,00 € neuf/,
      })
    ).toBeVisible()
    await expect(selector(page)).not.toContainText('399,00')
    await expect(selector(page)).toContainText('Prix neuf')
    await expect(page.getByRole('tab', { name: /Neuf/ })).toHaveAttribute(
      'aria-selected',
      'true'
    )
    await page.waitForTimeout(500)
    expect((await cls()) - before).toBeLessThan(0.02)

    // The grid follows the choice made before its hydration
    await grid(page).scrollIntoViewIfNeeded()
    await expect(grid(page)).toContainText('Prix neuf')
    await expect(
      grid(page).getByRole('link', { name: /Bleu nuit, 256 Go, 525,00 € neuf/ })
    ).toHaveClass(/product-variant-link--lowest/)
    await grid(page).getByRole('button', { name: 'Occasion' }).click()
    await expect(selector(page)).toContainText('399,00')
    await expect(page.getByRole('tab', { name: /Occasion/ })).toHaveAttribute(
      'aria-selected',
      'true'
    )

    // The tabs of the buy box drive them too
    await page.getByRole('tab', { name: /Neuf/ }).click()
    await expect(selector(page)).toContainText('469,00')
    await expect(grid(page)).toContainText('Prix neuf')

    // The page never scrolls sideways
    expect(
      await page.evaluate(
        () =>
          document.documentElement.scrollWidth -
          document.documentElement.clientWidth
      )
    ).toBeLessThanOrEqual(0)
    expect(messages).toEqual([])
  })
}

for (const width of [360, 390]) {
  test(`five capacities scroll in the grid, not the page (${width} px)`, async ({
    page,
  }) => {
    await page.setViewportSize({ width, height: 800 })
    await page.goto(WIDE_PATH)
    await waitForHydration(page)
    await grid(page).scrollIntoViewIfNeeded()
    await expect(grid(page).locator('thead th')).toHaveCount(6)

    expect(
      await page.evaluate(
        () =>
          document.documentElement.scrollWidth -
          document.documentElement.clientWidth
      )
    ).toBeLessThanOrEqual(0)

    const lastPrice = grid(page).locator('tbody tr').first().locator('a').last()
    await expect(lastPrice).not.toBeInViewport()
    await grid(page)
      .locator('.product-variant-grid__scroll')
      .evaluate(zone => {
        zone.scrollLeft = zone.scrollWidth
      })
    await expect(lastPrice).toBeInViewport({ ratio: 1 })
  })
}

for (const width of [960, 1280, 1440]) {
  test(`a price of four digits is whole and clear of the link icon in the history (${width} px)`, async ({
    page,
  }) => {
    await page.setViewportSize({ width, height: 900 })
    await page.goto(WIDE_PATH)
    await waitForHydration(page)
    const links = page.locator('.product-price__history-cta')
    await expect(links).toHaveCount(2)

    for (const link of await links.all()) {
      await link.scrollIntoViewIfNeeded()
      await expect(link).toContainText(/1\s319,23\s€/)
      const { lines, isInside, isClear } = await link.evaluate(element => {
        // The text itself: it overflows its box
        const range = document.createRange()
        range.selectNodeContents(
          element.querySelector('.product-price__history-cta-price')!
        )
        const text = range.getBoundingClientRect()
        const box = element.getBoundingClientRect()
        const icon = element.lastElementChild!.getBoundingClientRect()
        return {
          lines: new Set(
            [...range.getClientRects()].map(({ top }) => Math.round(top))
          ).size,
          isInside: text.left >= box.left && text.right <= box.right,
          isClear:
            text.right <= icon.left ||
            text.top >= icon.bottom ||
            text.bottom <= icon.top,
        }
      })
      expect({ lines, isInside, isClear }).toEqual({
        lines: 1,
        isInside: true,
        isClear: true,
      })
    }
  })
}

test('the state chosen is kept on the next variant', async ({ page }) => {
  await page.goto('/smartphones/8806095852393-galaxy-s25-smartphone')
  await waitForHydration(page)
  await page.getByRole('tab', { name: /Neuf/ }).click()
  await selector(page)
    .getByRole('link', { name: /Bleu clair ?, 128 Go/ })
    .click()
  await expect(page).toHaveURL(/8806095851143/)

  await expect(
    selector(page).getByRole('link', { name: /Bleu clair ?, 128 Go/ })
  ).toHaveAttribute('aria-current', 'page')
  await expect(selector(page)).toContainText('Prix neuf')
  await expect(page.getByRole('tab', { name: /Neuf/ })).toHaveAttribute(
    'aria-selected',
    'true'
  )
})
