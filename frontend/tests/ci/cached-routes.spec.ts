import { spawn, type ChildProcess } from 'node:child_process'
import { once } from 'node:events'
import { createServer, type Server } from 'node:http'
import type { AddressInfo } from 'node:net'

import { expect, test, type APIRequestContext } from '@playwright/test'

// The `cachedEventHandler` routes really are stored by Nitro (GOU-5160): it silently stores nothing when `Vary` names a
// header missing from `varies`. On the build, with an own app server of one worker, as each worker has its own cache.
const APP_PORT = Number(process.env.CI_CACHED_ROUTES_APP_PORT ?? 4106)
const APP_URL = `http://127.0.0.1:${APP_PORT}`

/** Answers of front-api, which name the edition they are for. */
const ANSWERS: Record<string, (edition: string) => unknown> = {
  '/products/8447562034692': bestName => ({
    fullSlug: '/lave-linges/8447562034692',
    base: { vertical: 'washing-machine' },
    identity: { bestName },
    scores: { scores: { ECOSCORE: { value: 15 } } },
    offers: { bestNewOffer: { price: 250, currency: 'EUR' } },
  }),
  '/category/navigation': title => ({ category: { title } }),
  '/category': id => [{ id }],
  '/stats/categories': edition => ({
    productsCountByCategory: { [edition]: 1 },
  }),
  '/commercial-events': label => [
    { label, startDate: '2026-01-07', endDate: '2026-02-03' },
  ],
  '/assistant-configs': id => [{ id }],
}

let frontApi: Server
let app: ChildProcess
let failing = false
/** Requests received by front-api. */
let calls: string[] = []

const answers = async (url: string) => {
  try {
    await fetch(url)
    return true
  } catch {
    return false
  }
}

/** Opens a route on the host of an edition, with the number of front-api calls it says it made. */
const open = async (
  request: APIRequestContext,
  route: string,
  host = 'nudger.fr'
) => {
  calls = []
  const response = await request.get(`${APP_URL}${route}`, {
    headers: { 'x-forwarded-host': host },
  })
  const timing = response.headers()['server-timing'] ?? ''
  return {
    status: response.status(),
    body: await response.text(),
    timing: /desc="(\d+ calls)"/.exec(timing)?.[1],
    calls,
  }
}

test.describe('server routes kept in the Nitro cache', () => {
  test.beforeAll(async () => {
    test.setTimeout(60000)
    frontApi = createServer((req, res) => {
      const url = new URL(req.url ?? '/', 'http://front-api')
      calls.push(url.pathname)
      const known = !['tele-viseurs'].includes(
        url.searchParams.get('path') ?? ''
      )
      const answer = known ? ANSWERS[url.pathname] : undefined
      res.writeHead(failing ? 503 : answer ? 200 : 404, {
        'content-type': 'application/json',
      })
      res.end(
        JSON.stringify(
          failing || !answer
            ? {}
            : answer(url.searchParams.get('edition') ?? 'none')
        )
      )
    })
    await new Promise<void>(resolve =>
      frontApi.listen(0, '127.0.0.1', () => resolve())
    )

    expect(
      await answers(APP_URL),
      `port ${APP_PORT} is taken: set CI_CACHED_ROUTES_APP_PORT`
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
        NUXT_PUBLIC_EDITION_HOSTS:
          'nudger.fr=fr-FR,nudger.at=de-AT,nudger.be=fr-BE',
      },
    })
    await expect
      .poll(() => answers(`${APP_URL}/robots.txt`), { timeout: 25000 })
      .toBe(true)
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
    failing = false
  })

  for (const [route, call] of [
    ['/api/categories/navigation', '/category/navigation'],
    ['/api/categories', '/category'],
    ['/api/stats/categories', '/stats/categories'],
    ['/api/commercial-events', '/commercial-events'],
    ['/api/assistant-configs', '/assistant-configs'],
  ] as const) {
    test(`${route}: one front-api call per edition, a failure is not stored`, async ({
      request,
    }) => {
      for (const [host, edition] of [
        ['nudger.fr', 'fr-FR'],
        ['nudger.at', 'de-AT'],
      ] as const) {
        const first = await open(request, route, host)
        expect(first).toMatchObject({
          status: 200,
          timing: '1 calls',
          calls: [call],
        })
        expect(first.body).toContain(edition)
        expect(await open(request, route, host)).toEqual({
          status: 200,
          body: first.body,
          timing: '0 calls',
          calls: [],
        })
      }

      failing = true
      expect((await open(request, route, 'nudger.be')).status).toBe(503)
      failing = false
      const recovered = await open(request, route, 'nudger.be')
      expect(recovered).toMatchObject({ status: 200, calls: [call] })
      expect(recovered.body).toContain('fr-BE')
      expect((await open(request, route, 'nudger.be')).calls).toEqual([])
    })
  }

  test('/api/home/featured-product: one front-api call per edition, a failure pauses the calls', async ({
    request,
  }) => {
    const route = '/api/home/featured-product'
    const call = '/products/8447562034692'
    for (const [host, edition] of [
      ['nudger.fr', 'fr-FR'],
      ['nudger.at', 'de-AT'],
    ] as const) {
      const first = await open(request, route, host)
      expect(first).toMatchObject({ status: 200, calls: [call] })
      expect(first.body).toContain(edition)
      expect(await open(request, route, host)).toMatchObject({
        status: 200,
        body: first.body,
        calls: [],
      })
    }

    failing = true
    const failed = await open(request, route, 'nudger.be')
    expect(failed.status).toBe(503)
    expect(failed.calls).toHaveLength(3)
    expect(await open(request, route, 'nudger.be')).toMatchObject({
      status: 503,
      calls: [],
    })
  })

  test('navigation: an unknown path does not get the entry of a path that differs by its punctuation', async ({
    request,
  }) => {
    const route = '/api/categories/navigation?path='
    expect((await open(request, `${route}televiseurs`)).status).toBe(200)
    expect((await open(request, `${route}televiseurs`)).calls).toEqual([])
    expect((await open(request, `${route}tele-viseurs`)).status).toBe(404)
  })
})
