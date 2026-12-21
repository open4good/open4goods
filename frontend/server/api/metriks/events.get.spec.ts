// @vitest-environment node
// Routes of the /metriks sub-pages (GOU-4577), mounted on a real H3 app and called over HTTP: api routes send the
// api Metriks key, the CSS route the front-api one, neither comes back to the browser, and only a success is cached.
import { once } from 'node:events'
import http from 'node:http'
import type { AddressInfo } from 'node:net'

import { createApp, createRouter, eventHandler, toNodeListener } from 'h3'
import {
  afterAll,
  beforeAll,
  beforeEach,
  describe,
  expect,
  it,
  vi,
} from 'vitest'

const runtimeConfig = vi.hoisted(() => ({
  apiUrl: 'http://front-api.test:8082',
  metriksApiUrl: 'http://api.test:8081',
  metriksApiKey: 'api-metriks-key',
  metriksFrontApiKey: 'front-metriks-key',
}))

// Nitro auto-import of the route file, resolved by the Nuxt test transform.
vi.mock('#app/nuxt', () => ({ useRuntimeConfig: () => runtimeConfig }))

/**
 * Nitro `defineCachedFunction` with `swr: false`, reduced to what the routes rely on: a value is kept `maxAge`
 * seconds under `getKey`, a thrown error is not kept (nitropack `runtime/internal/cache`).
 */
const cacheOptions = vi.hoisted(() => [] as Array<Record<string, unknown>>)
const cache = new Map<string, { value: unknown; expires: number }>()
const defineCachedFunction = <A extends unknown[], R>(
  fn: (...args: A) => Promise<R>,
  opts: { maxAge: number; getKey: (...args: A) => string }
) => {
  cacheOptions.push(opts)
  return async (...args: A): Promise<R> => {
    const key = opts.getKey(...args)
    const hit = cache.get(key)
    if (hit && hit.expires > Date.now()) return hit.value as R
    const value = await fn(...args)
    cache.set(key, { value, expires: Date.now() + opts.maxAge * 1000 })
    return value
  }
}

const EVENTS = {
  schemaVersion: '2.0',
  period: { dateFrom: '2026-12-21', dateTo: '2026-12-21' },
  events: [
    {
      id: 'business.products.total',
      name: 'Produits en base',
      value: 1234,
      unit: 'count',
      status: 'ok',
    },
  ],
}

const fetchMock = vi.fn<typeof fetch>()
let server: http.Server
let port = 0

const send = (path: string) =>
  new Promise<{
    status: number
    headers: http.IncomingHttpHeaders
    body: string
  }>((resolve, reject) => {
    const request = http.request(
      { host: '127.0.0.1', port, path, method: 'GET' },
      response => {
        const chunks: Buffer[] = []
        response.on('data', chunk => chunks.push(chunk))
        response.on('end', () =>
          resolve({
            status: response.statusCode ?? 0,
            headers: response.headers,
            body: Buffer.concat(chunks).toString(),
          })
        )
      }
    )
    request.on('error', reject)
    request.end()
  })

const SOURCES = [
  'seo',
  'seo-templates',
  'functional',
  'system',
  'psi',
  'css',
] as const

beforeAll(async () => {
  vi.stubGlobal('defineEventHandler', eventHandler)
  vi.stubGlobal('defineCachedFunction', defineCachedFunction)
  vi.stubGlobal('fetch', fetchMock)
  vi.spyOn(console, 'error').mockImplementation(() => {})

  const router = createRouter({ preemptive: true })
  for (const source of SOURCES) {
    router.get(
      `/api/metriks/${source}`,
      (await import(`./${source}.get.ts`)).default
    )
  }
  const app = createApp()
  app.use(router.handler)

  server = http.createServer(toNodeListener(app))
  server.listen(0, '127.0.0.1')
  await once(server, 'listening')
  port = (server.address() as AddressInfo).port
})

afterAll(() => {
  server.close()
  vi.unstubAllGlobals()
})

beforeEach(() => {
  runtimeConfig.metriksApiKey = 'api-metriks-key'
  runtimeConfig.metriksFrontApiKey = 'front-metriks-key'
  cache.clear()
  fetchMock.mockReset()
  fetchMock.mockImplementation(async () => Response.json(EVENTS))
})

describe('/api/metriks sub-page routes', () => {
  it('caches one hour, without serving a stale response', () => {
    expect(cacheOptions).toEqual([
      expect.objectContaining({ maxAge: 3600, swr: false }),
    ])
  })

  it.each(['seo', 'seo-templates', 'functional', 'system', 'psi'])(
    '/%s reads api with the raw api Metriks key',
    async source => {
      const response = await send(`/api/metriks/${source}`)

      expect(fetchMock).toHaveBeenCalledTimes(1)
      const [input, init] = fetchMock.mock.calls[0]!
      expect(input).toBe(`http://api.test:8081/api/metriks/${source}`)
      expect(init?.method).toBe('GET')
      expect(new Headers(init?.headers).get('authorization')).toBe(
        'api-metriks-key'
      )
      expect(response.status).toBe(200)
      expect(response.headers['cache-control']).toBe('private, no-store')
      expect(JSON.parse(response.body)).toEqual(EVENTS)
      expect(response.body).not.toContain('api-metriks-key')
    }
  )

  it('/css reads front-api with the raw front-api Metriks key', async () => {
    const response = await send('/api/metriks/css')

    const [input, init] = fetchMock.mock.calls[0]!
    expect(input).toBe('http://front-api.test:8082/api/metriks/css')
    expect(new Headers(init?.headers).get('authorization')).toBe(
      'front-metriks-key'
    )
    expect(response.status).toBe(200)
    expect(response.body).not.toContain('front-metriks-key')
  })

  it('serves a second load from the cache, per source', async () => {
    await send('/api/metriks/seo')
    await send('/api/metriks/seo')
    await send('/api/metriks/psi')

    expect(fetchMock).toHaveBeenCalledTimes(2)
  })

  it('answers 503 without calling the upstream when its key is missing', async () => {
    runtimeConfig.metriksFrontApiKey = ''
    const css = await send('/api/metriks/css')
    const seo = await send('/api/metriks/seo')

    expect(css.status).toBe(503)
    expect(seo.status).toBe(200)
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })

  it.each([401, 500])(
    'answers 502 when the upstream answers %i, and asks again on the next load',
    async status => {
      fetchMock.mockImplementationOnce(
        async () =>
          new Response('upstream detail with api-metriks-key', { status })
      )
      const failed = await send('/api/metriks/system')
      const next = await send('/api/metriks/system')

      expect(failed.status).toBe(502)
      expect(failed.body).not.toContain('api-metriks-key')
      expect(next.status).toBe(200)
      expect(fetchMock).toHaveBeenCalledTimes(2)
    }
  )

  it('answers 502 when the upstream is unreachable, answers without events or not in JSON', async () => {
    fetchMock.mockRejectedValueOnce(new TypeError('fetch failed'))
    fetchMock.mockImplementationOnce(async () => Response.json({}))
    fetchMock.mockImplementationOnce(
      async () => new Response('<html>proxy error</html>', { status: 200 })
    )

    expect((await send('/api/metriks/functional')).status).toBe(502)
    expect((await send('/api/metriks/functional')).status).toBe(502)
    expect((await send('/api/metriks/functional')).status).toBe(502)
  })
})
