import { getRouterParam, setResponseHeader } from 'h3'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

const getBrand = vi.hoisted(() => vi.fn())
const cacheHeaders = vi.hoisted(() => vi.fn())

// Nitro auto-imports of the route; useRuntimeConfig and createError come from the Nuxt test runtime.
vi.stubGlobal('defineEventHandler', (fn: unknown) => fn)
vi.stubGlobal('getRouterParam', getRouterParam)
vi.stubGlobal('setResponseHeader', setResponseHeader)

vi.mock('~~/shared/api-client/services/brands.services', () => ({
  useBrandsService: () => ({ getBrand }),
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
const event = {
  node: {
    req: { headers: { host: 'nudger.fr' } },
    res: { setHeader: vi.fn() },
  },
  context: { params: { slug: 'samsung' } },
}
const setEnabled = (enabled: boolean) => {
  useRuntimeConfig().public.brandPagesEnabled = enabled
}

const loadHandler = async () =>
  ((await import('./[slug].get')) as { default: Handler }).default

describe('GET /api/brands/[slug]', () => {
  afterEach(() => setEnabled(false))
  beforeEach(() => {
    vi.clearAllMocks()
    setEnabled(true)
  })

  it('answers 404 without calling front-api while brandPagesEnabled is off', async () => {
    setEnabled(false)
    const handler = await loadHandler()

    await expect(handler(event)).rejects.toMatchObject({ statusCode: 404 })
    expect(getBrand).not.toHaveBeenCalled()
  })

  it('returns the brand with a public cache', async () => {
    getBrand.mockResolvedValue({ slug: 'samsung', name: 'SAMSUNG' })
    const handler = await loadHandler()

    await expect(handler(event)).resolves.toEqual({
      slug: 'samsung',
      name: 'SAMSUNG',
    })
    expect(getBrand).toHaveBeenCalledWith('samsung')
    expect(cacheHeaders).toHaveBeenCalledWith(
      event,
      'public, max-age=3600, s-maxage=3600'
    )
  })

  it('keeps the 404 of an unknown brand', async () => {
    getBrand.mockRejectedValue({ statusCode: 404 })
    const handler = await loadHandler()

    await expect(handler(event)).rejects.toMatchObject({ statusCode: 404 })
    expect(cacheHeaders).not.toHaveBeenCalled()
  })
})
