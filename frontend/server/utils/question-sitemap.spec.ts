import { describe, expect, it } from 'vitest'

import { questionsToSitemapUrls } from './question-sitemap'

describe('questionsToSitemapUrls', () => {
  it('lists the global hub, the vertical hubs and every page', () => {
    const urls = questionsToSitemapUrls([
      {
        verticalId: 'tv',
        slug: 'a',
        reformulation: 'r',
        publishedAt: 1_700_000_000_000,
      },
      { verticalId: 'tv', slug: 'b', reformulation: 'r', publishedAt: 0 },
      { verticalId: undefined, slug: 'c', reformulation: 'r', publishedAt: 1 },
    ])
    expect(urls.map(url => url.loc)).toEqual([
      '/questions',
      '/tv/questions/a',
      '/tv/questions/b',
      '/tv/questions',
    ])
    expect(urls[1]?.lastmod).toBe('2023-11-14T22:13:20.000Z')
    expect(urls[2]?.lastmod).toBeUndefined()
  })
})
