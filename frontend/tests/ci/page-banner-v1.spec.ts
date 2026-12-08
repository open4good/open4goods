import { expect, test } from '@playwright/test'

/**
 * White banner with a rule of the DA v1 (docs/design/bandeau-en-tete.md, choice 9 A, GOU-3887), on the
 * build started with NUXT_PUBLIC_DESIGN_V1_ENABLED=true. Fails when a page of the scope has no banner or
 * still renders a background image, when the search banner is higher than the 213 px of the mockup at
 * 1440 px, or when a text of the banner is under the WCAG 2.x AA threshold, in light and dark A.
 */
const DESIGN_V1_URL = `http://127.0.0.1:${process.env.CI_APP_DESIGN_V1_PORT ?? 4106}`
const PAGES = [
  '/rechercher',
  '/rechercher?q=lave-linge',
  '/comparer',
  '/impact-score',
  '/blog',
  // Contents (GOU-4006): article, guide, CMS page, docs and the ImpactScore versions.
  '/blog/quelle-taille-de-tv-choisir-pour-son-salon',
  '/televiseurs/oled-qled-ou-led-quelle-dalle-de-tv-choisir',
  '/mentions-legales',
  '/docs/impact-score/overview',
  '/impact-score/versions',
]
const VIEWPORTS = [
  { width: 390, height: 844 },
  { width: 1440, height: 900 },
]
const SEARCH_BANNER_MAX_HEIGHT = 213
// Without a query, the longer title takes two lines in the 1 200 px page column (measured, GOU-4010).
const SEARCH_NO_QUERY_BANNER_MAX_HEIGHT = 259

test.use({ baseURL: DESIGN_V1_URL })

for (const theme of ['light', 'dark'] as const) {
  for (const viewport of VIEWPORTS) {
    for (const path of PAGES) {
      test(`${path} has the white banner with a rule (${theme}, ${viewport.width} px)`, async ({
        page,
        context,
      }) => {
        await context.addCookies([
          {
            name: 'open4goods-preferred-theme',
            value: theme,
            url: DESIGN_V1_URL,
          },
        ])
        await page.setViewportSize(viewport)
        await page.goto(path, { waitUntil: 'networkidle' })

        const banner = page.getByTestId('page-banner')
        await expect(banner).toHaveCount(1)
        await expect(banner).toHaveClass(/page-banner--plain/)
        await expect(banner.locator('h1')).toHaveCount(1)
        await expect(page.locator('h1:visible')).toHaveCount(1)
        await expect(
          page.locator('.page-header__background-image, .impact-score-hero')
        ).toHaveCount(0)

        const box = await banner.boundingBox()
        if (path.startsWith('/rechercher')) {
          // Counts from the stats fixture, measured with the banner.
          await expect(banner.locator('.page-banner__meta')).toContainText(
            /11\s876/
          )
        }
        // The 213 px of bandeau-en-tete.md are measured on the " lave-linge " search (GOU-4010).
        if (path === '/rechercher?q=lave-linge' && viewport.width === 1440) {
          expect(box!.height).toBeLessThanOrEqual(SEARCH_BANNER_MAX_HEIGHT)
        }
        if (path === '/rechercher' && viewport.width === 1440) {
          expect(box!.height).toBeLessThanOrEqual(
            SEARCH_NO_QUERY_BANNER_MAX_HEIGHT
          )
        }

        // Every visible text of the banner (WCAG 2.x), its colour blended with its alpha and the opacity of
        // the nodes up to its first fill, over its translucent fills composited down to the first opaque one.
        const failures = await banner.evaluate(root => {
          const rgba = (value: string) => {
            const [r = 0, g = 0, b = 0, a = 1] = (
              value.match(/[\d.]+/g) ?? []
            ).map(Number)
            return { rgb: [r, g, b], a }
          }
          const mix = (top: number[], under: number[], a: number) =>
            top.map((c, i) => c * a + under[i]! * (1 - a))
          const luminance = (rgb: number[]) =>
            rgb
              .map(c => c / 255)
              .map(s =>
                s <= 0.03928 ? s / 12.92 : ((s + 0.055) / 1.055) ** 2.4
              )
              .reduce((sum, c, i) => sum + c * [0.2126, 0.7152, 0.0722][i]!, 0)
          const result: string[] = []
          for (const element of [root, ...root.querySelectorAll('*')]) {
            const style = getComputedStyle(element)
            const text = [...element.childNodes]
              .filter(node => node.nodeType === Node.TEXT_NODE)
              .map(node => node.textContent?.trim())
              .join('')
            if (
              !text ||
              !element.getClientRects().length ||
              style.visibility === 'hidden'
            ) {
              continue
            }
            const fg = rgba(style.color)
            const fills: Array<ReturnType<typeof rgba>> = []
            for (
              let node: Element | null = element;
              node && (fills.at(-1)?.a ?? 0) <= 0.99;
              node = node.parentElement
            ) {
              const fill = rgba(getComputedStyle(node).backgroundColor)
              fg.a *=
                fills.length || fill.a > 0
                  ? 1
                  : Number(getComputedStyle(node).opacity)
              if (fill.a > 0) fills.push(fill)
            }
            const bg = fills.reduceRight(
              (under, fill) => mix(fill.rgb, under, fill.a),
              [255, 255, 255]
            )
            const [high, low] = [
              luminance(mix(fg.rgb, bg, fg.a)),
              luminance(bg),
            ].sort((x, y) => y - x)
            const ratio = (high! + 0.05) / (low! + 0.05)
            const size = parseFloat(style.fontSize)
            const large =
              size >= 24 || (size >= 18.66 && Number(style.fontWeight) >= 700)
            if (fg.a > 0 && ratio < (large ? 3 : 4.5)) {
              result.push(
                `${element.className || element.tagName} "${text.slice(0, 40)}" ${ratio.toFixed(2)}:1`
              )
            }
          }
          return result
        })
        expect(failures).toEqual([])
      })
    }
  }
}

