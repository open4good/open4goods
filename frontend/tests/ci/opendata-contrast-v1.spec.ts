import { expect, test, type Page } from '@playwright/test'
import { scrollThrough } from './scroll-through'
import { readContrastFailures } from './text-contrast'

/**
 * Open data pages under the DA v1 (GOU-4091), on the default CI build:
 * no visible text under the WCAG 2.x AA threshold in light (`nudger-v1`) and dark (`dark-v1`), at 390 and
 * 1440 px. The brand green is a fill, never text (docs/design/couleurs.md): links read `text.link`, underlined.
 */
const PAGES = ['/opendata', '/opendata/gtin']
const VIEWPORTS = [
  { width: 390, height: 844 },
  { width: 1440, height: 900 },
]
const THEMES = [
  { cookie: 'light', vuetify: 'nudger-v1' },
  { cookie: 'dark', vuetify: 'dark-v1' },
]

// Without a service worker, the offline-ready snackbar never opens: read during its fade, its texts fell under AA
// (GOU-4892). tests/ci/page-matrix.spec.ts checks the colours of that snackbar once it is opaque.
test.use({ serviceWorkers: 'block' })

const open = async (page: Page, path: string, themeClass: RegExp) => {
  await page.goto(path, { waitUntil: 'networkidle' })
  await expect(page.locator('.v-application')).toHaveClass(themeClass)
  await expect(
    page.locator('.opendata-explore__category-link').first()
  ).toBeVisible()
  // Lazy sections render once scrolled into view.
  await scrollThrough(page)
  await page.waitForTimeout(800)
}

for (const theme of THEMES) {
  for (const viewport of VIEWPORTS) {
    for (const path of PAGES) {
      test(`${path} has no text under AA in ${theme.vuetify} (${viewport.width} px)`, async ({
        page,
        context,
      }) => {
        await context.addCookies([
          {
            name: 'open4goods-preferred-theme',
            value: theme.cookie,
            url: test.info().project.use.baseURL!,
          },
        ])
        await page.emulateMedia({
          colorScheme: theme.cookie as 'light' | 'dark',
        })
        await page.setViewportSize(viewport)
        await open(page, path, new RegExp(`v-theme--${theme.vuetify}`))

        const { failures, measured } = await readContrastFailures(page)
        expect(failures).toEqual([])
        // The texts are read: a page left in error would pass with nothing measured.
        expect(measured).toBeGreaterThan(100)

        // A link inside the text is underlined (text.link role).
        await expect(
          page.locator('.opendata-explore__category-link').first()
        ).toHaveCSS('text-decoration-line', 'underline')
      })
    }
  }
}
