import { describe, expect, it, vi } from 'vitest'

import { QUESTIONS_SITEMAP_KEY } from '~~/shared/utils/sitemap-config'
import sitemapPlugin from './sitemap-questions'

const listPages = vi.fn()
vi.mock('~~/shared/api-client/services/questions.services', () => ({
  useQuestionsService: () => ({ listPages }),
}))

const run = async (enabled: boolean) => {
  useRuntimeConfig().public.questionsEnabled = enabled
  listPages.mockResolvedValue({
    data: [{ verticalId: 'tv', slug: 'a', reformulation: 'r' }],
    page: { totalPages: 1 },
  })
  let handler: (ctx: unknown) => Promise<void> = async () => {}
  sitemapPlugin({
    hooks: { hook: (_: string, fn: typeof handler) => (handler = fn) },
  } as never)
  const ctx = {
    sitemapName: QUESTIONS_SITEMAP_KEY,
    event: { node: { req: { headers: { host: 'nudger.fr' } } } },
    sources: [] as Array<{ urls: Array<{ loc: string }> }>,
  }
  await handler(ctx)
  return ctx.sources.flatMap(source => source.urls.map(url => url.loc))
}

describe('sitemap-questions plugin', () => {
  it('lists no URL when the feature is off', async () => {
    expect(await run(false)).toEqual([])
  })

  it('lists the question URLs when the feature is on', async () => {
    expect(await run(true)).toContain('/questions')
  })
})

describe('sitemap-questions plugin, sitemap index', () => {
  const index = (enabled: boolean) => {
    useRuntimeConfig().public.questionsEnabled = enabled
    const handlers: Record<string, (ctx: never) => unknown> = {}
    sitemapPlugin({
      hooks: { hook: (name: string, fn: never) => (handlers[name] = fn) },
    } as never)
    const ctx = {
      sitemaps: [
        { sitemap: 'https://nudger.fr/sitemap/main-pages.xml' },
        { sitemap: `https://nudger.fr/sitemap/${QUESTIONS_SITEMAP_KEY}.xml` },
        { sitemap: 'https://nudger.fr/sitemap/fr/product-pages.xml' },
      ],
    }
    handlers['sitemap:index-resolved']!(ctx as never)
    return ctx.sitemaps.map(entry => entry.sitemap)
  }

  it('leaves question-pages out of the index when the feature is off', () => {
    const urls = index(false)
    expect(urls.some(url => url.includes(QUESTIONS_SITEMAP_KEY))).toBe(false)
    expect(urls).toHaveLength(2)
  })

  it('keeps question-pages in the index when the feature is on', () => {
    expect(index(true)).toContain(
      `https://nudger.fr/sitemap/${QUESTIONS_SITEMAP_KEY}.xml`
    )
  })
})
