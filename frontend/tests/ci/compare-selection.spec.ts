import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { expect, test, type Page } from '@playwright/test'

/**
 * The compare list lives in the browser storage (GOU-5569). The server renders an empty one: Pinia wrote it over the
 * storage at every full page load. Vue does not patch classes at hydration either, so a selected button must take its
 * plain colour once mounted.
 */
const STORAGE_KEY = 'open4goods:compare-list'
const product = JSON.parse(
  readFileSync(join(import.meta.dirname, 'fixtures', 'product-tv.json'), 'utf8')
).body as { gtin: number; fullSlug: string }

const collectErrors = (page: Page) => {
  const errors: string[] = []
  page.on('pageerror', error => errors.push(error.message))
  page.on('console', message => {
    if (/hydration/i.test(message.text())) errors.push(message.text())
  })
  return errors
}

const waitForHydration = (page: Page) =>
  page.waitForFunction(() => {
    const root = document.querySelector('#__nuxt') as
      | (Element & {
          __vue_app__?: { $nuxt?: { isHydrating?: boolean } }
        })
      | null
    return root?.__vue_app__?.$nuxt?.isHydrating === false
  })

const storedList = (page: Page) =>
  page.evaluate(key => localStorage.getItem(key), STORAGE_KEY)

for (const theme of ['light', 'dark']) {
  test(`two selected products survive a full page load, ${theme}`, async ({
    page,
  }) => {
    test.slow()
    const errors = collectErrors(page)
    await page.emulateMedia({ colorScheme: theme as 'light' | 'dark' })
    await page.goto('/televiseurs')
    await waitForHydration(page)

    const toggles = page.locator('[data-test="product-compare-toggle"]')
    const pressed = page.locator(
      '[data-test="product-compare-toggle"][aria-pressed="true"]'
    )
    await toggles.nth(0).click()
    await toggles.nth(1).click()
    await expect(pressed).toHaveCount(2)
    const list = await storedList(page)
    expect(JSON.parse(list!)).toHaveLength(2)

    await page.reload()
    await waitForHydration(page)
    await expect(pressed).toHaveCount(2)
    expect(await storedList(page)).toBe(list)
    for (const index of [0, 1]) {
      await expect(pressed.nth(index)).toHaveClass(
        /compare-toggle-button--active/
      )
      const primary = await page
        .locator('.v-application')
        .evaluate(
          app =>
            `rgb(${getComputedStyle(app).getPropertyValue('--v-theme-primary').split(',').join(', ')})`
        )
      await expect(pressed.nth(index)).toHaveCSS('background-color', primary)
      await expect(pressed.nth(index)).toHaveCSS('opacity', '1')
    }

    // The product page opened by its address, the product being one of the two.
    const items = JSON.parse(list!)
    items[0] = { ...items[0], id: String(product.gtin), gtin: product.gtin }
    const withProduct = JSON.stringify(items)
    await page.evaluate(
      ([key, value]) => localStorage.setItem(key!, value!),
      [STORAGE_KEY, withProduct]
    )
    await page.goto(product.fullSlug)
    await waitForHydration(page)
    const button = page.locator('.product-hero__compare-button')
    await expect(button).toHaveAttribute('aria-pressed', 'true')
    await expect(button).toHaveClass(/product-hero__compare-button--active/)
    expect(await storedList(page)).toBe(withProduct)
    expect(errors).toEqual([])
  })
}

// The panel opens over the cards after the first click (GOU-5951): it grew between the press and the release of the
// next one, which then landed on it, and the browser sent no click to the button.
test('a press on a second product is kept when the opening panel reaches it', async ({
  page,
}) => {
  await page.goto('/televiseurs')
  await waitForHydration(page)

  // A long opening, set before it starts: Vue reads its duration to know when it ends. The test then moves it by hand.
  await page.addStyleTag({
    content: '.category-compare-panel { transition-duration: 60s !important; }',
  })
  const toggles = page.locator('[data-test="product-compare-toggle"]')
  await toggles.nth(0).click()
  const panel = page.locator('.category-compare-panel')
  await expect
    .poll(() => panel.evaluate(element => element.getAnimations().length))
    .toBe(1)
  await panel.evaluate(element => element.getAnimations()[0]!.pause())

  const second = (await toggles.nth(1).boundingBox())!
  const x = second.x + second.width / 2
  const y = second.y + second.height / 2
  expect((await panel.boundingBox())!.y).toBeGreaterThan(y)
  await page.mouse.move(x, y)
  await page.mouse.down()
  // End of the opening: the panel is over the button.
  await panel.evaluate(element => {
    const opening = element.getAnimations()[0]!
    opening.currentTime =
      Number(opening.effect!.getComputedTiming().endTime) - 1
  })
  const box = (await panel.boundingBox())!
  expect(box.y).toBeLessThan(y)
  expect(box.x).toBeLessThan(x)
  expect(box.x + box.width).toBeGreaterThan(x)
  await page.mouse.up()

  await expect(toggles.nth(1)).toHaveAttribute('aria-pressed', 'true')
  await expect(toggles.nth(0)).toHaveAttribute('aria-pressed', 'true')

  // Once open, the panel takes the pointer again.
  await panel.evaluate(element => element.getAnimations()[0]!.finish())
  await expect(panel).toHaveCSS('pointer-events', 'auto')
  await panel
    .getByRole('button', { name: /^Retirer / })
    .first()
    .click()
  await expect(toggles.nth(0)).toHaveAttribute('aria-pressed', 'false')
})
