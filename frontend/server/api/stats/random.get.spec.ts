import { beforeEach, describe, expect, it, vi } from 'vitest'
import type { H3Event } from 'h3'

type RandomRouteHandler = (typeof import('./random.get'))['default']

const randomRawMock = vi.hoisted(() => vi.fn())
const setDomainLanguageCacheHeadersMock = vi.hoisted(() => vi.fn())

vi.mock('~~/shared/api-client', async importOriginal => {
  const actual = await importOriginal<typeof import('~~/shared/api-client')>()

  return {
    ...actual,
    StatsApi: vi.fn(() => ({ randomRaw: randomRawMock })),
  }
})

vi.mock('~~/shared/api-client/services/createBackendApiConfig', () => ({
  createBackendApiConfig: vi.fn(() => ({})),
}))

vi.mock('../../utils/cache-headers', () => ({
  setDomainLanguageCacheHeaders: setDomainLanguageCacheHeadersMock,
}))

vi.mock('nitropack/runtime', () => ({
  cachedEventHandler: (handler: (event: unknown) => unknown) => handler,
}))

const createEvent = (query = 'num=3&minOffersCount=2'): H3Event =>
  ({
    node: {
      req: {
        headers: { host: 'nudger.fr' },
        url: `/api/stats/random?${query}`,
      },
    },
    path: `/api/stats/random?${query}`,
    context: {},
  }) as unknown as H3Event

const backendProduct = (gtin: number) => ({
  gtin,
  base: { gtin: String(gtin), bestPrice: 19990 },
  identity: { bestName: `Produit ${gtin}` },
})

const mockBackendBody = (body: unknown) =>
  randomRawMock.mockResolvedValue({
    raw: new Response(JSON.stringify(body), {
      headers: { 'Content-Type': 'application/json' },
    }),
  })

describe('server/api/stats/random.get', () => {
  let handler: RandomRouteHandler

  beforeEach(async () => {
    vi.resetModules()
    randomRawMock.mockReset()
    setDomainLanguageCacheHeadersMock.mockReset()
    handler = (await import('./random.get')).default
  })

  it('maps every product of the backend array', async () => {
    mockBackendBody([111, 222, 333].map(backendProduct))

    const result = await handler(createEvent())

    expect(randomRawMock).toHaveBeenCalledWith({
      domainLanguage: 'fr',
      num: 3,
      minOffersCount: 2,
    })
    expect(result).toHaveLength(3)
    expect(result.map(product => product.gtin)).toEqual([111, 222, 333])
    result.forEach(product => {
      expect(product.base?.gtin).toBe(String(product.gtin))
      expect(product.identity?.bestName).toBe(`Produit ${product.gtin}`)
    })
  })

  it('returns an empty list instead of [{}] when the payload is not an array', async () => {
    mockBackendBody(backendProduct(111))

    const consoleError = vi.spyOn(console, 'error').mockImplementation(() => {})
    const result = await handler(createEvent())
    consoleError.mockRestore()

    expect(result).toEqual([])
  })
})
