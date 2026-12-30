import { createHash } from 'node:crypto'
import { createServer, request as httpRequest } from 'node:http'
import type { AddressInfo } from 'node:net'

import { devices, expect, test, type Page } from '@playwright/test'

import { buildGtinBarcode } from '../../app/utils/_gtin-barcode'
import { EDITIONS, type Edition } from '../../shared/utils/editions'
import { buildOfflinePage } from '../../shared/utils/offline-page'

const SCANNED_GTIN = '8718863041000'

/**
 * What only a browser on the production build shows, first checked with Nuxt 4.7 (GOU-4843): the client
 * `$fetch` of the pages, the precache of the service worker, a browser library loaded on demand.
 */
test('an unsafe $fetch of the app carries the CSRF token', async ({ page }) => {
  // The assistant of the home page has its section under the first screen: its code comes with it (GOU-4982).
  const scripts: string[] = []
  page.on('request', request => {
    if (request.resourceType() === 'script') scripts.push(request.url())
  })
  await page.goto('/', { waitUntil: 'networkidle' })
  const atLoad = scripts.length
  await expect(page.locator('#home-assistant h2')).toBeAttached()
  await expect(page.locator('.nudge-wizard')).toHaveCount(0)

  await page.locator('#home-assistant').scrollIntoViewIfNeeded()
  await expect(page.locator('#home-assistant .nudge-wizard')).toBeVisible()
  expect(scripts.length).toBeGreaterThan(atLoad)

  // The assistant posts its search with a bare `$fetch`, which must be the client of
  // `app/plugins/csrf-fetch.ts`: Nuxt's own client sends no token and the server refuses the call.
  const posted = page.waitForResponse(
    response =>
      response.request().method() === 'POST' &&
      new URL(response.url()).pathname === '/api/products/cards'
  )
  await page
    .locator('.nudge-step-category__card')
    .filter({ hasText: 'Téléviseurs' })
    .first()
    .click()

  // The first question of the category, not the last steps: they come with its detail, that the list leaves out.
  await expect(
    page.locator('#home-assistant').getByRole('heading', { level: 2 }).last()
  ).toHaveText('Budget')

  const response = await posted
  expect(response.status()).toBe(200)
  expect(await response.request().headerValue('x-csrf-token')).toBeTruthy()
})

/** The worker claims the page once its precache is complete: only then does it answer the navigations. */
const waitForWorker = (page: Page) =>
  page.waitForFunction(() => navigator.serviceWorker.controller !== null)

/** The server HTML already shows the buttons: a click before the hydration is lost, `load` does not wait for it. */
const waitForHydration = (page: Page) =>
  page.waitForFunction(() => {
    const root = document.querySelector('#__nuxt') as
      (Element & { __vue_app__?: { $nuxt?: { isHydrating?: boolean } } }) | null
    return root?.__vue_app__?.$nuxt?.isHydrating === false
  })

const precacheOf = (origin: string) => `workbox-precache-v2-${origin}/`

/**
 * Every cache of the site by name, with the paths of its entries for the precache and `null` for any other one.
 * `caches.open` creates a missing cache: on a cache that the worker removes after `caches.keys()`, it would bring it back
 * empty, for good (GOU-5172). Only the precache is opened: no worker removes it.
 */
const readCaches = (page: Page, precache: string) =>
  page.evaluate(async precache => {
    const content: Record<string, string[] | null> = {}
    for (const name of await caches.keys()) {
      if (name !== precache) {
        content[name] = null
        continue
      }
      const requests = await (await caches.open(name)).keys()
      content[name] = requests.map(({ url }) => {
        const { pathname, search } = new URL(url)
        return `${pathname}${search}`
      })
    }
    return content
  }, precache)

