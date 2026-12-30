import { beforeEach, describe, expect, it, vi } from 'vitest'

type CountsHandler = (typeof import('./counts.post'))['default']
type CardsHandler = (typeof import('./cards.post'))['default']

const service = vi.hoisted(() => ({
  countProducts: vi.fn(),
  searchProductCards: vi.fn(),
}))
const extractBackendErrorDetailsMock = vi.hoisted(() => vi.fn())

vi.mock('h3', () => ({
  defineEventHandler: (fn: unknown) => fn,
  readBody: (event: { context?: { body?: unknown } }) => event.context?.body,
  createError: (input: { statusCode: number; statusMessage: string }) => input,
}))

vi.mock('~~/shared/api-client/services/products.services', () => ({
  useProductService: () => service,
}))

vi.mock('../../utils/log-backend-error', () => ({
  extractBackendErrorDetails: extractBackendErrorDetailsMock,
}))

vi.mock('../../utils/cache-headers', () => ({
  setEditionCacheHeaders: vi.fn(),
}))

const buildEvent = (body: unknown) =>
  ({
    context: { body },
    node: { req: { headers: { host: 'nudger.fr' } } },
  }) as never

const usedOffers = {
  filters: [
    { field: 'price.conditions', operator: 'term', terms: ['OCCASION'] },
  ],
}

describe('server/api/products/counts.post', () => {
  let handler: CountsHandler

  beforeEach(async () => {
    vi.resetModules()
    vi.clearAllMocks()
    service.countProducts.mockResolvedValue({ 'condition:OCCASION': 12 })
    service.searchProductCards.mockResolvedValue({ aggregations: [] })
    handler = (await import('./counts.post')).default
  })

  it('returns the number of each filter set', async () => {
    await expect(
      handler(
        buildEvent({
          verticalId: 'tv',
          counts: [{ key: 'condition:OCCASION', filters: usedOffers }],
        })
      )
    ).resolves.toEqual({ 'condition:OCCASION': 12 })
  })

  it('counts « occasion » with the very filters the list searches with', async () => {
    const searchCards: CardsHandler = (await import('./cards.post')).default

    await handler(
      buildEvent({
        verticalId: 'tv',
        counts: [{ key: 'condition:OCCASION', filters: usedOffers }],
      })
    )
    await searchCards(buildEvent({ verticalId: 'tv', filters: usedOffers }))

    const [verticalId, [count], joinedOffers] =
      service.countProducts.mock.calls[0]!
    const [search] = service.searchProductCards.mock.calls[0]!
    expect(verticalId).toBe('tv')
    expect(count.filters).toEqual(search.filters)
    expect(joinedOffers).toBe(true)
    expect(search.joinedOffers).toBe(true)
    expect(count.filters.filters[0].terms).toEqual(['OCCASION', 'REFURBISHED'])
  })

  it.each([null, { counts: [] }, { verticalId: 'tv' }])(
    'rejects the body %j',
    async body => {
      await expect(handler(buildEvent(body))).rejects.toMatchObject({
        statusCode: 400,
      })
      expect(service.countProducts).not.toHaveBeenCalled()
    }
  )

  it('maps backend failures to an HTTP error', async () => {
    service.countProducts.mockRejectedValue(new Error('boom'))
    extractBackendErrorDetailsMock.mockResolvedValue({
      statusCode: 502,
      statusMessage: 'Bad Gateway',
      logMessage: 'boom',
    })
    const consoleError = vi.spyOn(console, 'error').mockImplementation(() => {})

    await expect(
      handler(buildEvent({ verticalId: 'tv', counts: [] }))
    ).rejects.toMatchObject({ statusCode: 502 })

    consoleError.mockRestore()
  })
})
