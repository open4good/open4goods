import { spawn, type ChildProcess } from 'node:child_process'
import { once } from 'node:events'
import { createServer, type Server } from 'node:http'
import type { AddressInfo } from 'node:net'

import { expect, test, type APIRequestContext } from '@playwright/test'

// A page whose internal call fails during the render never reaches the shared cache, and only that page (GOU-4961).
// On the build: the page, the server routes and the client that links them are three bundles, and the last test needs
// two renders in the same process. Own app server for that reason (one worker), behind a front-api that fails or
// waits on demand and otherwise relays the shared stub.
const STUB_URL = `http://127.0.0.1:${process.env.STUB_FRONT_API_PORT ?? 4107}`
const APP_PORT = Number(process.env.CI_DEGRADED_CACHE_APP_PORT ?? 4104)
const APP_URL = `http://127.0.0.1:${APP_PORT}`

const PRODUCT_PATH =
  '/televiseurs/8718863041000-television-philips-40pfs600912-2024'
const PRODUCT_CALL = '/products/8718863041000'
const STATS_CALL = '/category/tv/impact-score-stats'
const EVENTS_CALL = '/commercial-events'
const OPENDATA_CALL = '/opendata'

const PUBLIC = /^public, max-age=0, s-maxage=\d+/

let frontApi: Server
let app: ChildProcess
/** front-api paths answered with a 503. */
const failing = new Set<string>()
/** front-api paths whose answer waits for the promise. */
const held = new Map<string, Promise<void>>()
/** Paths received by front-api. */
let calls: string[] = []

/** Holds the answers of a front-api path until the returned function is called. */
const hold = (path: string) => {
  let release = () => {}
  held.set(path, new Promise<void>(resolve => (release = resolve)))
  return release
}

const answers = async (url: string) => {
  try {
    await fetch(url)
    return true
  } catch {
    return false
  }
}

const open = async (
  request: APIRequestContext,
  path: string,
  headers: Record<string, string> = {}
) => {
  const response = await request.get(`${APP_URL}${path}`, {
    headers,
    maxRedirects: 0,
  })
  return {
    status: response.status(),
    cacheControl: response.headers()['cache-control'],
    cdnCacheControl: response.headers()['cloudflare-cdn-cache-control'],
    html: await response.text(),
  }
}

test.describe('shared cache of a page whose internal call fails', () => {
  test.beforeAll(async ({ request }) => {
    test.setTimeout(60000)
    frontApi = createServer(async (req, res) => {
      const path = new URL(req.url ?? '/', STUB_URL).pathname
      const body: Buffer[] = []
      for await (const chunk of req) {
        body.push(chunk)
      }
      calls.push(path)
      await held.get(path)
      if (failing.has(path)) {
        res.writeHead(503, { 'content-type': 'application/json' })
        res.end('{}')
        return
      }
      const answer = await fetch(`${STUB_URL}${req.url}`, {
        method: req.method,
        headers: { 'content-type': 'application/json' },
        body: body.length ? Buffer.concat(body) : undefined,
      })
      res.writeHead(answer.status, { 'content-type': 'application/json' })
      res.end(await answer.text())
    })
    await new Promise<void>(resolve =>
      frontApi.listen(0, '127.0.0.1', () => resolve())
    )

    expect(
      await answers(APP_URL),
      `port ${APP_PORT} is taken: set CI_DEGRADED_CACHE_APP_PORT`
    ).toBe(false)
    app = spawn(process.execPath, ['.output/server/index.mjs'], {
      // Own process group: the cluster primary does not pass the signal to its worker.
      detached: true,
      stdio: 'ignore',
      env: {
        ...process.env,
        HOST: '127.0.0.1',
        PORT: String(APP_PORT),
        NODE_ENV: 'production',
        NITRO_CLUSTER_WORKERS: '1',
        NUXT_API_URL: `http://127.0.0.1:${(frontApi.address() as AddressInfo).port}`,
      },
    })
    await expect
      .poll(() => answers(`${APP_URL}/robots.txt`), { timeout: 25000 })
      .toBe(true)

    // The first product page of a process blocks it for about a second (6 s before GOU-4969, and its internal calls often
    // failed: a real `no-store`, which is not the one under test).
    await open(request, PRODUCT_PATH)
  })

  test.afterAll(async () => {
    if (app?.pid && app.exitCode === null) {
      const exited = once(app, 'exit')
      process.kill(-app.pid, 'SIGTERM')
      await exited
    }
    frontApi?.closeAllConnections()
    frontApi?.close()
  })

  test.beforeEach(() => {
    failing.clear()
    held.clear()
    calls = []
  })

  for (const [name, path, failure, status] of [
    ['method page', '/televiseurs/ecoscore', STATS_CALL, 200],
    ['editorial block of a category', '/televiseurs', STATS_CALL, 200],
    ['product page', PRODUCT_PATH, PRODUCT_CALL, 503],
    ['events of the product page', PRODUCT_PATH, EVENTS_CALL, 200],
  ] as const) {
    test(`${name}: 503 of ${failure}`, async ({ request }) => {
      failing.add(failure)
      const degraded = await open(request, path)
      expect(calls).toContain(failure)
      expect(degraded.status).toBe(status)
      expect(degraded.cacheControl).toBe('no-store')
      expect(degraded.cdnCacheControl).toBeUndefined()

      failing.clear()
      const healthy = await open(request, path)
      expect(healthy.status).toBe(200)
      expect(healthy.cacheControl).toMatch(PUBLIC)
    })
  }

  test('a signed-in visitor gets the product page, never cached', async ({
    request,
  }) => {
    const { status, cacheControl, html } = await open(request, PRODUCT_PATH, {
      cookie: 'access_token=x',
    })
    expect(status).toBe(200)
    expect(cacheControl).toBe('private, no-store')
    expect(html).toContain('40PFS6009/12')
  })

  test('two renders at once: the failure of one leaves the other cacheable', async ({
    request,
  }) => {
    const releaseProduct = hold(PRODUCT_CALL)
    const releaseOpendata = hold(OPENDATA_CALL)
    failing.add(EVENTS_CALL)

    // The product page waits for its product, the other render starts meanwhile and is still
    // running when the product page makes the call that fails.
    const product = open(request, PRODUCT_PATH)
    await expect.poll(() => calls).toContain(PRODUCT_CALL)
    const opendata = open(request, '/opendata')
    await expect.poll(() => calls).toContain(OPENDATA_CALL)
    expect(calls).not.toContain(EVENTS_CALL)
    releaseProduct()
    const degraded = await product
    releaseOpendata()
    const healthy = await opendata

    expect(calls).toContain(EVENTS_CALL)
    expect.soft(degraded.status).toBe(200)
    expect.soft(degraded.cacheControl).toBe('no-store')
    expect.soft(healthy.status).toBe(200)
    expect.soft(healthy.cacheControl).toMatch(PUBLIC)
  })
})