/** What the service worker keeps: the offline page, under the MD5 of the pages of every edition, and nothing else. */
const expectOnlyOfflinePage = async (page: Page) => {
  const { origin } = new URL(page.url())
  const revision = createHash('md5')
    .update((Object.keys(EDITIONS) as Edition[]).map(buildOfflinePage).join(''))
    .digest('hex')
  const precache = precacheOf(origin)
  await expect
    .poll(() => readCaches(page, precache), { timeout: 20000 })
    .toEqual({ [precache]: [`/offline?__WB_REVISION__=${revision}`] })
}

const expectOfflinePage = async (page: Page) => {
  await page.goto(new URL('/contact', page.url()).href)

  await expect(page).toHaveTitle('Hors ligne | Nudger')
  await expect(page.locator('html')).toHaveAttribute('lang', 'fr-FR')
  await expect(
    page.getByRole('heading', { level: 1, name: 'Vous êtes hors ligne' })
  ).toBeVisible()
}

test('the first visit registers the service worker after `load`, for the offline page alone', async ({
  page,
}) => {
  // An image that does not answer holds the `load` event back.
  let releaseImage = () => {}
  const held = new Promise<void>(resolve => (releaseImage = resolve))
  await page.route('**/held-image.png', async route => {
    await held
    await route.abort()
  })
  await page.addInitScript(() => {
    document.addEventListener('DOMContentLoaded', () => {
      const image = new Image()
      image.src = '/held-image.png'
      document.body.append(image)
    })
  })

  await page.goto('/blog', { waitUntil: 'domcontentloaded' })
  await waitForHydration(page)
  await page.waitForTimeout(1500)
  expect(await page.evaluate(() => document.readyState)).toBe('interactive')
  expect(
    await page.evaluate(
      async () => (await navigator.serviceWorker.getRegistrations()).length
    )
  ).toBe(0)

  releaseImage()
  await waitForWorker(page)
  await expectOnlyOfflinePage(page)

  // The ready worker says nothing: a message covered the products and became the LCP (GOU-5474). Counted once, not
  // retried: a message that closes by itself must fail too.
  await page.waitForTimeout(1000)
  expect(
    await page.locator('.v-snackbar__wrapper, .pwa-prompts > *').count()
  ).toBe(0)
})

test('a navigation without network shows the offline page', async ({
  page,
  context,
}) => {
  await page.goto('/blog', { waitUntil: 'load' })
  await waitForWorker(page)

  await context.setOffline(true)
  await expectOfflinePage(page)
})

/** Stands for the worker of the releases before GOU-5141: same script URL, same caches, an offline page of its own. */
const EARLIER_WORKER = `
const PRECACHE = 'workbox-precache-v2-' + self.registration.scope
const CONTENT = {
  [PRECACHE]: ['/_nuxt/earlier.js', '/site.webmanifest?__WB_REVISION__=1', '/offline?__WB_REVISION__=1'],
  'nudger-images': ['/images/earlier.webp'],
  'nudger-api': ['/earlier-api'],
  'nudger-font-styles': ['/earlier.css'],
  'nudger-font-files': ['/earlier.woff2'],
  'nudger-static-cdn': ['/earlier-cdn.js'],
}
self.addEventListener('install', event => {
  self.skipWaiting()
  event.waitUntil(Promise.all(Object.entries(CONTENT).map(async ([name, urls]) => {
    const cache = await caches.open(name)
    await Promise.all(urls.map(url => cache.put(url, new Response('earlier'))))
  })))
})
self.addEventListener('activate', event => event.waitUntil(self.clients.claim()))
`

/**
 * The site on an origin of its own, first with the earlier worker, then with the one of the build, then unreachable.
 * Not `context.route` and `setOffline`: Playwright does not follow a worker that updates itself, and the navigations
 * of the new one still reached the server.
 */
