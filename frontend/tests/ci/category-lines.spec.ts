import { expect, test, type Page } from '@playwright/test'

/**
 * A list with one entry per model and capacity (GOU-5763). The stub answers it on one page of the list, the other pages
 * keep one entry per product (fixtures/products-cards-tv-lines.json).
 */
const LINES = '/televiseurs?page=9'
const PAGES = '/televiseurs?page=8'

const cards = (page: Page) => page.locator('.list-product-card')
const plain = (text: string) => text.replace(/\s+/g, ' ').trim()

test.describe('server HTML', () => {
  test.use({ javaScriptEnabled: false })

  test('a card shows the price, the offers and the colours of its line', async ({
    page,
  }) => {
    expect((await page.goto(LINES))?.status()).toBe(200)
    await expect(cards(page)).toHaveCount(4)

    const card = cards(page).first()
    await expect(card.getByRole('heading')).toHaveText(
      'Samsung Galaxy S25 128 Go'
    )
    const price = card.locator('.product-price-rows a')
    expect(plain(await price.innerText())).toBe('dès 424,98 €')
    await expect(price).toHaveAttribute('href', /-vert$/)
    await expect(card.getByText('60 offres')).toBeVisible()

    const colors = card.getByRole('list', { name: 'Couleurs' })
    await expect(colors.getByRole('link')).toHaveCount(5)
    // Two blues of one colour code, each with its name, its page and its tint.
    const dark = colors.getByRole('link', { name: 'Go, Bleu nuit' })
    const light = colors.getByRole('link', { name: 'Go, Bleu clair' })
    await expect(dark).toHaveAttribute('href', /-bleu-nuit$/)
    await expect(light).toHaveAttribute('href', /-bleu-clair$/)
    const tint = (link: typeof dark) =>
      link.locator('.product-color-swatch').getAttribute('style')
    expect(await tint(dark)).not.toBe(await tint(light))

    // One colour is not a choice, and a page alone on its line keeps its own offer.
    for (const index of [2, 3]) {
      await expect(
        cards(page).nth(index).locator('.product-line-colors')
      ).toHaveCount(0)
    }
    await expect(
      cards(page).nth(3).locator('.product-price-rows a')
    ).toHaveAttribute('href', /^\/contrib\//)
  })

  test('a list without lines keeps the offers of its pages', async ({
    page,
  }) => {
    expect((await page.goto(PAGES))?.status()).toBe(200)
    await expect(cards(page).first()).toBeVisible()
    await expect(
      page.locator('.product-line-colors, .product-price-rows__count')
    ).toHaveCount(0)
  })
})

test('"from" stays on the line of the price at 360 px', async ({ page }) => {
  await page.setViewportSize({ width: 360, height: 900 })
  await page.goto(LINES, { waitUntil: 'networkidle' })

  for (const card of [cards(page).nth(0), cards(page).nth(1)]) {
    const from = (await card
      .locator('.product-price-rows__from')
      .boundingBox())!
    const amount = (await card
      .locator('.product-price-rows__amount')
      .boundingBox())!
    expect(from.x + from.width).toBeLessThanOrEqual(amount.x)
    expect(from.y).toBeGreaterThanOrEqual(amount.y)
    expect(from.y).toBeLessThan(amount.y + amount.height)
  }
})

for (const width of [390, 1440]) {
  test(`the swatches can be reached and tapped at ${width} px`, async ({
    page,
  }) => {
    await page.setViewportSize({ width, height: 900 })
    await page.goto(LINES, { waitUntil: 'networkidle' })

    const swatches = cards(page).nth(1).locator('.product-line-colors a')
    await expect(swatches).toHaveCount(5)
    for (const swatch of await swatches.all()) {
      const box = (await swatch.boundingBox())!
      expect(Math.min(box.width, box.height)).toBeGreaterThanOrEqual(24)
    }
    // Not under the link that covers the card.
    await swatches.nth(2).click({ trial: true })
    expect(
      await page.evaluate(() => document.documentElement.scrollWidth)
    ).toBeLessThanOrEqual(width)
  })
}
