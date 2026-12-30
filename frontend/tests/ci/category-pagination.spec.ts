import { expect, test } from '@playwright/test'

/**
 * The pagination of a long category on a phone (GOU-5588): its links are in the server HTML, only one page is the
 * current one, and the rows fit the screen. The recorded list of `/televiseurs` has 376 pages.
 */
const MIDDLE = 188
const EXPECTED_PAGES = [
  1, 50, 100, 150, 175, 180, 185, 186, 187, 188, 189, 190, 195, 200, 250, 300,
  350, 376,
]

test.use({
  viewport: { width: 390, height: 844 },
  isMobile: true,
  hasTouch: true,
  userAgent:
    'Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36',
})

for (const javaScriptEnabled of [false, true]) {
  test.describe(`JavaScript ${javaScriptEnabled ? 'on' : 'off'}`, () => {
    test.use({ javaScriptEnabled })

    test('a middle page links the far pages and fits the screen', async ({
      page,
    }) => {
      const response = await page.goto(`/televiseurs?page=${MIDDLE}`)
      expect(response?.status()).toBe(200)
      const pagination = page.locator('.category-pagination')
      await pagination.scrollIntoViewIfNeeded()
      if (javaScriptEnabled) {
        await page.waitForLoadState('networkidle')
      }

      const links = await pagination
        .locator('a:not([rel])')
        .evaluateAll(elements =>
          elements.map(element => ({
            label: element.getAttribute('aria-label'),
            path: element.getAttribute('href')?.replace(/#.*$/, ''),
          }))
        )
      expect(links).toEqual(
        EXPECTED_PAGES.map(number => ({
          label: `Page ${number}`,
          path: number === 1 ? '/televiseurs' : `/televiseurs?page=${number}`,
        }))
      )

      const current = pagination.locator('[aria-current]')
      await expect(current).toHaveCount(1)
      await expect(current).toHaveAttribute('aria-label', `Page ${MIDDLE}`)

      const boxes = await pagination
        .locator('a')
        .evaluateAll(elements =>
          elements.map(element => element.getBoundingClientRect().toJSON())
        )
      expect(boxes).toHaveLength(EXPECTED_PAGES.length + 2)
      for (const { left, right, width, height } of boxes) {
        expect(left).toBeGreaterThanOrEqual(0)
        expect(right).toBeLessThanOrEqual(390)
        expect(width).toBeGreaterThanOrEqual(36)
        expect(height).toBeGreaterThanOrEqual(28)
      }
      expect(
        await page.evaluate(() => document.documentElement.scrollWidth)
      ).toBeLessThanOrEqual(390)
    })
  })
}