const serveWithEarlierWorker = async (appURL: string) => {
  const app = new URL(appURL)
  let released = false
  const server = createServer((request, response) => {
    if (request.url === '/sw.js' && !released) {
      response.writeHead(200, {
        'Content-Type': 'text/javascript',
        'Cache-Control': 'no-store',
      })
      response.end(EARLIER_WORKER)
      return
    }
    const forwarded = httpRequest(
      {
        hostname: app.hostname,
        port: app.port,
        path: request.url,
        method: request.method,
        headers: request.headers,
      },
      answer => {
        response.writeHead(answer.statusCode ?? 502, answer.headers)
        answer.pipe(response)
      }
    )
    forwarded.on('error', () => response.destroy())
    request.pipe(forwarded)
  })
  await new Promise<void>(resolve => {
    server.listen(0, '127.0.0.1', resolve)
  })
  return {
    origin: `http://127.0.0.1:${(server.address() as AddressInfo).port}`,
    release: () => {
      released = true
    },
    cut: () => {
      server.close()
      server.closeAllConnections()
    },
  }
}

test('the update of an earlier service worker removes its caches without a reload', async ({
  page,
  baseURL,
}) => {
  const site = await serveWithEarlierWorker(baseURL!)
  try {
    await page.goto(`${site.origin}/blog`, { waitUntil: 'load' })
    await waitForWorker(page)
    const precache = precacheOf(site.origin)
    expect(Object.keys(await readCaches(page, precache)).sort()).toEqual([
      'nudger-api',
      'nudger-font-files',
      'nudger-font-styles',
      'nudger-images',
      'nudger-static-cdn',
      precache,
    ])

    site.release()
    let documents = 0
    page.on('request', request => {
      if (
        request.isNavigationRequest() &&
        request.frame() === page.mainFrame()
      ) {
        documents++
      }
    })
    await page.goto(`${site.origin}/blog`, { waitUntil: 'load' })
    await expectOnlyOfflinePage(page)
    // The reload of the plugin would follow the activation.
    await page.waitForTimeout(1000)
    expect(documents).toBe(1)

    site.cut()
    await expectOfflinePage(page)
  } finally {
    site.cut()
  }
})

test.describe('on a phone', () => {
  const { viewport, userAgent, isMobile, hasTouch } = devices['Pixel 7']
  test.use({ viewport, userAgent, isMobile, hasTouch })

  test('the barcode scanner says when there is no camera', async ({ page }) => {
    await page.goto('/', { waitUntil: 'load' })
    await waitForHydration(page)
    await page.locator('[data-test="search-scanner-button"]').first().click()

    await expect(
      page.locator('[data-test="pwa-barcode-status"]')
    ).not.toBeEmpty()
  })

  test('the barcode scanner reads an EAN next to something dark', async ({
    page,
  }) => {
    const { width, height, path } = buildGtinBarcode(SCANNED_GTIN)!
    // The camera films the barcode with a dark band on its left. No BarcodeDetector in this Chromium: ZXing reads it.
    await page.addInitScript(
      ({ width, height, path }) => {
        const canvas = document.createElement('canvas')
        canvas.width = 640
        canvas.height = 480
        const context = canvas.getContext('2d')!
        const scale = 4
        const draw = () => {
          context.resetTransform()
          context.fillStyle = '#fff'
          context.fillRect(0, 0, canvas.width, canvas.height)
          context.fillStyle = '#000'
          context.fillRect(0, 0, 60, canvas.height)
          context.translate(
            (canvas.width - width * scale) / 2 + 20,
            (canvas.height - height * scale) / 2
          )
          context.scale(scale, scale)
          context.fill(new Path2D(path))
        }
        draw()
        // A captured canvas only sends the frames that are drawn.
        setInterval(draw, 50)
        Object.defineProperty(navigator, 'mediaDevices', {
          value: { getUserMedia: async () => canvas.captureStream() },
        })
      },
      { width, height, path }
    )
    await page.goto('/', { waitUntil: 'load' })
    await waitForHydration(page)
    await page.locator('[data-test="search-scanner-button"]').first().click()

    await expect(page).toHaveURL(new RegExp(SCANNED_GTIN))
    await expect(page.locator('[data-test="pwa-barcode-scanner"]')).toHaveCount(
      0
    )
  })
})
