import { beforeEach, describe, expect, it, vi } from 'vitest'

import { BRANDS_SITEMAP_KEY } from '~~/shared/utils/sitemap-config'
import sitemapPlugin from './sitemap-brands'

const getBrandSlugs = vi.fn()
vi.mock('~~/shared/api-client/services/brands.services', () => ({
  useBrandsService: () => ({ getBrandSlugs }),
}))

const register = () => {
  const handlers: Record<string, (ctx: never) => unknown> = {}
  sitemapPlugin({
    hooks: { hook: (name: string, fn: never) => (handlers[name] = fn) },
  } as never)
  return handlers
}

const sources = async (sitemapName = BRANDS_SITEMAP_KEY) => {
  const ctx = {
    sitemapName,
    event: { node: { req: { headers: { host: 'nudger.fr' } } } },
    sources: [] as Array<{ urls: Array<{ loc: string }> }>,
  }
  await register()['sitemap:sources']!(ctx as never)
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

    expect(await sources()).toEqual([
      '/marques/samsung',
      '/marques/bang-olufsen',
    ])
  })

  it('answers 503 rather than an empty sitemap when front-api fails', async () => {
    getBrandSlugs.mockRejectedValue(new Error('front-api down'))
    vi.spyOn(console, 'error').mockImplementation(() => {})

    await expect(sources()).rejects.toMatchObject({ statusCode: 503 })
  })

  it('leaves the other sitemaps alone', async () => {
    expect(await sources('question-pages')).toEqual([])
    expect(getBrandSlugs).not.toHaveBeenCalled()
  })
})
