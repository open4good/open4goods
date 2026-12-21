import { getRouterParam, setResponseHeader } from 'h3'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

import { BrandDtoFromJSON } from '~~/shared/api-client'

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

  it.each(['Europe/Paris', 'America/New_York'])(
    'returns the LocalDate fields as YYYY-MM-DD under TZ=%s (GOU-4391)',
    async timeZone => {
      const previousTimeZone = process.env.TZ
      process.env.TZ = timeZone
      try {
        // What the generated client hands over: dates parsed at local midnight.
        getBrand.mockResolvedValue(
          BrandDtoFromJSON({
            slug: 'samsung',
            name: 'SAMSUNG',
            serviceBarometer: [
              { publishedAt: '2026-10-08', retrievedAt: '2026-12-16' },
            ],
            commitments: [
              {
                type: 'sbti_validated',
                retrievedAt: '2026-12-16',
                validUntil: '2027-01-01',
              },
            ],
            recalls: [{ reference: 'R1', date: '2026-03-01' }],
          })
        )
        const handler = await loadHandler()

        const brand = JSON.parse(JSON.stringify(await handler(event)))

        expect(brand.serviceBarometer[0]).toMatchObject({
          publishedAt: '2026-10-08',
          retrievedAt: '2026-12-16',
        })
        expect(brand.commitments[0]).toMatchObject({
          retrievedAt: '2026-12-16',
          validUntil: '2027-01-01',
        })
        expect(brand.recalls[0]).toMatchObject({ date: '2026-03-01' })
      } finally {
        process.env.TZ = previousTimeZone
      }
    }
  )

  it('returns the press articles with seenAt as an ISO instant (GOU-4475)', async () => {
    getBrand.mockResolvedValue(
      BrandDtoFromJSON({
        slug: 'samsung',
        name: 'SAMSUNG',
        news: [
          {
            title: 'Article de test sur la marque',
            url: 'https://www.journal-exemple.fr/samsung.html',
            domain: 'journal-exemple.fr',
            seenAt: '2026-12-10T23:30:00Z',
          },
        ],
      })
    )
    const handler = await loadHandler()

    const brand = JSON.parse(JSON.stringify(await handler(event)))

    expect(brand.news).toEqual([
      {
        title: 'Article de test sur la marque',
        url: 'https://www.journal-exemple.fr/samsung.html',
        domain: 'journal-exemple.fr',
        seenAt: '2026-12-10T23:30:00.000Z',
      },
    ])
  })
})
