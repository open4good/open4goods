import { expect, test, type Locator, type Page } from '@playwright/test'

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

/** The Austrian edition, on the same server (`host-resolver-rules` of playwright.ci.config.ts). */
const AUSTRIA = `http://nudger.at:${process.env.CI_APP_PORT ?? 4108}`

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

/** Price rows of the shared cards (GOU-5775): alternatives of a product, widget of a guide, list of a category. */
const PRODUCT_PATH =
  '/televiseurs/8718863041000-television-philips-40pfs600912-2024'
const PRICE_ROWS = [
  { url: PRODUCT_PATH, scope: '#alternatives', used: 'Occasion' },
  {
    url: '/televiseurs/oled-qled-ou-led-quelle-dalle-de-tv-choisir',
    scope: '.guide-product-grid',
    used: 'Occasion',
  },
  { url: '/televiseurs', scope: '.list-product-grid', used: 'Occasion' },
  // The German labels are the longest ones.
  {
    url: `${AUSTRIA}${PRODUCT_PATH}`,
    scope: '#alternatives',
    used: 'Gebraucht',
  },
  {
    url: `${AUSTRIA}/televiseurs`,
    scope: '.list-product-grid',
    used: 'Gebraucht',
  },
]

/**
 * « OCCASION » was cut as « OCCASIO / N »: one line per label, prices aligned, price and merchant readable. The
 * merchant goes under the price only when the line has less than 40 px left for it (GOU-5786).
 */
const expectReadablePriceRows = async (section: Locator) => {
  const failures = await section
    .locator('.product-price-rows')
    .evaluateAll(boxes =>
      boxes.flatMap((box, index) => {
        const found: string[] = []
        const lefts: number[] = []
        const { right } = box.getBoundingClientRect()
        for (const row of box.querySelectorAll('.product-price-rows__row')) {
          const part = (name: string) =>
            row.querySelector(`.product-price-rows__${name}`)!
          const label = part('label')
          const name = `box ${index}, ${label.textContent?.trim()}`
          const text = document.createRange()
          text.selectNodeContents(label)
          const lines = new Set(
            [...text.getClientRects()].map(({ top }) => Math.round(top))
          )
          if (lines.size !== 1) found.push(`${name}: ${lines.size} lines`)
          if (
            text.getBoundingClientRect().right >
              part('content').getBoundingClientRect().left + 0.5 &&
            !row.matches('.product-price-rows__row--refurbished')
          ) {
            found.push(`${name}: label over the price`)
          }
          const amount = part('amount')
          if (
            amount.scrollWidth > amount.clientWidth ||
            amount.getBoundingClientRect().right > right
          ) {
            found.push(`${name}: price cut`)
          }
          const merchant = part('merchant')
          if (merchant.clientWidth < 40) {
            found.push(`${name}: merchant on ${merchant.clientWidth} px`)
          }
          const content = part('content').querySelector('.v-btn__content')!
          const line = content.getBoundingClientRect()
          const price = amount.getBoundingClientRect()
          const shop = merchant.getBoundingClientRect()
          if (Math.max(price.right, shop.right) > line.right + 0.5) {
            found.push(`${name}: price or merchant over the trend`)
          }
          if (
            content.firstElementChild!.getBoundingClientRect().bottom <=
            price.top + 0.5
          ) {
            found.push(`${name}: price under the logo`)
          }
          const left =
            line.right -
            price.right -
            parseFloat(getComputedStyle(content).columnGap)
          if (shop.top >= price.bottom - 0.5 && left >= 40) {
            found.push(`${name}: merchant under the price, ${left} px left`)
          }
          if (!row.matches('.product-price-rows__row--refurbished')) {
            lefts.push(amount.getBoundingClientRect().left)
          }
        }
        if (Math.max(...lefts) - Math.min(...lefts) > 0.5) {
          found.push(`box ${index}: prices at ${lefts.join(' and ')} px`)
        }
        return found
      })
    )
  expect(failures).toEqual([])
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

    for (const { url, scope, used } of PRICE_ROWS) {
      test(`${url} keeps « ${used} » on one line`, async ({ page }) => {
        await page.goto(url)
        await page.waitForLoadState('networkidle')
        const section = page.locator(scope).first()
        await section.scrollIntoViewIfNeeded()
        await expect(
          section
            .locator('.product-price-rows__label', { hasText: used })
            .first()
        ).toBeVisible()

        if (scope === '#alternatives') {
          // New and used, then new alone: the crowded cards of the stub.
          const crowded = section.locator(
            '.product-price-rows__row:has(.product-price-rows__trend):has(.product-price-rows__more-btn)'
          )
          await expect(crowded).toHaveCount(3)
        }
        await expectReadablePriceRows(section)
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
