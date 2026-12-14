import { expect, test, type Page } from '@playwright/test'

/**
 * Open data pages under the DA v1 (GOU-4091), on the default CI build:
 * no visible text under the WCAG 2.x AA threshold in light (`nudger-v1`) and dark (`dark-v1`), at 390 and
 * 1440 px. The brand green is a fill, never text (docs/design/couleurs.md): links read `text.link`, underlined.
 * A text on a gradient is measured against each stop, as the beta acceptance script does (GOU-3894).
 * Flag off, the same elements keep today's colours.
 */
// The default CI server renders the DA v1 (GOU-4203).
const DESIGN_V1_URL = `http://127.0.0.1:${process.env.CI_APP_PORT ?? 4108}`
// Same build with NUXT_PUBLIC_DESIGN_V1_ENABLED=false, read by the flag off test.
const DESIGN_V1_OFF_URL = `http://127.0.0.1:${process.env.CI_APP_DESIGN_V1_OFF_PORT ?? 4106}`
const PAGES = ['/opendata', '/opendata/gtin']
const VIEWPORTS = [
  { width: 390, height: 844 },
  { width: 1440, height: 900 },
]
const THEMES = [
  { cookie: 'light', vuetify: 'nudger-v1' },
  { cookie: 'dark', vuetify: 'dark-v1' },
]

const open = async (page: Page, path: string, themeClass: RegExp) => {
  await page.goto(path, { waitUntil: 'networkidle' })
  await expect(page.locator('.v-application')).toHaveClass(themeClass)
  await expect(
    page.locator('.opendata-explore__category-link').first()
  ).toBeVisible()
  // Lazy sections render once scrolled into view.
  await page.evaluate(async () => {
    for (let y = 0; y < document.documentElement.scrollHeight; y += 600) {
      window.scrollTo(0, y)
      await new Promise(done => setTimeout(done, 80))
    }
    window.scrollTo(0, 0)
  })
  await page.waitForTimeout(800)
}

test.describe('design v1', () => {
  test.use({ baseURL: DESIGN_V1_URL })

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
              url: DESIGN_V1_URL,
            },
          ])
          await page.emulateMedia({
            colorScheme: theme.cookie as 'light' | 'dark',
          })
          await page.setViewportSize(viewport)
          await open(page, path, new RegExp(`v-theme--${theme.vuetify}`))

          const { failures, measured } = await page.evaluate(() => {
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
            const opacity = (element: Element) => {
              let value = 1
              for (
                let node: Element | null = element;
                node;
                node = node.parentElement
              ) {
                value *= Number(getComputedStyle(node).opacity)
              }
              return value
            }
            const result: string[] = []
            let count = 0

            for (const element of document.body.querySelectorAll('*')) {
              const text = [...element.childNodes]
                .filter(node => node.nodeType === Node.TEXT_NODE)
                .map(node => node.textContent?.trim())
                .join('')
              const style = getComputedStyle(element)
              if (
                !text ||
                element.getClientRects().length === 0 ||
                style.visibility === 'hidden' ||
                opacity(element) <= 0.35 ||
                element.closest(
                  'svg, [aria-hidden="true"], :disabled, [aria-disabled="true"]'
                )
              ) {
                continue
              }
              const fg = rgba(style.color)
              fg.a *= opacity(element)

              // Fills above the first gradient, its stops, then the fills under it down to an opaque one.
              const above: Array<ReturnType<typeof rgba>> = []
              const under: Array<ReturnType<typeof rgba>> = []
              let stops: Array<ReturnType<typeof rgba>> | null = null
              let onPhoto = false
              for (
                let node: Element | null = element;
                node;
                node = node.parentElement
              ) {
                const nodeStyle = getComputedStyle(node)
                if (nodeStyle.backgroundImage !== 'none') {
                  if (nodeStyle.backgroundImage.includes('url(')) {
                    onPhoto = true
                    break
                  }
                  stops ??= (
                    nodeStyle.backgroundImage.match(
                      /(rgba?|color)\([^)]+\)/g
                    ) ?? []
                  ).map(rgba)
                }
                const fill = rgba(nodeStyle.backgroundColor)
                if (fill.a > 0) (stops ? under : above).push(fill)
                if (fill.a >= 0.99) break
              }
              if (onPhoto) continue
              count += 1
              const base = under.reduceRight(
                (below, fill) => mix(fill.rgb, below, fill.a),
                [255, 255, 255]
              )
              const backgrounds = (stops ?? [{ rgb: base, a: 1 }]).map(stop =>
                above.reduceRight(
                  (below, fill) => mix(fill.rgb, below, fill.a),
                  mix(stop.rgb, base, stop.a)
                )
              )
              const ratio = Math.min(
                ...backgrounds.map(bg => {
                  const [high, low] = [
                    luminance(mix(fg.rgb, bg, fg.a)),
                    luminance(bg),
                  ].sort((x, y) => y - x)
                  return (high! + 0.05) / (low! + 0.05)
                })
              )
              const size = parseFloat(style.fontSize)
              const large =
                size >= 24 || (size >= 18.66 && Number(style.fontWeight) >= 700)
              if (ratio < (large ? 3 : 4.5)) {
                result.push(
                  `${element.tagName.toLowerCase()}.${[...element.classList].slice(0, 2).join('.')} "${text.slice(0, 40)}" ${ratio.toFixed(2)}:1`
                )
              }
            }
            return { failures: result, measured: count }
          })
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
})

test.describe('design v1 flag off', () => {
  test.use({ baseURL: DESIGN_V1_OFF_URL })

  test('flag off, the open data links, chip and stat notes keep their colours', async ({
    page,
  }) => {
    const themeColour = (name: string) =>
      page
        .locator('.v-application')
        .evaluate(
          (app, key) =>
            `rgb(${getComputedStyle(app).getPropertyValue(`--v-theme-${key}`).trim().split(',').join(', ')})`,
          name
        )

    await open(page, '/opendata', /v-theme--light/)
    const primary = await themeColour('primary')
    await expect(
      page.locator('.opendata-explore__category-link').first()
    ).toHaveCSS('color', primary)
    const soft = (await themeColour('text-neutral-soft')).replace(
      /^rgb\((.*)\)$/,
      'rgba($1, 0.9)'
    )
    await expect(
      page.locator('.opendata-stats__description').first()
    ).toHaveCSS('color', soft)

    await open(page, '/opendata/gtin', /v-theme--light/)
    await expect(page.locator('.dataset-download__badge').first()).toHaveCSS(
      'color',
      primary
    )
  })
})
