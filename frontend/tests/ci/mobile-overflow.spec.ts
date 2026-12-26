import { expect, test, type Page } from '@playwright/test'

/**
 * No page is wider than a phone screen (GOU-3117). On /blog the pagination (8 buttons of 48 px
 * plus margins) made the document 425 px wide on a 390 px screen; the fixed header then stretched
 * to the widened layout viewport and looked like the culprit.
 */
const PAGES = [
  '/',
  '/blog',
  '/blog/classe-energetique-a-a-g-etiquette-ou-impact-score',
  '/frigos',
  '/frigos/quel-volume-de-frigo-selon-le-nombre-de-personnes',
  '/televiseurs/oled-qled-ou-led-quelle-dalle-de-tv-choisir',
  // Implicit `auto` grid tracks widened the sections to 486 px (GOU-3463).
  '/impact-score',
  // The criteria table and the one of the method were wider than the text column (GOU-5337).
  '/televiseurs/ecoscore',
  // The tags row of the header widened the implicit `auto` track of the header grid (GOU-3960).
  // Its table widened the one of the body grid (GOU-5254).
  '/docs/ui/nudger-card',
  '/mentions-legales',
  '/auth/login',
]

const WIDTHS = [390, 360]

/** First and middle pages of the blog: the pagination shows 8, then 9 items. */
const BLOG_PAGES = ['/blog', '/blog?page=4']

const expectNoOverflow = async (page: Page) => {
  const { scrollWidth, clientWidth, widest } = await page.evaluate(() => {
    const root = document.documentElement
    const overflowing = [...document.querySelectorAll('body *')]
      .map(element => ({
        element,
        right: element.getBoundingClientRect().right,
      }))
      .filter(({ right }) => right > root.clientWidth + 0.5)
      .sort((a, b) => b.right - a.right)
      .slice(0, 3)
      .map(
        ({ element, right }) =>
          `${element.tagName.toLowerCase()}.${[...element.classList].join('.')} (right ${Math.round(right)})`
      )
    return {
      scrollWidth: root.scrollWidth,
      clientWidth: root.clientWidth,
      widest: overflowing,
    }
  })

  expect(
    scrollWidth,
    `document wider than the screen, rightmost elements: ${widest.join(', ')}`
  ).toBeLessThanOrEqual(clientWidth)
}

for (const width of WIDTHS) {
  test.describe(`${width} px mobile screen`, () => {
    test.use({
      viewport: { width, height: 844 },
      screen: { width, height: 844 },
      isMobile: true,
      hasTouch: true,
    })

    for (const path of PAGES) {
      test(`${path} is not wider than the screen`, async ({ page }) => {
        const response = await page.goto(path)
        expect(response?.status()).toBe(200)
        await page.waitForLoadState('networkidle')

        await expectNoOverflow(page)
      })
    }

    // The server HTML does not know the screen width: the pagination fitted only once hydrated, and the
    // check above passed or failed with the timing (GOU-4882).
    test.describe('without JavaScript', () => {
      test.use({ javaScriptEnabled: false })

      for (const path of BLOG_PAGES) {
        test(`${path} is not wider than the screen`, async ({ page }) => {
          await page.goto(path)
          await expect(
            page.locator('.v-pagination__item').first()
          ).toBeVisible()
          await expect(page.locator('a[href="/blog?page=2"]')).toHaveCount(1)

          await expectNoOverflow(page)
        })
      }
    })

    for (const path of BLOG_PAGES) {
      test(`${path} hydrates its pagination without mismatch`, async ({
        page,
      }) => {
        const mismatches: string[] = []
        page.on('console', message => {
          if (/hydration/i.test(message.text())) {
            mismatches.push(message.text())
          }
        })
        await page.goto(path)
        await page.waitForLoadState('networkidle')

        await expectNoOverflow(page)
        expect(mismatches).toEqual([])
      })
    }
  })
}
