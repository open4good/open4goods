import { beforeEach, describe, expect, it, vi } from 'vitest'

type SearchHandler = (typeof import('./search.post'))['default']

const searchProductsMock = vi.hoisted(() => vi.fn())
const searchGlobalProductsMock = vi.hoisted(() => vi.fn())
const useProductServiceMock = vi.hoisted(() =>
  vi.fn(() => ({
    searchProducts: searchProductsMock,
    searchGlobalProducts: searchGlobalProductsMock,
  }))
)
const resolveEditionMock = vi.hoisted(() =>
  vi.fn(() => ({ edition: 'de-AT' as const }))
)
const extractBackendErrorDetailsMock = vi.hoisted(() => vi.fn())
const setEditionCacheHeadersMock = vi.hoisted(() => vi.fn())
const logFacetQualityIssuesMock = vi.hoisted(() => vi.fn())
const sanitizeFacetAggregationsMock = vi.hoisted(() =>
  vi.fn((aggregations: unknown) => aggregations)
)

vi.mock('h3', () => ({
  defineEventHandler: (fn: SearchHandler) => fn,
  readBody: (event: { context?: { body?: unknown } }) => event.context?.body,
  getQuery: (event: { context?: { query?: Record<string, unknown> } }) =>
    event.context?.query ?? {},
  createError: (input: { statusCode: number; statusMessage: string }) => input,
}))

vi.mock('~~/shared/api-client/services/products.services', () => ({
  useProductService: useProductServiceMock,
}))

vi.mock('~~/shared/utils/editions', () => ({
  resolveEdition: resolveEditionMock,
}))

vi.mock('../../utils/log-backend-error', () => ({
  extractBackendErrorDetails: extractBackendErrorDetailsMock,
}))

vi.mock('../../utils/cache-headers', () => ({
  setEditionCacheHeaders: setEditionCacheHeadersMock,
}))

vi.mock('../../utils/facet-quality', () => ({
  logFacetQualityIssues: logFacetQualityIssuesMock,
  sanitizeFacetAggregations: sanitizeFacetAggregationsMock,
}))

describe('server/api/products/search.post', () => {
  let handler: SearchHandler

  beforeEach(async () => {
    vi.resetModules()
    searchProductsMock.mockReset()
    searchGlobalProductsMock.mockReset()
    useProductServiceMock.mockClear()
    resolveEditionMock.mockClear()
    extractBackendErrorDetailsMock.mockReset()
    setEditionCacheHeadersMock.mockClear()
    logFacetQualityIssuesMock.mockClear()
    sanitizeFacetAggregationsMock.mockClear()
    sanitizeFacetAggregationsMock.mockImplementation(
      (aggregations: unknown) => aggregations
    )
    searchProductsMock.mockResolvedValue({
      products: { data: [{ gtin: 123 }] },
      aggregations: { brands: {} },
    })
    searchGlobalProductsMock.mockResolvedValue({
      verticalGroups: [],
      missingVerticalResults: [],
    })

    handler = (await import('./search.post')).default
  })

  it('forwards supported query parameters when the body only contains search criteria', async () => {
    const event = {
      node: { req: { headers: { host: 'nudger.fr' } } },
      context: {
        query: {
          verticalId: 'smartphones',
          pageNumber: '2',
          pageSize: '24',
          include: 'base,identity,names,attributes,resources,scores,offers',
        },
        body: {
          filters: { filters: [] },
        },
      },
    } as unknown as Parameters<SearchHandler>[0]

    await handler(event)

    expect(searchProductsMock).toHaveBeenCalledWith({
      verticalId: 'smartphones',
      pageNumber: 2,
      pageSize: 24,
      query: undefined,
      include: [
        'base',
        'identity',
        'names',
        'attributes',
        'resources',
        'scores',
        'offers',
      ],
      joinedOffers: true,
      body: {
        filters: { filters: [] },
      },
    })
  })

  it('keeps body values ahead of query values and filters unsupported includes', async () => {
    const event = {
      node: { req: { headers: { host: 'nudger.fr' } } },
      context: {
        query: {
          verticalId: 'ignored',
          pageNumber: '99',
          include: 'base,vertical,offers',
        },
        body: {
          verticalId: 'actual',
          pageNumber: 0,
          pageSize: 3,
          include: ['scores', 'vertical', 'offers'],
        },
      },
    } as unknown as Parameters<SearchHandler>[0]

    await handler(event)

    expect(searchProductsMock).toHaveBeenCalledWith({
      verticalId: 'actual',
      pageNumber: 0,
      pageSize: 3,
      query: undefined,
      include: ['scores', 'offers'],
      joinedOffers: true,
    })
  })

  it('treats a body query as product search when verticalId is in the route query', async () => {
    const event = {
      node: { req: { headers: { host: 'nudger.fr' } } },
      context: {
        query: {
          verticalId: 'laptops',
          include: 'base,names',
        },
        body: {
          query: 'repairable',
        },
      },
    } as unknown as Parameters<SearchHandler>[0]

    await handler(event)

    expect(searchGlobalProductsMock).not.toHaveBeenCalled()
    expect(searchProductsMock).toHaveBeenCalledWith({
      verticalId: 'laptops',
      pageNumber: undefined,
      pageSize: undefined,
      query: 'repairable',
      include: ['base', 'names'],
      joinedOffers: true,
    })
  })

  it('includes refurbished offers in the occasion filter of both searches (GOU-4579)', async () => {
    const filterOn = (...terms: string[]) => ({
      filters: [{ field: 'price.conditions', operator: 'term', terms }],
    })
    const search = (body: Record<string, unknown>) =>
      handler({
        node: { req: { headers: { host: 'nudger.fr' } } },
        context: { body: { ...body, filters: filterOn('OCCASION') } },
      } as unknown as Parameters<SearchHandler>[0])

    await search({ verticalId: 'tv' })
    await search({ query: 'television' })

    expect(searchProductsMock.mock.calls[0]?.[0].body.filters).toEqual(
      filterOn('OCCASION', 'REFURBISHED')
    )
    expect(searchGlobalProductsMock.mock.calls[0]?.[0].filters).toEqual(
      filterOn('OCCASION', 'REFURBISHED')
    )
  })

  it('accepts legacy semantic flags but omits them from global search', async () => {
    const event = {
      node: { req: { headers: { host: 'nudger.fr' } } },
      context: {
        body: {
          query: 'television',
          semanticSearch: true,
          searchType: 'SEMANTIC',
        },
      },
    } as unknown as Parameters<SearchHandler>[0]

    await handler(event)

    expect(searchProductsMock).not.toHaveBeenCalled()
    expect(searchGlobalProductsMock).toHaveBeenCalledWith(
      {
        query: 'television',
        filters: undefined,
        sort: undefined,
        pageNumber: undefined,
        pageSize: undefined,
      },
      true
    )
  })

  it('accepts legacy semantic flags but omits them from product search', async () => {
    const event = {
      node: { req: { headers: { host: 'nudger.fr' } } },
      context: {
        body: {
          query: 'television',
          aggs: { aggs: [] },
          semanticSearch: true,
          searchType: 'SEMANTIC',
        },
      },
    } as unknown as Parameters<SearchHandler>[0]

    await handler(event)

    expect(searchGlobalProductsMock).not.toHaveBeenCalled()
    expect(searchProductsMock).toHaveBeenCalledWith({
      verticalId: undefined,
      pageNumber: undefined,
      pageSize: undefined,
      query: 'television',
      include: undefined,
      joinedOffers: true,
      body: { aggs: { aggs: [] } },
    })
  })
})
