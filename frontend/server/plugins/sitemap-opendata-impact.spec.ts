import { beforeAll, beforeEach, describe, expect, it, vi } from 'vitest'

import {
  APP_ROUTES_SITEMAP_KEY,
  BRANDS_SITEMAP_KEY,
} from '~~/shared/utils/sitemap-config'

const fetchImpactDatasets = vi.hoisted(() => vi.fn())
vi.mock('~~/shared/api-client/services/opendata.services', () => ({
  useOpenDataService: () => ({ fetchImpactDatasets }),
}))

type SitemapSource = { urls: Array<{ loc: string }> }

const MAIN_PAGES_SOURCE: SitemapSource = { urls: [{ loc: '/impact-score' }] }

let sitemapPlugin: (nitroApp: unknown) => void

/** URLs of the sitemap after the hook, which finds the source of `sitemap-main-pages` already there. */
const locs = async (sitemapName = APP_ROUTES_SITEMAP_KEY) => {
  const handlers: Record<string, (ctx: unknown) => Promise<void>> = {}
  sitemapPlugin({
    hooks: {
      hook: (name: string, fn: (ctx: unknown) => Promise<void>) =>
        (handlers[name] = fn),
    },
  })
  const ctx = {
    sitemapName,
    event: { node: { req: { headers: { host: 'nudger.fr' } } } },
    sources: [MAIN_PAGES_SOURCE],
  }
  await handlers['sitemap:sources']!(ctx)
  return ctx.sources.flatMap(source => source.urls.map(url => url.loc))
}

describe('sitemap-opendata-impact plugin', () => {
  beforeAll(async () => {
    vi.stubGlobal('defineNitroPlugin', (plugin: unknown) => plugin)
    sitemapPlugin = (await import('./sitemap-opendata-impact'))
      .default as unknown as typeof sitemapPlugin
  })

  beforeEach(() => {
    fetchImpactDatasets.mockReset()
  })

  it.each([APP_ROUTES_SITEMAP_KEY, `${APP_ROUTES_SITEMAP_KEY}.xml`])(
    'adds one page per impact dataset of the manifest to %s',
    async sitemapName => {
      fetchImpactDatasets.mockResolvedValue([
        { id: 'impact-tv' },
        { id: 'impact-lave-linge' },
        { id: 'impact-' },
        {},
      ])

      expect(await locs(sitemapName)).toEqual([
        '/impact-score',
        '/opendata/impact/tv',
        '/opendata/impact/lave-linge',
      ])
    }
  )

  it('serves the other main pages and logs the error when front-api fails', async () => {
    const failure = new Error('front-api down')
    fetchImpactDatasets.mockRejectedValue(failure)
    const consoleError = vi.spyOn(console, 'error').mockImplementation(() => {})

    expect(await locs()).toEqual(['/impact-score'])
    expect(fetchImpactDatasets).toHaveBeenCalledOnce()
    expect(consoleError).toHaveBeenCalledWith(expect.any(String), failure)
  })

  it('leaves the other sitemaps alone', async () => {
    expect(await locs(BRANDS_SITEMAP_KEY)).toEqual(['/impact-score'])
    expect(fetchImpactDatasets).not.toHaveBeenCalled()
  })
})
