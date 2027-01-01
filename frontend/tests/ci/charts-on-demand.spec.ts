import { expect, test, type Page } from '@playwright/test'

import { replayOnFreeze } from './chromium-freeze'
import { scrollThrough } from './scroll-through'

/**
 * ECharts loads with the charts and only with them, on the production build (GOU-5266): the chunk groups of
 * `nuxt.config.ts` had put Vue in its file, which every page then downloaded before hydration.
 * `scripts/check-entry-chunk-size.mjs` checks the entry; this spec checks what a page downloads, and that each kind of
 * chart is still drawn from the new chunks.
 */
const ECHARTS_MARKER = '_echarts_instance_'
const PRODUCT_PATH =
  '/televiseurs/8718863041000-television-philips-40pfs600912-2024'

/** Scripts of the page that hold ECharts, and errors of the page itself. */
const watch = (page: Page) => {
  const scripts: Promise<{ url: string; hasECharts: boolean }>[] = []
  const errors: string[] = []
  page.on('response', response => {
    if (/\/_nuxt\/[^/]+\.js$/.test(new URL(response.url()).pathname)) {
      scripts.push(
        response.text().then(
          text => ({
            url: response.url(),
            hasECharts: text.includes(ECHARTS_MARKER),
          }),
          // The body of a response the page dropped on a navigation cannot be read.
          () => ({ url: response.url(), hasECharts: false })
        )
      )
    }
  })
  page.on('pageerror', error => errors.push(error.message))
  return {
    errors,
    echartsFiles: async () => {
      const loaded = await Promise.all(scripts)
      expect(loaded.length).toBeGreaterThan(0)
      return loaded.filter(({ hasECharts }) => hasECharts).map(({ url }) => url)
    },
  }
}

const waitForHydration = (page: Page) =>
  page.waitForFunction(() => {
    const root = document.querySelector('#__nuxt') as
      (Element & { __vue_app__?: { $nuxt?: { isHydrating?: boolean } } }) | null
    return root?.__vue_app__?.$nuxt?.isHydrating === false
  })

/** A canvas ECharts created and painted, not an empty one. */
const expectDrawn = async (page: Page, selector: string) => {
  const canvas = page.locator(`${selector} canvas`).first()
  await canvas.scrollIntoViewIfNeeded()
  await expect(canvas).toBeVisible()
  await expect
    .poll(() =>
      canvas.evaluate(node => {
        const { width, height } = node as HTMLCanvasElement
        const pixels = (node as HTMLCanvasElement)
          .getContext('2d')!
          .getImageData(0, 0, width, height).data
        return pixels.some(value => value !== 0)
      })
    )
    .toBe(true)
}

test.use({ serviceWorkers: 'block' })

for (const path of ['/', '/contact', '/televiseurs']) {
  test(`${path} does not download ECharts`, async ({ page }) => {
    const { errors, echartsFiles } = watch(page)
    await page.goto(path, { waitUntil: 'load' })
    await waitForHydration(page)
    await page.waitForLoadState('networkidle')

    expect(await echartsFiles()).toEqual([])
    expect(errors).toEqual([])
  })
}

test('the product page draws its impact and price charts', async ({
  page: firstPage,
}) => {
  await replayOnFreeze(firstPage, async ({ page }) => {
    const { errors, echartsFiles } = watch(page)
    await page.goto(PRODUCT_PATH, { waitUntil: 'load' })
    await waitForHydration(page)
    await scrollThrough(page)

    await expectDrawn(page, '.impact-radar__chart')
    await expectDrawn(page, '.product-price__chart')
    expect(await echartsFiles()).toHaveLength(1)
    expect(errors).toEqual([])
  })
})

// GOU-5827: the sentence is in the server HTML, the curve of the score is folded and comes on demand.
test('the product page draws the history of its score when it is opened', async ({
  page: firstPage,
}) => {
  await replayOnFreeze(firstPage, async ({ page }) => {
    const { errors } = watch(page)
    const response = await page.goto(
      '/lave-vaisselles/7333394156125-lave-vaisselle-electrolux-e62lc100s911572168',
      { waitUntil: 'load' }
    )
    expect(await response!.text()).toContain(
      'Note passée de 12,4 à 11,8 le 19 janvier 2027 : la méthode est passée en version 3.'
    )
    await waitForHydration(page)
    await scrollThrough(page)

    const history = page.getByTestId('impact-history')
    await expect(history.locator('canvas')).toHaveCount(0)
    await history.getByRole('button').click()
    await expectDrawn(page, '.impact-history__chart')
    expect(errors).toEqual([])
  })
})

test('the product page has no history of its score under version 2 of the method', async ({
  request,
}) => {
  const response = await request.get(
    '/lave-vaisselles/7333394145372-lave-vaisselle-electrolux-e62lb200s'
  )
  const html = await response.text()
  // The section is there, without the block.
  expect(html).toContain('class="product-impact"')
  expect(html).not.toContain('data-testid="impact-history"')
})

