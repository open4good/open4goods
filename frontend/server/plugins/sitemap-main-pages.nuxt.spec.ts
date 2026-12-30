import { describe, expect, it } from 'vitest'

import { APP_ROUTES_SITEMAP_KEY } from '~~/shared/utils/sitemap-config'
import { configureEditionHosts } from '~~/shared/utils/editions'
import sitemapPlugin from './sitemap-main-pages'

const run = async (questionsEnabled: boolean, host = 'nudger.fr') => {
  useRuntimeConfig().public.questionsEnabled = questionsEnabled
  let handler: (ctx: unknown) => void | Promise<void> = () => {}
  sitemapPlugin({
    hooks: { hook: (_: string, fn: typeof handler) => (handler = fn) },
  } as never)
  const ctx = {
    sitemapName: `${APP_ROUTES_SITEMAP_KEY}.xml`,
    event: { node: { req: { headers: { host } } } },
    sources: [] as Array<{ urls: Array<{ loc: string }> }>,
  }
  await handler(ctx)
  return ctx.sources.flatMap(source => source.urls.map(url => url.loc))
}

describe('sitemap-main-pages plugin', () => {
  it.each([false, true])(
    'never lists the questions pages (questionsEnabled=%s)',
    async questionsEnabled => {
      const urls = await run(questionsEnabled)

      expect(urls.length).toBeGreaterThan(0)
      expect(urls).toContain('/impact-score')
      expect(
        urls.filter(
          url => url === '/questions' || url.startsWith('/questions/')
        )
      ).toEqual([])
    }
  )

  it('lists in another edition its own slugs, without the French content', async () => {
    configureEditionHosts('nudger.fr=fr-FR,nudger.at=de-AT')
    const urls = await run(false, 'nudger.at')

    expect(urls).toEqual(
      expect.arrayContaining([
        '/',
        '/kategorien',
        '/impact-score',
        '/impressum',
        '/datenschutz',
      ])
    )
    for (const path of ['/blog', '/categories', '/releases']) {
      expect(urls).not.toContain(path)
    }
  })
})
