// @vitest-environment node
// Routes /api/icon/[datasourceName] and /api/logo/[partnerName] (GOU-4599),
// mounted on a real H3 app as Nitro registers a route file without a method
// suffix, and called over HTTP with the raw path (no client-side
// normalisation of `..`, `\` or escapes).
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

import { isApiAssetName } from './asset-proxy'

const runtimeConfig = vi.hoisted(() => ({ apiUrl: 'http://front-api.test' }))
const API_URL = runtimeConfig.apiUrl

// Nitro auto-import of the route files, resolved by the Nuxt test transform.
vi.mock('#app/nuxt', () => ({ useRuntimeConfig: () => runtimeConfig }))

const PNG = Uint8Array.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a])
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

const upstreamCall = () => {
  expect(fetchMock).toHaveBeenCalledTimes(1)
  const [input, init] = fetchMock.mock.calls[0]!
  return { url: String(input), init: init ?? {} }
}

/** Path variable as Spring hands it to front-api: `%XX` decoded, `+` kept. */
const frontApiPathVariable = (url: string) =>
  decodeURIComponent(new URL(url).pathname.split('/').pop() ?? '')

beforeAll(async () => {
  vi.stubGlobal('defineEventHandler', eventHandler)
  vi.stubGlobal('fetch', fetchMock)

  const router = createRouter({ preemptive: true })
  router.use(
    '/api/icon/:datasourceName',
    (await import('../api/icon/[datasourceName]')).default
  )
  router.use(
    '/api/logo/:partnerName',
    (await import('../api/logo/[partnerName]')).default
  )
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

describe('asset routes: valid names', () => {
  // [name, URLEncoder.encode(name, UTF-8) as front-api builds the logo URL,
  //  path variable front-api receives: the same value as before GOU-4599]
  const partners = [
    ['Leroy Merlin', 'Leroy+Merlin', 'Leroy+Merlin'],
    ["L'Atelier", 'L%27Atelier', "L'Atelier"],
    ['Boulanger & Cie', 'Boulanger+%26+Cie', 'Boulanger+&+Cie'],
    ['Électro Dépôt', '%C3%89lectro+D%C3%A9p%C3%B4t', 'Électro+Dépôt'],
    ['Auchan (FR)', 'Auchan+%28FR%29', 'Auchan+(FR)'],
    ['Canal+', 'Canal%2B', 'Canal+'],
  ]

  it.each(partners)(
    'requests the fixed /logo path for %s, without client headers',
    async (_name, publicPath, pathVariable) => {
      const response = await send(`/api/logo/${publicPath}?size=64&v=2`)

      expect(response.status).toBe(200)
      const { url, init } = upstreamCall()
      expect(url).toBe(`${API_URL}/logo/${encodeURIComponent(pathVariable!)}`)
      expect(frontApiPathVariable(url)).toBe(pathVariable)
      expect(init).toMatchObject({ method: 'GET', redirect: 'manual' })
      expect(init.body).toBeUndefined()
      expect([...new Headers(init.headers).keys()]).toEqual(['accept'])
    }
  )

  // front-api decodes the path variable once more (URLDecoder): a literal `+`
  // in a partner name already reads as a space there, unchanged here.
  it.each(partners.filter(([name]) => !name!.includes('+')))(
    'lets front-api resolve the partner %s',
    async (name, publicPath) => {
      await send(`/api/logo/${publicPath}`)

      const pathVariable = frontApiPathVariable(upstreamCall().url)
      expect(decodeURIComponent(pathVariable.replace(/\+/g, ' '))).toBe(name)
    }
  )

  it('requests /icon/amazon.fr for the datasource amazon.fr', async () => {
    expect((await send('/api/icon/amazon.fr?x=1')).status).toBe(200)

    const { url, init } = upstreamCall()
    expect(url).toBe(`${API_URL}/icon/amazon.fr`)
    expect(init.redirect).toBe('manual')
    expect([...new Headers(init.headers).keys()]).toEqual(['accept'])
  })

  it('accepts a name of 128 characters', async () => {
    expect((await send(`/api/icon/${'a'.repeat(128)}`)).status).toBe(200)
    expect(upstreamCall().url).toBe(`${API_URL}/icon/${'a'.repeat(128)}`)
  })
})

describe('asset routes: invalid names', () => {
  it.each([
    ['/api/icon/..', 'two dots'],
    ['/api/icon/.', 'one dot'],
    ['/api/icon/%2E%2E', 'encoded dots'],
    ['/api/icon/..%2Fstatus', 'an encoded slash'],
    ['/api/logo/a%252Fb', 'a slash encoded twice'],
    ['/api/icon/..%5Cother%5Cpath', 'an encoded backslash'],
    ['/api/icon/..\\other\\path', 'a backslash'],
    ['/api/logo/a%25b', 'an encoded percent sign'],
    ['/api/logo/100%', 'a lone percent sign'],
    ['/api/logo/a%253Fb=c', 'a question mark encoded twice'],
    ['/api/logo/a%23b', 'a hash'],
    ['/api/logo/a%0Ab', 'a line feed'],
    ['/api/logo/a%00b', 'a NUL character'],
    ['/api/logo/a%7Fb', 'a DEL character'],
    ['/api/logo/a%C2%85b', 'a C1 control character'],
    [`/api/logo/${'a'.repeat(129)}`, '129 characters'],
  ])('answers 400 without calling front-api for %s (%s)', async path => {
    expect((await send(path)).status).toBe(400)
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it.each([[''], ['a?b'], [undefined]])('rejects the name %j', name => {
    expect(isApiAssetName(name)).toBe(false)
  })
})

describe('asset routes: upstream answers', () => {
  it.each([
    [301, 404],
    [302, 404],
    [303, 404],
    [307, 404],
    [308, 404],
    [400, 404],
    [401, 404],
    [403, 404],
    [404, 404],
    [410, 404],
    [500, 502],
    [502, 502],
    [503, 502],
  ])('answers %i from front-api with %i', async (upstreamStatus, status) => {
    fetchMock.mockResolvedValue(
      new Response(null, {
        status: upstreamStatus,
        headers: { Location: 'http://elsewhere.test/page' },
      })
    )

    const response = await send('/api/logo/Leroy+Merlin')

    expect(response.status).toBe(status)
    expect(response.headers.location).toBeUndefined()
  })

  it('answers 404 on an opaque upstream answer (status 0)', async () => {
    fetchMock.mockResolvedValue(Response.error())

    expect((await send('/api/logo/Leroy+Merlin')).status).toBe(404)
  })

  it('answers 502 when front-api cannot be reached', async () => {
    fetchMock.mockRejectedValue(new TypeError('fetch failed'))

    expect((await send('/api/icon/amazon.fr')).status).toBe(502)
  })

  it('copies only the image headers back and adds nosniff', async () => {
    fetchMock.mockResolvedValue(
      new Response(PNG, {
        headers: {
          'Content-Type': 'image/png',
          'Cache-Control': 'public, max-age=86400',
          ETag: '"logo-1"',
          'Last-Modified': 'Fri, 18 Dec 2026 10:00:00 GMT',
          'Set-Cookie': 'SESSION=1; Path=/',
          'Access-Control-Allow-Origin': '*',
          'Content-Disposition': 'attachment',
          'X-Upstream-Node': 'node-1',
        },
      })
    )

    const { status, headers, body } = await send('/api/logo/Leroy+Merlin')

    expect(status).toBe(200)
    expect(new Uint8Array(body)).toEqual(PNG)
    expect(headers).toMatchObject({
      'content-type': 'image/png',
      'cache-control': 'public, max-age=86400',
      etag: '"logo-1"',
      'last-modified': 'Fri, 18 Dec 2026 10:00:00 GMT',
      'x-content-type-options': 'nosniff',
    })
    for (const name of [
      'set-cookie',
      'access-control-allow-origin',
      'content-disposition',
      'x-upstream-node',
    ]) {
      expect(headers[name]).toBeUndefined()
    }
  })
})

describe('asset routes: methods', () => {
  it.each(['POST', 'PUT', 'PATCH', 'DELETE', 'HEAD', 'OPTIONS'])(
    'answers 405 to %s without calling front-api',
    async method => {
      const response = await send('/api/logo/Leroy+Merlin', method)

      expect(response.status).toBe(405)
      expect(response.headers.allow).toBe('GET')
      expect(fetchMock).not.toHaveBeenCalled()
    }
  )
})