// GOU-5324: the price history was hidden up to 768 px, although the button of the page promises it.
for (const width of [390, 768]) {
  test.describe(`${width} px touch screen`, () => {
    test.use({
      viewport: { width, height: 844 },
      isMobile: true,
      hasTouch: true,
    })

    test('the price history is drawn, fits the screen and lets a finger scroll the page', async ({
      page: firstPage,
    }) => {
      await replayOnFreeze(firstPage, async ({ page }) => {
        const { errors } = watch(page)
        await page.goto(PRODUCT_PATH, { waitUntil: 'load' })
        await waitForHydration(page)
        await scrollThrough(page)
        await expectDrawn(page, '.product-price__chart')

        const chart = page.locator('.product-price__chart').first()
        const { left, right } = await chart.evaluate(element => {
          element.scrollIntoView({ block: 'center', behavior: 'instant' })
          return element.getBoundingClientRect()
        })
        expect(left).toBeGreaterThanOrEqual(0)
        expect(right).toBeLessThanOrEqual(width)
        expect(
          await page.evaluate(() => document.documentElement.scrollWidth)
        ).toBeLessThanOrEqual(width)

        // Real touch events: `page.mouse` would not scroll, nor go through the touch handlers of ECharts.
        const box = (await chart.boundingBox())!
        const x = box.x + box.width / 2
        const y = box.y + box.height / 2
        const before = await page.evaluate(() => window.scrollY)
        const cdp = await page.context().newCDPSession(page)
        await cdp.send('Input.dispatchTouchEvent', {
          type: 'touchStart',
          touchPoints: [{ x, y }],
        })
        for (let step = 1; step <= 10; step++) {
          await cdp.send('Input.dispatchTouchEvent', {
            type: 'touchMove',
            touchPoints: [{ x, y: y - step * 15 }],
          })
        }
        await cdp.send('Input.dispatchTouchEvent', {
          type: 'touchEnd',
          touchPoints: [],
        })
        await expect
          .poll(() => page.evaluate(() => window.scrollY))
          .toBeGreaterThan(before + 50)
        expect(errors).toEqual([])
      })
    })
  })
}

test('an article shows its bar chart, an SVG that needs no ECharts', async ({
  page,
}) => {
  const { errors, echartsFiles } = watch(page)
  await page.goto('/blog/quel-volume-de-four-choisir', { waitUntil: 'load' })
  await waitForHydration(page)

  await expect(page.locator('.content-bar-chart__svg').first()).toBeVisible()
  await expect(page.locator('.content-bar-chart__bar').first()).toBeVisible()
  expect(await echartsFiles()).toEqual([])
  expect(errors).toEqual([])
})

test('a buying guide draws its brand share chart', async ({ page }) => {
  const { errors, echartsFiles } = watch(page)
  await page.route('**/api/products/search', route =>
    route.fulfill({
      json: {
        aggregations: [
          {
            name: 'attributes.referentielAttributes.BRAND',
            buckets: [
              { key: 'BOSCH', count: 120 },
              { key: 'BEKO', count: 80 },
            ],
          },
        ],
      },
    })
  )
  // In-app navigation: the browser then asks for the brands itself, and gets the answer above.
  await page.goto('/contact', { waitUntil: 'load' })
  await waitForHydration(page)
  await page.evaluate(() => {
    const root = document.querySelector('#__nuxt') as Element & {
      __vue_app__: { $nuxt: { $router: { push: (path: string) => unknown } } }
    }
    root.__vue_app__.$nuxt.$router.push(
      '/televiseurs/meilleur-televiseur-caravane-camping-car'
    )
  })

  await expectDrawn(page, '.dataviz-chart__canvas')
  expect(await echartsFiles()).toHaveLength(1)
  expect(errors).toEqual([])
})

test('/metriks draws its daily charts', async ({ page, context, baseURL }) => {
  const { errors } = watch(page)
  // The pages read the roles from the cookie without its signature; the figures are answered here, not by the server.
  const token = [
    { alg: 'HS256' },
    {
      sub: 'metriks',
      roles: ['ROLE_SITEEDITOR'],
      exp: Math.floor(Date.now() / 1000) + 3600,
    },
  ]
    .map(part => Buffer.from(JSON.stringify(part)).toString('base64url'))
    .concat('unsigned')
    .join('.')
  await context.addCookies([
    { name: 'access_token', value: token, url: baseURL! },
  ])
  const days = Array.from({ length: 56 }, (_, index) => ({
    date: new Date(Date.UTC(2026, 9, 26 + index)).toISOString().slice(0, 10),
    visitors: 100 + index,
    visits: 120 + index,
    pageviews: 300 + index,
    clicks: 10 + index,
    commissionPending: 1,
    commissionValidated: 1,
    sales: 1,
    raw: null,
  }))
  await page.route('**/api/metriks/live', route =>
    route.fulfill({
      json: {
        generatedAt: '2026-12-21T07:00:00Z',
        zone: 'Europe/Paris',
        firstDay: days[0]!.date,
        lastDay: days.at(-1)!.date,
        sources: [
          { id: 'plausible', kind: 'traffic', status: 'ok', message: null },
        ],
        days,
        networks: [],
        windows: {},
        merchantDays: null,
        sales: null,
        originClicks: null,
      },
    })
  )
  await page.goto('/metriks', { waitUntil: 'load' })

  await expectDrawn(page, '.metriks-chart__canvas')
  expect(errors).toEqual([])
})
