// @vitest-environment node
// Route /api/favicon (GOU-4636), mounted on a real H3 app as Nitro registers a
// route file without a method suffix, and called over HTTP.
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

const runtimeConfig = vi.hoisted(() => ({ apiUrl: 'http://front-api.test' }))
const API_URL = runtimeConfig.apiUrl

// Nitro auto-import of the route file, resolved by the Nuxt test transform.
vi.mock('#app/nuxt', () => ({ useRuntimeConfig: () => runtimeConfig }))

const PNG = Uint8Array.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a])
const WEEK =
  'public, max-age=604800, s-maxage=604800, stale-while-revalidate=86400'
const HOUR = 'public, max-age=3600, s-maxage=3600'
const CLIENT_HEADERS = {
  Cookie: 'session=abc',
  'User-Agent': 'Mozilla/5.0 (asset test)',
  'X-Example': '1',
}

const fetchMock = vi.fn<typeof fetch>()
let server: http.Server
let port = 0

type RawResponse = {
  status: number
  headers: http.IncomingHttpHeaders
  body: Buffer
}

const send = (path: string, method = 'GET') =>
  new Promise<RawResponse>((resolve, reject) => {
    const request = http.request(
      { host: '127.0.0.1', port, path, method, headers: CLIENT_HEADERS },
      response => {
        const chunks: Buffer[] = []
        response.on('data', chunk => chunks.push(chunk))
        response.on('end', () =>
          resolve({
            status: response.statusCode ?? 0,
            headers: response.headers,
            body: Buffer.concat(chunks),
          })
        )
      }
    )
    request.on('error', reject)
    request.end()
  })

const expectRelayed = (site: string) => {
  expect(fetchMock).toHaveBeenCalledTimes(1)
  const [input, init] = fetchMock.mock.calls[0]!
  expect(input).toBe(`${API_URL}/favicon?url=${encodeURIComponent(site)}`)
  expect(new URL(String(input)).searchParams.get('url')).toBe(site)
  expect(init).toMatchObject({ method: 'GET', redirect: 'manual' })
  expect(init?.body).toBeUndefined()
  expect([...new Headers(init?.headers).keys()]).toEqual(['accept'])
}

const expectPlaceholder = (response: RawResponse, cacheControl: string) => {
  expect(response.status).toBe(200)
  expect(response.headers).toMatchObject({
    'content-type': 'image/svg+xml; charset=utf-8',
    'cache-control': cacheControl,
    vary: 'Host, X-Forwarded-Host',
    'x-content-type-options': 'nosniff',
  })
  expect(response.body.toString()).toContain('aria-label="Merchant"')
}

beforeAll(async () => {
  vi.stubGlobal('defineEventHandler', eventHandler)
  vi.stubGlobal('fetch', fetchMock)

  const router = createRouter({ preemptive: true })
  router.use('/api/favicon', (await import('./favicon')).default)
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
  fetchMock.mockReset()
  fetchMock.mockImplementation(
    async () => new Response(PNG, { headers: { 'Content-Type': 'image/png' } })
  )
})

