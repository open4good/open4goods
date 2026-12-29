import { expect, test, type Page } from '@playwright/test'
import { replayOnFreeze } from './chromium-freeze'
import { scrollThrough } from './scroll-through'
import { readContrastFailures } from './text-contrast'

/**
 * Open data pages (GOU-4091) and team page (GOU-5340) under the DA v1, on the default CI build:
 * no visible text under the WCAG 2.x AA threshold in light (`nudger-v1`) and dark (`dark-v1`), at 390 and
 * 1440 px. The brand green is a fill, never text (docs/design/couleurs.md): links read `text.link`, underlined.
 * `ready` shows once the data of the page is there; `texts` is a floor for the texts measured.
 */
const EXPLORE_LINK = '.opendata-explore__category-link'
const PAGES = [
  { path: '/opendata', ready: EXPLORE_LINK, texts: 100 },
  { path: '/opendata/gtin', ready: EXPLORE_LINK, texts: 100 },
  { path: '/opendata/isbn', ready: EXPLORE_LINK, texts: 100 },
  { path: '/opendata/impact', ready: '.impact-hub__card', texts: 60 },
  {
    path: '/opendata/impact/tv',
    ready: '[data-testid="impact-category-link"]',
    texts: 60,
  },
  { path: '/equipe', ready: '.team-member-card', texts: 60 },
]
const VIEWPORTS = [
  { width: 390, height: 844 },
  { width: 1440, height: 900 },
]
const THEMES = [
  { cookie: 'light', vuetify: 'nudger-v1' },
  { cookie: 'dark', vuetify: 'dark-v1' },
]

const open = async (
  page: Page,
  path: string,
  ready: string,
  themeClass: RegExp
) => {
  await page.goto(path, { waitUntil: 'networkidle' })
  await expect(page.locator('.v-application')).toHaveClass(themeClass)
  await expect(page.locator(ready).first()).toBeVisible()
  // Lazy sections render once scrolled into view.
  await scrollThrough(page)
  await page.waitForTimeout(800)
}

for (const theme of THEMES) {
  for (const viewport of VIEWPORTS) {
    for (const { path, ready, texts } of PAGES) {
      test(`${path} has no text under AA in ${theme.vuetify} (${viewport.width} px)`, async ({
        page: firstPage,
      }) => {
        await replayOnFreeze(firstPage, async ({ page, context }) => {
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
          await open(page, path, ready, new RegExp(`v-theme--${theme.vuetify}`))

          const { failures, measured } = await readContrastFailures(page)
          expect(failures).toEqual([])
          // The texts are read: a page left in error would pass with nothing measured.
          expect(measured).toBeGreaterThan(texts)

          // A link inside the text is underlined (text.link role).
          if (ready === EXPLORE_LINK) {
            await expect(page.locator(ready).first()).toHaveCSS(
              'text-decoration-line',
              'underline'
            )
          }

          expect(
            await page.evaluate(() => document.documentElement.scrollWidth)
          ).toBeLessThanOrEqual(viewport.width)
        })
      })
    }
  }
}

for (const viewport of VIEWPORTS) {
  test(`/equipe keeps each portrait and biography inside its card (${viewport.width} px)`, async ({
    page: firstPage,
  }) => {
    await replayOnFreeze(firstPage, async ({ page }) => {
      await page.setViewportSize(viewport)
      await open(page, '/equipe', '.team-member-card', /v-theme--/)

      const cards = await page.locator('.team-member-card').evaluateAll(nodes =>
        nodes.map(card => {
          const box = card.getBoundingClientRect()
          const inside = ['__avatar', '__title', '__bio', '__actions'].every(
            part => {
              const rect = card
                .querySelector(`.team-member-card${part}`)!
                .getBoundingClientRect()
              return (
                rect.height > 0 &&
                rect.top >= box.top &&
                rect.bottom <= box.bottom &&
                rect.left >= box.left &&
                rect.right <= box.right
              )
            }
          )
          const bio = card.querySelector('.team-member-card__bio')!
          return { inside, cut: bio.scrollHeight > bio.clientHeight + 1 }
        })
      )
      expect(cards).toHaveLength(13)
      expect(cards.filter(({ inside, cut }) => !inside || cut)).toEqual([])
    })
  })
}
