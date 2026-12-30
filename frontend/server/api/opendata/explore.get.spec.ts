import { describe, expect, it, vi } from 'vitest'

type ExploreHandler = (typeof import('./explore.get'))['default']

const searchProducts = vi.hoisted(() =>
  vi.fn(async (_request: object) => ({ products: { data: [] } }))
)

vi.mock('~~/shared/api-client/services/products.services', () => ({
  useProductService: () => ({ searchProducts }),
}))

vi.mock('../../utils/cache-headers', () => ({
  setEditionCacheHeaders: vi.fn(),
}))

describe('server/api/opendata/explore.get', () => {
  it('lists the open data per barcode, without joined offers (GOU-5504)', async () => {
    vi.stubGlobal('defineEventHandler', (fn: ExploreHandler) => fn)
    const handler = (await import('./explore.get')).default

    await handler({
      node: { req: { headers: { host: 'nudger.fr' } } },
    } as unknown as Parameters<ExploreHandler>[0])

    expect(searchProducts).toHaveBeenCalled()
    for (const [request] of searchProducts.mock.calls) {
      expect(request).not.toHaveProperty('joinedOffers')
    }
    vi.unstubAllGlobals()
  })
})