/**
 * Page column of the banner (GOU-4010): its background and rule span the window, its content sits on the
 * content edge of `search-page__results` (1 200 px column, 16 px gutter), 136 px at 1440 px. Under 1 216 px
 * the banner padding still sets the edge, as before: 16 px, then 24 px from 960 px. The category banner
 * (gradient) keeps the padding edge at every width while the category content stays fluid (until GOU-4020).
 * Fails when a block of the banner is more than 1 px off that edge, or when the page scrolls sideways.
 */
const COLUMN_WIDTH = 1200
const COLUMN_GUTTER = 16
const ALIGNMENT_PAGES = [
  '/televiseurs',
  '/rechercher?q=lave-linge',
  '/comparer',
  '/impact-score',
  '/blog',
]
const BANNER_BLOCKS = [
  '.page-banner__breadcrumbs .category-navigation-breadcrumbs__link',
  '.page-banner__title',
  '.page-banner__meta',
  '.page-banner__intro',
  // The one action: the sub-category chips of the category banner, or the action slot.
  '.page-banner__chip',
  '.page-banner__action > *',
]
const paddingEdge = (width: number) => (width >= 960 ? 24 : 16)
const contentEdge = (width: number, fluid: boolean) =>
  fluid
    ? paddingEdge(width)
    : Math.max(paddingEdge(width), (width - COLUMN_WIDTH) / 2 + COLUMN_GUTTER)

for (const width of [360, 960, 1440]) {
  for (const path of ALIGNMENT_PAGES) {
    test(`${path} lines the banner content up on the page column (${width} px)`, async ({
      page,
    }) => {
      await page.setViewportSize({ width, height: 900 })
      await page.goto(path, { waitUntil: 'networkidle' })

      const layout = await page.evaluate(blocks => {
        const banner = document.querySelector<HTMLElement>('.page-banner')!
        const results = document.querySelector<HTMLElement>(
          '.search-page__results'
        )
        return {
          viewport: document.documentElement.clientWidth,
          overflow:
            document.documentElement.scrollWidth -
            document.documentElement.clientWidth,
          banner: banner.getBoundingClientRect().toJSON(),
          blocks: blocks.flatMap(selector => {
            const element = banner.querySelector(selector)
            return element
              ? [{ selector, left: element.getBoundingClientRect().left }]
              : []
          }),
          results: results
            ? results.getBoundingClientRect().left +
              parseFloat(getComputedStyle(results).paddingLeft)
            : null,
        }
      }, BANNER_BLOCKS)

      expect(layout.overflow).toBeLessThanOrEqual(0)
      expect(layout.banner.left).toBe(0)
      expect(layout.banner.width).toBe(layout.viewport)
      expect(layout.blocks.map(block => block.selector)).toEqual(
        expect.arrayContaining(
          path === '/televiseurs'
            ? [...BANNER_BLOCKS.slice(0, 2), '.page-banner__chip']
            : BANNER_BLOCKS.slice(0, 2)
        )
      )
      for (const block of layout.blocks) {
        expect(
          Math.abs(
            block.left - contentEdge(layout.viewport, path === '/televiseurs')
          ),
          `${block.selector} at ${block.left} px`
        ).toBeLessThanOrEqual(1)
      }
      if (layout.results !== null && layout.viewport >= 1216) {
        expect(
          Math.abs(layout.results - contentEdge(layout.viewport, false))
        ).toBeLessThanOrEqual(1)
      }
    })
  }
}
