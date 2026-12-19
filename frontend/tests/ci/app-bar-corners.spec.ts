import { expect, test, type Page } from '@playwright/test'

/**
 * Rounded bottom corners of the app bar, at scroll 0. Fails when a corner shows another colour than the
 * surface just under the bar (the grey page background over the gradient of the home page, for instance).
 * Read on pixels: a shadow or a border image painted outside the box is not in the DOM geometry.
 */
const APP_URL = `http://127.0.0.1:${process.env.CI_APP_PORT ?? 4108}`
const PAGES = [
  '/',
  '/televiseurs',
  '/categories',
  '/rechercher?q=lave-linge',
  '/televiseurs/oled-qled-ou-led-quelle-dalle-de-tv-choisir',
]
// Their banner is not flush with the bar: inside the article card, the docs column, a container.
const DETACHED_BANNER_PAGES = [
  '/blog/quelle-taille-de-tv-choisir-pour-son-salon',
  '/docs/impact-score/overview',
  '/impact-score/versions',
]
const WIDTHS = [390, 1440]
// Largest gap of a channel. The gradient and the image of `/categories` move by 5 at most over the 20 px
// compared; the page background and the white banner are 11 apart, in light and in dark.
const TOLERANCE = 6

type Point = [x: number, y: number]

const readPixels = async (page: Page, points: Point[]) => {
  const { width } = page.viewportSize()!
  const png = await page.screenshot({
    clip: { x: 0, y: 0, width, height: 200 },
    animations: 'disabled',
  })
  // Decoded in a blank page, out of the CSP of the app.
  const decoder = await page.context().newPage()
  const pixels = await decoder.evaluate(
    async ({ base64, points }) => {
      const image = new Image()
      image.src = `data:image/png;base64,${base64}`
      await image.decode()
      const canvas = document.createElement('canvas')
      canvas.width = image.width
      canvas.height = image.height
      const context = canvas.getContext('2d')!
      context.drawImage(image, 0, 0)
      return points.map(([x, y]) => [
        ...context.getImageData(x, y, 1, 1).data.slice(0, 3),
      ])
    },
    { base64: png.toString('base64'), points }
  )
  await decoder.close()
  return pixels
}

const distance = (a: number[], b: number[]) =>
  Math.max(...a.map((channel, i) => Math.abs(channel - b[i]!)))

test.use({ baseURL: APP_URL })

for (const theme of ['light', 'dark'] as const) {
  for (const width of WIDTHS) {
    for (const path of PAGES) {
      test(`${path} runs under the corners of the app bar (${theme}, ${width} px)`, async ({
        page,
        context,
      }) => {
        await context.addCookies([
          { name: 'open4goods-preferred-theme', value: theme, url: APP_URL },
        ])
        await page.setViewportSize({ width, height: 900 })
        await page.goto(path, { waitUntil: 'networkidle' })
        // The server HTML of the home page holds a fallback without background, the hero comes at hydration.
        await expect(page.locator('.home-hero-fallback')).toHaveCount(0)
        // The shadow of the bar darkens the surface by a varying amount, the reading progress of a
        // guide draws a line under the bar.
        await page.addStyleTag({
          content: `.main-menu-app-bar { box-shadow: none !important }
            .v-progress-linear { visibility: hidden !important }`,
        })

        const bar = (await page.locator('.main-menu-app-bar').boundingBox())!
        const bottom = bar.y + bar.height
        // Outside the 40 px radius, and above the content, which starts 8 px higher than the bottom of the bar
        // at 390 px.
        const corner = bottom - 12
        const right = await page.evaluate(
          () => document.documentElement.clientWidth - 3
        )
        const [left, underLeft, rightCorner, underRight] = await readPixels(
          page,
          [
            [2, corner],
            [2, bottom + 8],
            [right, corner],
            [right, bottom + 8],
          ]
        )
        expect(distance(left!, underLeft!)).toBeLessThanOrEqual(TOLERANCE)
        expect(distance(rightCorner!, underRight!)).toBeLessThanOrEqual(
          TOLERANCE
        )
      })
    }
  }
}

for (const path of DETACHED_BANNER_PAGES) {
  test(`${path} keeps its detached banner in its box`, async ({ page }) => {
    await page.goto(path, { waitUntil: 'load' })
    await expect(page.getByTestId('page-banner')).toHaveCSS(
      'box-shadow',
      'none'
    )
  })
}
