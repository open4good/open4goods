import { beforeEach, describe, expect, it, vi } from 'vitest'

import { BRANDS_SITEMAP_KEY } from '~~/shared/utils/sitemap-config'
import sitemapPlugin from './sitemap-brands'

const getBrandSlugs = vi.fn()
vi.mock('~~/shared/api-client/services/brands.services', () => ({
  useBrandsService: () => ({ getBrandSlugs }),
}))

const BRANDS_SITEMAP_URL = `https://nudger.fr/sitemap/${BRANDS_SITEMAP_KEY}.xml`

const register = (enabled: boolean) => {
  useRuntimeConfig().public.brandPagesEnabled = enabled
  const handlers: Record<string, (ctx: never) => unknown> = {}
  sitemapPlugin({
    hooks: { hook: (name: string, fn: never) => (handlers[name] = fn) },
  } as never)
  return handlers
}

const sources = async (enabled: boolean, sitemapName = BRANDS_SITEMAP_KEY) => {
  const ctx = {
    sitemapName,
    event: { node: { req: { headers: { host: 'nudger.fr' } } } },
    sources: [] as Array<{ urls: Array<{ loc: string }> }>,
  }
  await register(enabled)['sitemap:sources']!(ctx as never)
  return ctx.sources.flatMap(source => source.urls.map(url => url.loc))
}

describe('sitemap-brands plugin, brand-pages sitemap', () => {
  beforeEach(() => {
    getBrandSlugs.mockReset()
  })

  it('lists one canonical URL per slug served by front-api', async () => {
    getBrandSlugs.mockResolvedValue([
      { slug: 'samsung', name: 'SAMSUNG' },
      { slug: 'bang-olufsen', name: 'BANG & OLUFSEN' },
      { slug: ' ', name: 'blank' },
    ])

    expect(await sources(true)).toEqual([
      '/marques/samsung',
      '/marques/bang-olufsen',
    ])
  })

  it('answers 404 without calling front-api when the flag is off', async () => {
    await expect(sources(false)).rejects.toMatchObject({ statusCode: 404 })
    expect(getBrandSlugs).not.toHaveBeenCalled()
  })

  it('answers 503 rather than an empty sitemap when front-api fails', async () => {
    getBrandSlugs.mockRejectedValue(new Error('front-api down'))
    vi.spyOn(console, 'error').mockImplementation(() => {})

    await expect(sources(true)).rejects.toMatchObject({ statusCode: 503 })
  })

  it('leaves the other sitemaps alone', async () => {
    expect(await sources(false, 'question-pages')).toEqual([])
    expect(getBrandSlugs).not.toHaveBeenCalled()
  })
})

describe('sitemap-brands plugin, sitemap index', () => {
  const index = (enabled: boolean) => {
    const ctx = {
      sitemaps: [
        { sitemap: 'https://nudger.fr/sitemap/main-pages.xml' },
        { sitemap: BRANDS_SITEMAP_URL },
      ],
    }
    register(enabled)['sitemap:index-resolved']!(ctx as never)
    return ctx.sitemaps.map(entry => entry.sitemap)
  }

  it('leaves brand-pages out of the index when the flag is off', () => {
    expect(index(false)).toEqual(['https://nudger.fr/sitemap/main-pages.xml'])
  })

  it('keeps brand-pages in the index when the flag is on', () => {
    expect(index(true)).toContain(BRANDS_SITEMAP_URL)
  })
})
