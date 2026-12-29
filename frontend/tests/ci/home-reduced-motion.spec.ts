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

      test('every section is visible with reduced motion', async ({ page }) => {
        await page.emulateMedia({ reducedMotion: 'reduce' })
        await page.goto('/', { waitUntil: 'networkidle' })
        const sections = page.locator(contents)
        // "Acheter mieux", promises and their three cards, blog, FAQ and the last call to action.
        await expect(sections).toHaveCount(8)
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

/**
 * The zoom of the site (`is-zoomed`, which also asks for less motion) lives in the browser storage. The server knows
 * none: Pinia wrote its `false` over the storage at every full page load (GOU-5571). No control of the site sets it
 * at the moment, so the test writes the storage, once: an init script would write it again at each load.
 */
for (const path of ['/', '/televiseurs']) {
  test(`the zoom of the site survives full page loads, ${path}`, async ({
    page,
  }) => {
    const errors: string[] = []
    page.on('pageerror', error => errors.push(error.message))
    page.on('console', message => {
      if (/hydration/i.test(message.text())) errors.push(message.text())
    })
    await page.emulateMedia({ reducedMotion: 'no-preference' })
    const root = page.locator('html')

    await page.goto(path, { waitUntil: 'networkidle' })
    await expect(root).not.toHaveClass(/accessibility-layout/)
    await page.evaluate(() => localStorage.setItem('is-zoomed', 'true'))

    for (const load of ['first', 'second']) {
      await page.reload({ waitUntil: 'networkidle' })
      await page.waitForFunction(() => {
        const app = document.querySelector('#__nuxt') as
          | (Element & {
              __vue_app__?: { $nuxt?: { isHydrating?: boolean } }
            })
          | null
        return app?.__vue_app__?.$nuxt?.isHydrating === false
      })
      expect(
        await page.evaluate(() => localStorage.getItem('is-zoomed')),
        `storage after the ${load} reload`
      ).toBe('true')
      for (const name of [
        'accessibility-layout',
        'accessibility-layout--wide',
        'accessibility-reduced-motion',
      ]) {
        await expect(root).toContainClass(name)
      }
      // 120 % of the 16 px of the browser.
      await expect(root).toHaveCSS('font-size', '19.2px')
    }

    if (path === '/') {
      const sections = page.locator(contents)
      await expect(sections).toHaveCount(8)
      for (const section of await sections.all()) {
        await expect(section).toHaveCSS('opacity', '1')
        await expect(section).not.toHaveClass(/--hidden/)
      }
    }
    expect(errors).toEqual([])
  })
}
