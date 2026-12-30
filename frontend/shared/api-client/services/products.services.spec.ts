import { afterEach, describe, expect, it, vi } from 'vitest'

import { Configuration } from '..'
import { useProductService } from './products.services'

vi.mock('./createBackendApiConfig', () => ({
  createBackendApiConfig: () =>
    new Configuration({ basePath: 'https://front-api.example' }),
}))

type ProductService = ReturnType<typeof useProductService>

describe('useProductService() joined offers (GOU-5504)', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
  })

  const requestedUrl = async (
    call: (service: ProductService) => Promise<unknown>
  ) => {
    const fetchMock = vi.fn(
      async (_input: RequestInfo | URL) =>
        new Response('{}', { headers: { 'content-type': 'application/json' } })
    )
    vi.stubGlobal('fetch', fetchMock)
    await call(useProductService('fr-FR'))
    expect(fetchMock).toHaveBeenCalledOnce()
    return new URL(String(fetchMock.mock.calls[0]![0]))
  }

  it.each<
    [string, (service: ProductService, joined?: boolean) => Promise<unknown>]
  >([
    ['/products/123', (s, joined) => s.getProductByGtin(123, joined)],
    [
      '/products',
      (s, joinedOffers) =>
        s.searchProducts({
          verticalId: 'tv',
          ...(joinedOffers && { joinedOffers }),
        }),
    ],
    [
      '/products/cards',
      (s, joinedOffers) =>
        s.searchProductCards({
          verticalId: 'tv',
          ...(joinedOffers && { joinedOffers }),
        }),
    ],
    ['/products/counts', (s, joined) => s.countProducts('tv', [], joined)],
    [
      '/products/search',
      (s, joined) => s.searchGlobalProducts({ query: 'tv' }, joined),
    ],
    [
      '/products/suggest',
      (s, joined) => s.fetchSearchSuggestions('tv', joined),
    ],
  ])('asks %s for them only on request', async (path, call) => {
    const without = await requestedUrl(service => call(service))
    const joined = await requestedUrl(service => call(service, true))

    expect(without.pathname).toBe(path)
    expect(without.searchParams.has('joinedOffers')).toBe(false)
    expect(joined.searchParams.get('joinedOffers')).toBe('true')
    joined.searchParams.delete('joinedOffers')
    expect(joined.href).toBe(without.href)
  })
})
