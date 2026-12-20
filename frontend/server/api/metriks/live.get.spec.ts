// @vitest-environment node
// Route /api/metriks/live (GOU-4575), mounted on a real H3 app and called over HTTP: the Metriks key goes
// to api, never back to the browser.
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
  metriksApiUrl: 'http://api.test:8081',
  metriksApiKey: 'metriks-key-value',
}))

// Nitro auto-import of the route file, resolved by the Nuxt test transform.
vi.mock('#app/nuxt', () => ({ useRuntimeConfig: () => runtimeConfig }))

const LIVE = {
  generatedAt: '2026-12-21T07:00:00Z',
  zone: 'Europe/Paris',
  firstDay: '2026-10-26',
  lastDay: '2026-12-20',
  sources: [
    {
      id: 'awin',
      kind: 'revenue',
      status: 'error',
      message: 'Credential manquant',
    },
  ],
  days: [],
  networks: [],
  windows: {},
  merchantDays: null,
  sales: null,
  originClicks: null,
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

beforeAll(async () => {
  vi.stubGlobal('defineEventHandler', eventHandler)
  vi.stubGlobal('fetch', fetchMock)
  vi.spyOn(console, 'error').mockImplementation(() => {})

  const router = createRouter({ preemptive: true })
  router.get('/api/metriks/live', (await import('./live.get')).default)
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
  runtimeConfig.metriksApiKey = 'metriks-key-value'
  fetchMock.mockReset()
  fetchMock.mockImplementation(async () => Response.json(LIVE))
})

describe('/api/metriks/live', () => {
  it('calls api with the raw Metriks key and relays its response', async () => {
    const response = await send('/api/metriks/live')

    expect(fetchMock).toHaveBeenCalledTimes(1)
    const [input, init] = fetchMock.mock.calls[0]!
    expect(input).toBe('http://api.test:8081/api/metriks/live')
    expect(init?.method).toBe('GET')
    // Raw key, no `Bearer` prefix (plan of GOU-4553).
    expect(new Headers(init?.headers).get('authorization')).toBe(
      'metriks-key-value'
    )

    expect(response.status).toBe(200)
    expect(response.headers['cache-control']).toBe('private, no-store')
    expect(JSON.parse(response.body)).toEqual(LIVE)
    expect(response.body).not.toContain('metriks-key-value')
  })

  it('answers 503 without calling api when the key is not configured', async () => {
    runtimeConfig.metriksApiKey = ''
    const response = await send('/api/metriks/live')

    expect(fetchMock).not.toHaveBeenCalled()
    expect(response.status).toBe(503)
  })

  it.each([401, 500])(
    'answers 502 when api answers %i, without its body',
    async status => {
      fetchMock.mockImplementation(
        async () =>
          new Response('upstream detail with metriks-key-value', { status })
      )
      const response = await send('/api/metriks/live')

      expect(response.status).toBe(502)
      expect(response.body).not.toContain('metriks-key-value')
    }
  )

  it('answers 502 when api is unreachable', async () => {
    fetchMock.mockRejectedValue(new TypeError('fetch failed'))
    const response = await send('/api/metriks/live')

    expect(response.status).toBe(502)
  })
})
