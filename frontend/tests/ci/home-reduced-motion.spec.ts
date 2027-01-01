import { expect, test } from '@playwright/test'

/**
 * Sections of the home page revealed on scroll (GOU-5284): a visitor who asks for less motion sees them all, from the
 * server HTML (no script) and once hydrated. Without that preference, they stay hidden until they are on screen.
 */
const contents = '.home-page .section-reveal__content'

for (const width of [390, 1440]) {
  for (const javaScriptEnabled of [true, false]) {
    test.describe(`${width} px, ${javaScriptEnabled ? 'hydrated' : 'without script'}`, () => {
      test.use({ viewport: { width, height: 900 }, javaScriptEnabled })

      test('every section is visible with reduced motion', async ({ page }, {
        project,
      }) => {
        await page.emulateMedia({ reducedMotion: 'reduce' })
        await page.goto('/', { waitUntil: 'networkidle' })
        const sections = page.locator(contents)
        // "Acheter mieux", promises and their three cards, blog, FAQ and the last call to action. The "Vitrine" home
        // page reveals fewer of them.
        if (project.name === 'home-vitrine') {
          await expect(sections).not.toHaveCount(0)
        } else {
          await expect(sections).toHaveCount(8)
        }
        for (const section of await sections.all()) {
          await expect(section).toHaveCSS('opacity', '1')
          await expect(section).toHaveCSS('transform', 'none')
          // Nor does the content hide itself (promises, titles and cards of the sections).
          expect(
            await section
              .locator(
                '.home-page__promises-content, .home-reveal-item, .home-hero-highlights__reveal'
              )
              .evaluateAll(elements =>
                elements
                  .filter(element => getComputedStyle(element).opacity !== '1')
                  .map(element => element.className)
              )
          ).toEqual([])
          if (javaScriptEnabled) {
            await expect(section).not.toHaveClass(/--hidden/)
          }
        }
      })
    })
  }

  test(`${width} px, a section shows on scroll without the preference`, async ({
    page,
  }) => {
    await page.setViewportSize({ width, height: 900 })
    await page.emulateMedia({ reducedMotion: 'no-preference' })
    await page.goto('/', { waitUntil: 'networkidle' })
    const last = page.locator(contents).last()
    await expect(last).toHaveCSS('opacity', '0')
    await last.scrollIntoViewIfNeeded()
    await expect(last).toHaveCSS('opacity', '1')
  })
}
