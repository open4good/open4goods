import { expect, test } from '@playwright/test'

/**
 * No visible text under 12 px (`docs/design/typographie.md` § 3). The ImpactScore qualitative
 * label ("Au-dessus de la médiane") was rendered at 11.2 px by an inline `0.7rem` (GOU-3960).
 */
const MIN_FONT_SIZE_PX = 12

const PAGES = ['/impact-score', '/docs/impact-score/overview']

const WIDTHS = [390, 1440]

for (const width of WIDTHS) {
  test.describe(`${width} px screen`, () => {
    test.use({ viewport: { width, height: 900 } })

    for (const path of PAGES) {
      test(`${path} has no visible text under ${MIN_FONT_SIZE_PX} px`, async ({
        page,
      }) => {
        const response = await page.goto(path)
        expect(response?.status()).toBe(200)
        await page.waitForLoadState('networkidle')

        const tooSmall = await page.evaluate(minSize => {
          return [...document.querySelectorAll('body *')]
            .filter(element => {
              const ownText = [...element.childNodes]
                .filter(node => node.nodeType === Node.TEXT_NODE)
                .map(node => node.textContent?.trim() ?? '')
                .join('')
              if (!ownText) return false
              const rect = element.getBoundingClientRect()
              if (rect.width === 0 || rect.height === 0) return false
              const style = getComputedStyle(element)
              if (style.visibility === 'hidden') return false
              return parseFloat(style.fontSize) < minSize - 0.01
            })
            .slice(0, 5)
            .map(
              element =>
                `${element.tagName.toLowerCase()}.${[...element.classList].join('.')} ` +
                `(${getComputedStyle(element).fontSize}, "${element.textContent?.trim().slice(0, 40)}")`
            )
        }, MIN_FONT_SIZE_PX)

        expect(tooSmall, `text under ${MIN_FONT_SIZE_PX} px`).toEqual([])
      })
    }
  })
}
