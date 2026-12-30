import { expect, test, type Page } from '@playwright/test'

/**
 * What a first visit downloads, on the production build (GOU-5142): no chunk prefetched from the server HTML, texts
 * kept one year by the browser, main image of the product page at the displayed size.
 */
const PRODUCT_PATH =
  '/televiseurs/8718863041000-television-philips-40pfs600912-2024'
const COVER = '15808763329093099305'
const ONE_YEAR = 'max-age=31536000'

const waitForHydration = (page: Page) =>
  page.waitForFunction(() => {
    const root = document.querySelector('#__nuxt') as
      (Element & { __vue_app__?: { $nuxt?: { isHydrating?: boolean } } }) | null
    return root?.__vue_app__?.$nuxt?.isHydrating === false
  })

/** Errors of the page itself: a file refused by the offline test network is not one. */
const collectErrors = (page: Page) => {
  const errors: string[] = []
  page.on('pageerror', error => errors.push(error.message))
  page.on('console', message => {
    if (
      message.type() === 'error' &&
      !message.text().startsWith('Failed to load resource')
    ) {
      errors.push(message.text())
    }
  })
  return errors
}

for (const path of ['/', '/televiseurs', PRODUCT_PATH]) {
  test(`the server HTML of ${path} prefetches no chunk`, async ({
    request,
  }) => {
    const response = await request.get(path)
    expect(response.status()).toBe(200)
    const html = await response.text()

    expect(html.match(/<link[^>]*rel="prefetch"[^>]*>/g) ?? []).toEqual([])
    expect(response.headers().link ?? '').not.toContain('prefetch')
    expect(html).toMatch(/<link[^>]*rel="modulepreload"/)
  })
}

test('the texts are cached one year, an unknown hash is not', async ({
  page,
  request,
}) => {
  const loaded = page.waitForResponse(/\/_i18n\/[^/]+\/fr-FR\/messages\.json/)
  await page.goto('/')
  const url = new URL((await loaded).url()).pathname

  const current = await request.get(url)
  expect(current.status()).toBe(200)
  expect(current.headers()['cache-control']).toBe(ONE_YEAR)

  const unknown = await request.get(
    url.replace(/\/_i18n\/[^/]+\//, '/_i18n/unknown0/')
  )
  expect(unknown.headers()['cache-control']).toBe('no-store')
})

for (const { name, width, density, expected } of [
  { name: 'phone', width: 392, density: 2, expected: 720 },
  { name: 'dense phone', width: 392, density: 3, expected: 1160 },
  { name: 'desktop', width: 1440, density: 1, expected: 580 },
  { name: 'dense desktop', width: 1440, density: 2, expected: 1160 },
]) {
  test(`${name}: one main image file, ${expected}px wide`, async ({
    browser,
  }) => {
    const context = await browser.newContext({
      viewport: { width, height: 844 },
      deviceScaleFactor: density,
      serviceWorkers: 'block',
    })
    const page = await context.newPage()
    // The stage image is square in the fixture; the thumbnails ask for 96px and 192px.
    const files = new Set<number>()
    page.on('request', request => {
      const size = request.url().match(/\/_ipx\/[^/]*s_(\d+)x\d+/)?.[1]
      if (size && Number(size) > 192 && request.url().includes(COVER)) {
        files.add(Number(size))
      }
    })
    await page.goto(PRODUCT_PATH, { waitUntil: 'load' })
    await waitForHydration(page)

    expect([...files]).toEqual([expected])
    // Never less than the box of the image at the density of the screen.
    const box = await page
      .locator('[data-testid="product-gallery-stage"] img')
      .evaluate(image => {
        const style = getComputedStyle(image)
        return (
          image.clientWidth -
          parseFloat(style.paddingLeft) -
          parseFloat(style.paddingRight)
        )
      })
    expect(expected).toBeGreaterThanOrEqual(Math.floor(box * density))
    await context.close()
  })
}

test('on-demand code and an internal navigation work without prefetch', async ({
  page,
}) => {
  const errors = collectErrors(page)
  await page.goto(PRODUCT_PATH, { waitUntil: 'load' })
  await waitForHydration(page)

  await page.locator('[data-testid="product-gallery-stage"] button').click()
  await expect(page.locator('.product-inline-gallery')).toBeVisible()
  await page.keyboard.press('Escape')
  await expect(page.locator('.product-inline-gallery')).toHaveCount(0)

  await page.locator('.product-hero__compare-button').click()
  await expect(page.locator('.product-hero__compare-button')).toHaveClass(
    /--active/
  )

  await page
    .locator('.product-hero__breadcrumbs a[href="/televiseurs"]')
    .first()
    .click()
  await expect(page).toHaveURL(/\/televiseurs$/)
  await expect(page.locator('h1')).toBeVisible()
  expect(errors).toEqual([])
})

/**
 * A chunk whose whole code is SVG paths of `@mdi/js`, after its comment lines: one per shared icon, or
 * the `mdi-icons` group of GOU-5637, before GOU-5643.
 */
const ICON_ONLY_CHUNK =
  /^(\/\/[^\n]*\n)*var [\w$]+=`M[^`]*`(,[\w$]+=`M[^`]*`)*;export\{[^}]*\};?\s*$/

test('phone: a product page loads at most 60 JavaScript files, none holding an icon only', async ({
  browser,
}) => {
  const context = await browser.newContext({
    viewport: { width: 392, height: 844 },
    deviceScaleFactor: 2,
    isMobile: true,
    hasTouch: true,
    serviceWorkers: 'block',
  })
  const page = await context.newPage()
  const scripts = new Map<string, Promise<string>>()
  page.on('response', response => {
    const path = new URL(response.url()).pathname
    if (/^\/_nuxt\/.+\.js$/.test(path) && !scripts.has(path)) {
      scripts.set(path, response.text())
    }
  })
  await page.goto(PRODUCT_PATH, { waitUntil: 'load' })
  await waitForHydration(page)
  await page.waitForLoadState('networkidle')

  const iconOnly = []
  for (const [path, body] of scripts) {
    if (ICON_ONLY_CHUNK.test(await body)) {
      iconOnly.push(path)
    }
  }
  expect(iconOnly).toEqual([])
  // 83 files before GOU-5637, 58 with its group of shared icons, 57 with the icons inlined (GOU-5643).
  expect(scripts.size).toBeLessThanOrEqual(60)
  await context.close()
})