describe('/api/favicon: upstream call', () => {
  it.each([
    // As built by FaviconUrls and MerchantDomainsService (front-api).
    ['https://www.leroymerlin.fr', 'https://www.leroymerlin.fr'],
    ['http://shop.example.com', 'http://shop.example.com'],
    [
      'https%3A%2F%2Fdarty.com%2Fp%3Fa%3D1%26b%3D2',
      'https://darty.com/p?a=1&b=2',
    ],
    ['darty.com', 'darty.com'],
    ['%20darty.com%20', 'darty.com'],
  ])('relays only the site for url=%s', async (param, site) => {
    const response = await send(
      `/api/favicon?size=64&url=${param}&path=/other&x=1`
    )

    expectRelayed(site)
    expect(response.status).toBe(200)
    expect(new Uint8Array(response.body)).toEqual(PNG)
  })

  it.each([
    'http://192.0.2.1:8080/a',
    'http://localhost/a',
    'https:/darty.com',
  ])(
    'leaves the host check of %s to front-api, at the fixed URL',
    async site => {
      fetchMock.mockResolvedValue(new Response(null, { status: 400 }))

      const response = await send(
        `/api/favicon?url=${encodeURIComponent(site)}`
      )

      expectRelayed(site)
      expectPlaceholder(response, HOUR)
    }
  )

  it.each([
    'file:///tmp/icon.png',
    'gopher://shop.example.com/1',
    'ftp://shop.example.com/icon.png',
    `https://shop.example.com/${'a'.repeat(2048)}`,
  ])('answers 400 without calling front-api for %s', async site => {
    const { status, headers } = await send(
      `/api/favicon?url=${encodeURIComponent(site)}`
    )

    expect(status).toBe(400)
    expect(headers['cache-control']).toBe('no-store')
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it.each(['', '?url=', '?url=%20', '?url=a.fr&url=b.fr', '?site=a.fr'])(
    'sends the placeholder without calling front-api for "%s"',
    async query => {
      expectPlaceholder(await send(`/api/favicon${query}`), WEEK)
      expect(fetchMock).not.toHaveBeenCalled()
    }
  )

  it.each(['POST', 'PUT', 'PATCH', 'DELETE', 'HEAD', 'OPTIONS'])(
    'answers 405 to %s without calling front-api',
    async method => {
      const response = await send('/api/favicon?url=darty.com', method)

      expect(response.status).toBe(405)
      expect(response.headers.allow).toBe('GET')
      expect(fetchMock).not.toHaveBeenCalled()
    }
  )
})

describe('/api/favicon: upstream answers', () => {
  it('copies only the image type back', async () => {
    fetchMock.mockResolvedValue(
      new Response(PNG, {
        headers: {
          'Content-Type': 'image/png',
          'Cache-Control': 'no-cache, no-store',
          'Set-Cookie': 'SESSION=1; Path=/',
          'Access-Control-Allow-Origin': '*',
          'X-Upstream-Node': 'node-1',
        },
      })
    )

    const { status, headers, body } = await send('/api/favicon?url=darty.com')

    expect(status).toBe(200)
    expect(new Uint8Array(body)).toEqual(PNG)
    expect(headers).toMatchObject({
      'content-type': 'image/png',
      'cache-control': WEEK,
      vary: 'Host, X-Forwarded-Host',
      'x-content-type-options': 'nosniff',
      'content-security-policy':
        "default-src 'none'; style-src 'unsafe-inline'; sandbox",
    })
    for (const name of [
      'set-cookie',
      'access-control-allow-origin',
      'x-upstream-node',
    ]) {
      expect(headers[name]).toBeUndefined()
    }
  })

  it.each(['text/html', 'application/json', ''])(
    'never sends the type "%s" back',
    async type => {
      fetchMock.mockResolvedValue(
        new Response(PNG, { headers: type ? { 'Content-Type': type } : {} })
      )

      const { headers } = await send('/api/favicon?url=darty.com')

      expect(headers['content-type']).toBe('image/x-icon')
    }
  )

  it('sends the placeholder for a host without a dot that has no icon', async () => {
    fetchMock.mockResolvedValue(new Response(null, { status: 400 }))

    const response = await send('/api/favicon?url=https://boulanger')

    expectRelayed('https://boulanger')
    expectPlaceholder(response, HOUR)
  })

  it('sends the placeholder when front-api answers 404 or an empty body', async () => {
    fetchMock.mockResolvedValueOnce(new Response(null, { status: 404 }))
    expectPlaceholder(await send('/api/favicon?url=darty.com'), WEEK)

    fetchMock.mockResolvedValueOnce(new Response(null, { status: 200 }))
    expectPlaceholder(await send('/api/favicon?url=darty.com'), HOUR)
  })

  it.each([
    [301, 404],
    [302, 404],
    [307, 404],
    [401, 404],
    [403, 404],
    [500, 502],
    [503, 502],
  ])('answers %i from front-api with %i', async (upstreamStatus, status) => {
    fetchMock.mockResolvedValue(
      new Response(null, {
        status: upstreamStatus,
        headers: { Location: 'http://elsewhere.test/page' },
      })
    )

    const response = await send('/api/favicon?url=darty.com')

    expect(fetchMock).toHaveBeenCalledTimes(1)
    expect(response.status).toBe(status)
    expect(response.headers.location).toBeUndefined()
    expect(response.headers['cache-control']).toBe('no-store')
  })

  it('answers 502 when front-api cannot be reached', async () => {
    fetchMock.mockRejectedValue(new TypeError('fetch failed'))

    const response = await send('/api/favicon?url=darty.com')

    expect(response.status).toBe(502)
    expect(response.headers['cache-control']).toBe('no-store')
  })
})
