import { expect, test, type Page } from '@playwright/test'

/**
 * Documentation cards of /impact-score under the DA v1 (GOU-4211, beta remeasure GOU-4201): the tag chips read
 * #00DE9F on its own tonal underlay in light, 1.48:1. Measured in light (`nudger-v1`) and dark (`dark-v1`), at
 * 390 and 1440 px, against the effective background: the tonal underlay of a chip is a sibling of its text, not
 * an ancestor, so each ancestor's `__underlay` child is laid over its fill. Flag off, the chips keep `primary`.
 * A selected tag filter takes `primary` too (GOU-4210): it is measured once selected, with its check.
 */
// The default CI server renders the DA v1 (GOU-4203).
const DESIGN_V1_URL = `http://127.0.0.1:${process.env.CI_APP_PORT ?? 4108}`
// Same build with NUXT_PUBLIC_DESIGN_V1_ENABLED=false, read by the flag off test.
const DESIGN_V1_OFF_URL = `http://127.0.0.1:${process.env.CI_APP_DESIGN_V1_OFF_PORT ?? 4106}`
const PATH = '/impact-score'
const THEMES = [
  { cookie: 'light', vuetify: 'nudger-v1' },
  { cookie: 'dark', vuetify: 'dark-v1' },
] as const
const VIEWPORTS = [
  { width: 390, height: 844 },
  { width: 1440, height: 900 },
]

const open = async (page: Page, themeClass: RegExp) => {
  await page.goto(PATH, { waitUntil: 'networkidle' })
  await expect(page.locator('.v-application')).toHaveClass(themeClass)
  await page.locator('.docs-cards__tag').first().scrollIntoViewIfNeeded()
  await expect(page.locator('.docs-cards__tag').first()).toBeVisible()
}

/**
 * Selects the `impact-score` tag filter, carried by every card of the page, so the cards stay listed: only a
 * selected chip of the group takes its `color`.
 */
const selectFilter = async (page: Page) => {
  const filter = page
    .locator('.doc-browser-filters__chip')
    .filter({ hasText: /^\s*impact-score\s*$/ })
  await filter.click()
  await expect(filter).toHaveClass(/v-chip--selected/)
  return filter
}

test.describe('design v1', () => {
  test.use({ baseURL: DESIGN_V1_URL })

  for (const theme of THEMES) {
    for (const viewport of VIEWPORTS) {
      test(`${PATH} keeps the docs card texts and tags at AA in ${theme.vuetify} (${viewport.width} px)`, async ({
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
        await page.emulateMedia({ colorScheme: theme.cookie })
        await page.setViewportSize(viewport)
        await open(page, new RegExp(`v-theme--${theme.vuetify}`))
        const filter = await selectFilter(page)
        // The selection does not rest on colour alone.
        await expect(filter.locator('.v-chip__filter')).toBeVisible()

        const { failures, measured, tags } = await page.evaluate(() => {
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
              .reduce((sum, c, i) => sum + c * [0.2126, 0.7152, 0.0722][i]!, 0)
          const contrast = (x: number[], y: number[]) => {
            const [high, low] = [luminance(x), luminance(y)].sort(
              (a, b) => b - a
            )
            return (high! + 0.05) / (low! + 0.05)
          }
          const page = rgba(
            getComputedStyle(document.querySelector('.v-application')!)
              .backgroundColor
          ).rgb
          const result: string[] = []
          let count = 0
          let tagCount = 0

          const elements = [
            ...document.querySelectorAll(
              '.docs-cards__card, .doc-browser-filters__chip'
            ),
          ].flatMap(card => [card, ...card.querySelectorAll('*')])
          for (const element of elements) {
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
            // Fills from the text down to the first opaque one, each ancestor's underlay over its own fill.
            const fills: Array<ReturnType<typeof rgba>> = []
            for (
              let node: Element | null = element;
              node && !fills.some(fill => fill.a > 0.99);
              node = node.parentElement
            ) {
              const underlay = node.querySelector(
                ':scope > [class$="__underlay"]'
              )
              if (underlay) {
                const underlayStyle = getComputedStyle(underlay)
                const fill = rgba(underlayStyle.backgroundColor)
                fill.a *= Number(underlayStyle.opacity)
                if (fill.a > 0) fills.push(fill)
              }
              const fill = rgba(getComputedStyle(node).backgroundColor)
              if (fill.a > 0) fills.push(fill)
            }
            const bg = fills.reduceRight(
              (under, fill) => mix(fill.rgb, under, fill.a),
              page
            )
            const fg = rgba(style.color)
            const ratio = contrast(mix(fg.rgb, bg, fg.a), bg)
            const size = parseFloat(style.fontSize)
            const large =
              size >= 24 || (size >= 18.66 && Number(style.fontWeight) >= 700)
            count += 1
            if (element.closest('.docs-cards__tag')) tagCount += 1
            if (ratio < (large ? 3 : 4.5)) {
              result.push(
                `${element.tagName.toLowerCase()}.${[...element.classList].slice(0, 2).join('.')} "${text.slice(0, 40)}" ${ratio.toFixed(2)}:1`
              )
            }
          }
          return { failures: result, measured: count, tags: tagCount }
        })
        expect(failures).toEqual([])
        // The cards and their tags are rendered and read.
        expect(tags).toBeGreaterThan(0)
        expect(measured).toBeGreaterThan(tags)
      })
    }
  }
})

test.describe('design v1 flag off', () => {
  test.use({ baseURL: DESIGN_V1_OFF_URL })

  test('flag off, the docs card tags and a selected filter keep the primary colour', async ({
    page,
  }) => {
    await open(page, /v-theme--light/)
    const primary = await page
      .locator('.v-application')
      .evaluate(
        app =>
          `rgb(${getComputedStyle(app).getPropertyValue('--v-theme-primary').trim().split(',').join(', ')})`
      )
    await expect(page.locator('.docs-cards__tag').first()).toHaveCSS(
      'color',
      primary
    )
    const filter = await selectFilter(page)
    await expect(filter).toHaveCSS('color', primary)
    await expect(filter.locator('.v-chip__filter')).toHaveCount(0)
  })
})
