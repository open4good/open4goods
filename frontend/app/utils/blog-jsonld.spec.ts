import { describe, expect, it } from 'vitest'
import { buildBlogArticleJsonLd } from './blog-jsonld'

const buildArticleGraph = (author?: string) => {
  const jsonLd = buildBlogArticleJsonLd({
    canonicalUrl: 'https://nudger.fr/blog/classe-energetique',
    locale: 'fr-FR',
    pageTitle: 'Classe énergétique',
    site: { name: 'Nudger', origin: 'https://nudger.fr' },
    breadcrumbs: [],
    article: { headline: 'Classe énergétique', author },
  })
  const graph = (jsonLd?.['@graph'] ?? []) as Record<string, unknown>[]
  const posting = graph.find(entry => entry['@type'] === 'BlogPosting')
  const organization = graph.find(entry => entry['@type'] === 'Organization')
  return { posting, organization }
}

describe('buildBlogArticleJsonLd author', () => {
  it('declares the team byline as the site Organization, not a Person', () => {
    const { posting, organization } = buildArticleGraph("l'équipe Nudger")

    expect(posting?.author).toEqual({
      '@id': 'https://nudger.fr/#organization',
    })
    expect(organization?.['@id']).toBe('https://nudger.fr/#organization')
  })

  it('declares a named byline as a Person', () => {
    const { posting } = buildArticleGraph('Thomas')

    expect(posting?.author).toEqual({ '@type': 'Person', name: 'Thomas' })
  })

  it('falls back to the site Organization when the article has no byline', () => {
    const { posting } = buildArticleGraph(undefined)

    expect(posting?.author).toEqual({
      '@id': 'https://nudger.fr/#organization',
    })
  })
})
