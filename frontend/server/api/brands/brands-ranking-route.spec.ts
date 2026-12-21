import { getQuery, setResponseHeader } from 'h3'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

const getBrandRanking = vi.hoisted(() => vi.fn())
const cacheHeaders = vi.hoisted(() => vi.fn())
const domainLanguages = vi.hoisted(() => [] as string[])

// Nitro auto-imports of the route; useRuntimeConfig and createError come from the Nuxt test runtime.
vi.stubGlobal('defineEventHandler', (fn: unknown) => fn)
vi.stubGlobal('getQuery', getQuery)
vi.stubGlobal('setResponseHeader', setResponseHeader)

vi.mock('~~/shared/api-client/services/brands.services', () => ({
  useBrandsService: (domainLanguage: string) => {
    domainLanguages.push(domainLanguage)
    return { getBrandRanking }
  },
}))
vi.mock('../../utils/cache-headers', () => ({
  setDomainLanguageCacheHeaders: cacheHeaders,
}))
vi.mock('../../utils/log-backend-error', () => ({
  extractBackendErrorDetails: async (error: { statusCode?: number }) => ({
    statusCode: error.statusCode ?? 500,
    statusMessage: 'backend',
    logMessage: 'backend',
  }),
}))

type Handler = (event: object) => Promise<unknown>
const eventFor = (search: string) => ({
  path: `/api/brands${search}`,
  node: {
    req: { headers: { host: 'nudger.fr' }, url: `/api/brands${search}` },
    res: { setHeader: vi.fn() },
  },
  context: {},
})
const setEnabled = (enabled: boolean) => {
  useRuntimeConfig().public.brandPagesEnabled = enabled
}

const loadHandler = async () =>
  ((await import('./index.get')) as { default: Handler }).default

// Brands of a category (GOU-4664), behind the same flag as the brand pages.
describe('GET /api/brands', () => {
  afterEach(() => setEnabled(false))
  beforeEach(() => {
    vi.clearAllMocks()
    domainLanguages.length = 0
    setEnabled(true)
  })

  it('answers 404 without calling front-api while brandPagesEnabled is off', async () => {
    setEnabled(false)
    const handler = await loadHandler()

    await expect(handler(eventFor('?verticalId=tv'))).rejects.toMatchObject({
      statusCode: 404,
    })
    expect(getBrandRanking).not.toHaveBeenCalled()
  })

  it('answers 400 without a verticalId', async () => {
    const handler = await loadHandler()

    await expect(handler(eventFor(''))).rejects.toMatchObject({
      statusCode: 400,
    })
    expect(getBrandRanking).not.toHaveBeenCalled()
  })

  it('returns the ranking of the category with a public cache', async () => {
    const ranking = {
      verticalId: 'tv',
      minRatedProducts: 5,
      brands: [{ slug: 'samsung', name: 'SAMSUNG', average: 12.4, rank: 1 }],
    }
    getBrandRanking.mockResolvedValue(ranking)
    const handler = await loadHandler()
    const event = eventFor('?verticalId=tv')

    await expect(handler(event)).resolves.toEqual(ranking)
    expect(getBrandRanking).toHaveBeenCalledWith('tv')
    expect(domainLanguages).toEqual(['fr'])
    expect(cacheHeaders).toHaveBeenCalledWith(
      event,
      'public, max-age=3600, s-maxage=3600'
    )
  })

  it('keeps the 404 of an unknown or disabled category', async () => {
    getBrandRanking.mockRejectedValue({ statusCode: 404 })
    const handler = await loadHandler()

    await expect(
      handler(eventFor('?verticalId=unknown'))
    ).rejects.toMatchObject({ statusCode: 404 })
    expect(cacheHeaders).not.toHaveBeenCalled()
  })
})
