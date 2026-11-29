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
