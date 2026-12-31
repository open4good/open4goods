import { expect, test } from '@playwright/test'
import { replayOnFreeze } from './chromium-freeze'
import { scrollThrough } from './scroll-through'

/**
 * Texts of the product page that stayed under WCAG 2.x AA with the DA v1 themes (GOU-4090, beta acceptance
 * GOU-3894): price verdict card, occasion chip of the offers table, method link, not-rated block, breadcrumb,
 * affiliate disclosure, link to the brand page (GOU-4664) and the "no new offer" block, which also stayed light in dark A. Measured in light and
 * dark, at 390 and 1440 px, against the worst stop of a gradient background (the verdict card is one), which
 * tests/ci/page-matrix.spec.ts does not measure.
 */
const PAGES = [
  {
    path: '/lave-vaisselles/7333394145372-lave-vaisselle-electrolux-e62lb200s',
    expected: [
      '.product-price-verdict__eyebrow',
      '.product-price-verdict__description',
      '.product-price-verdict__details',
      '.product-price__condition--occasion',
      '.impact-score-panel__context-link',
      '.product-hero__breadcrumbs',
      '.product-buy-box__legal',
      '.product-offer-mentions',
      '.product-offer-report',
      '.product-hero__brand',
      '.product-hero__brand-link',
    ],
  },
  {
    // Swatches and price grid: current, dotted and lowest price (GOU-5764).
    path: '/smartphones/8806095851143-galaxy-s25-smartphone',
    expected: [
      '.product-variants',
      '.product-variant-grid',
      '.product-variant-link--current',
      '.product-variant-link--no-offer',
      '.product-variant-link--lowest',
    ],
  },
  {
    path: '/televiseurs/8718863046678-televiseur-philips-55oled76012-2025',
    expected: [
      '.impact-score-not-rated',
      '.product-hero__breadcrumbs',
      '.product-price-empty-card',
      // Similar model of the stub (GOU-5754).
      '.product-vigilance__card--near-model',
      // No offer here: the link of the specifications (GOU-5600).
      '.product-offer-report',
    ],
  },
]
const TARGETS = [
  ...new Set(PAGES.flatMap(({ expected }) => expected)),
  '.impact-score-not-rated__link',
].join(', ')
const THEMES = [
  { cookie: 'light', vuetify: 'nudger-v1' },
  { cookie: 'dark', vuetify: 'dark-v1' },
] as const
const VIEWPORTS = [
  { width: 390, height: 844 },
  { width: 1440, height: 900 },
]

for (const theme of THEMES) {
  for (const viewport of VIEWPORTS) {
    for (const { path, expected } of PAGES) {
      test(`${path} keeps its price, offer and score texts at AA in ${theme.vuetify} (${viewport.width} px)`, async ({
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
          await page.emulateMedia({ colorScheme: theme.cookie })
          await page.setViewportSize(viewport)
          await page.goto(path, { waitUntil: 'networkidle' })
          await expect(page.locator('.v-application')).toHaveClass(
            new RegExp(`v-theme--${theme.vuetify}`)
          )
          // The price section and the offers table render once scrolled into view.
          await scrollThrough(page)
          const { failures, measured } = await page.evaluate(targets => {
            // Chromium writes some computed colours as `color(srgb r g b / a)`, channels from 0 to 1.
            const rgba = (value: string) => {
              const scale = value.startsWith('color(srgb') ? 255 : 1
              const [r = 0, g = 0, b = 0, a = 1] = (
                value.match(/[\d.]+/g) ?? []
              ).map(Number)
              return { rgb: [r, g, b].map(c => c * scale), a }
            }
            const mix = (top: number[], under: number[], a: number) =>
              top.map((c, i) => c * a + under[i]! * (1 - a))
            const luminance = (rgb: number[]) =>
              rgb
                .map(c => c / 255)
                .map(s =>
                  s <= 0.03928 ? s / 12.92 : ((s + 0.055) / 1.055) ** 2.4
                )
                .reduce(
                  (sum, c, i) => sum + c * [0.2126, 0.7152, 0.0722][i]!,
                  0
                )
            const contrast = (x: number[], y: number[]) => {
              const [high, low] = [luminance(x), luminance(y)].sort(
                (a, b) => b - a
              )
              return (high! + 0.05) / (low! + 0.05)
            }
            const label = (element: Element) =>
              `${element.tagName.toLowerCase()}.${[...element.classList].slice(0, 3).join('.')}`
            const page = rgba(
              getComputedStyle(document.querySelector('.v-application')!)
                .backgroundColor
            ).rgb
            const result: string[] = []
            let count = 0

            const elements = [...document.querySelectorAll(targets)].flatMap(
              root => [root, ...root.querySelectorAll('*')]
            )
            for (const element of new Set(elements)) {
              const text = [...element.childNodes]
                .filter(node => node.nodeType === Node.TEXT_NODE)
                .map(node => node.textContent?.trim())
                .join('')
              const style = getComputedStyle(element)
              if (
                !text ||
                element.getClientRects().length === 0 ||
                style.visibility === 'hidden'
              ) {
                continue
              }
              // Fill layers up to the first opaque one; a gradient layer keeps each of its stops.
              const layers: Array<Array<ReturnType<typeof rgba>>> = []
              for (
                let node: Element | null = element;
                node && !(layers.at(-1)?.every(fill => fill.a > 0.99) ?? false);
                node = node.parentElement
              ) {
                const nodeStyle = getComputedStyle(node)
                const stops = (
                  nodeStyle.backgroundImage.match(/rgba?\([^)]+\)/g) ?? []
                ).map(rgba)
                const fill = rgba(nodeStyle.backgroundColor)
                if (stops.length > 0) layers.push(stops)
                if (fill.a > 0) layers.push([fill])
              }
              const backgrounds = layers.reduceRight(
                (unders, fills) =>
                  unders.flatMap(under =>
                    fills.map(fill => mix(fill.rgb, under, fill.a))
                  ),
                [page]
              )
              const fg = rgba(style.color)
              const ratio = Math.min(
                ...backgrounds.map(bg => contrast(mix(fg.rgb, bg, fg.a), bg))
              )
              const size = parseFloat(style.fontSize)
              const large =
                size >= 24 || (size >= 18.66 && Number(style.fontWeight) >= 700)
              count += 1
              if (ratio < (large ? 3 : 4.5)) {
                result.push(
                  `text ${label(element)} "${text.slice(0, 40)}" ${ratio.toFixed(2)}:1`
                )
              }
            }
            // The "no new offer" block follows the theme: no light fill under dark A.
            if (document.querySelector('.v-theme--dark-v1')) {
              for (const block of document.querySelectorAll(
                '.product-price-empty-card'
              )) {
                const fill = rgba(getComputedStyle(block).backgroundColor)
                if (luminance(fill.rgb) > 0.25) {
                  result.push(`surface ${label(block)} stays light`)
                }
              }
            }
            return { failures: result, measured: count }
          }, TARGETS)
          expect(failures).toEqual([])
          // Every block of the scope is rendered and read.
          for (const selector of expected) {
            await expect(page.locator(selector).first()).toBeAttached()
          }
          expect(measured).toBeGreaterThan(expected.length)
        })
      })
    }
  }
}
