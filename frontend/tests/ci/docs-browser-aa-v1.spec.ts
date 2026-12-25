import { expect, test, type Page } from '@playwright/test'

/**
 * Tag filters of /docs-browser under the DA v1 (GOU-4210), the last page with these chips since the documentation
 * cards of /impact-score were removed (GOU-5254). Measured in light (`nudger-v1`) and dark (`dark-v1`), at
 * 390 and 1440 px, against the effective background: the tonal underlay of a chip is a sibling of its text, not
 * an ancestor, so each ancestor's `__underlay` child is laid over its fill.
 * A selected tag filter takes `primary`: it is measured once selected, with its check.
 */
const PATH = '/docs-browser'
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
  // On a phone the filters are in a drawer.
  const toggle = page.locator('.docs-browser__toggle')
  if (await toggle.isVisible()) await toggle.click()
  await expect(
    page.locator('.doc-browser-filters__chip').first()
  ).toBeInViewport()
}

/** Only a selected chip of the group takes its `color`. */
const selectFilter = async (page: Page) => {
  const filter = page
    .locator('.doc-browser-filters__chip')
    .filter({ hasText: /^\s*frontend\s*$/ })
  await filter.click()
  await expect(filter).toHaveClass(/v-chip--selected/)
  return filter
}

for (const theme of THEMES) {
  for (const viewport of VIEWPORTS) {
    test(`${PATH} keeps the tag filters at AA in ${theme.vuetify} (${viewport.width} px)`, async ({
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
      await page.emulateMedia({ colorScheme: theme.cookie })
      await page.setViewportSize(viewport)
      await open(page, new RegExp(`v-theme--${theme.vuetify}`))
      const filter = await selectFilter(page)
      // The selection does not rest on colour alone.
      await expect(filter.locator('.v-chip__filter')).toBeVisible()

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
            .map(s => (s <= 0.03928 ? s / 12.92 : ((s + 0.055) / 1.055) ** 2.4))
            .reduce((sum, c, i) => sum + c * [0.2126, 0.7152, 0.0722][i]!, 0)
        const contrast = (x: number[], y: number[]) => {
          const [high, low] = [luminance(x), luminance(y)].sort((a, b) => b - a)
          return (high! + 0.05) / (low! + 0.05)
        }
        const page = rgba(
          getComputedStyle(document.querySelector('.v-application')!)
            .backgroundColor
        ).rgb
        const result: string[] = []
        let count = 0

        const elements = [
          ...document.querySelectorAll('.doc-browser-filters__chip'),
        ].flatMap(chip => [chip, ...chip.querySelectorAll('*')])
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
          if (ratio < (large ? 3 : 4.5)) {
            result.push(
              `${element.tagName.toLowerCase()}.${[...element.classList].slice(0, 2).join('.')} "${text.slice(0, 40)}" ${ratio.toFixed(2)}:1`
            )
          }
        }
        return { failures: result, measured: count }
      })
      expect(failures).toEqual([])
      // The chips are rendered and read.
      expect(measured).toBeGreaterThan(1)
    })
  }
}
