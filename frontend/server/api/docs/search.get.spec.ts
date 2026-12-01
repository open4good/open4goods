import { beforeEach, describe, expect, it, vi } from 'vitest'

type Row = Record<string, unknown> & { path: string }

const ROWS: Row[] = [
  {
    path: '/docs/en/guides/product-embed',
    title: 'Embed a product card',
    description: 'Show a Nudger product card on your site.',
    tags: ['integration'],
    body: {
      type: 'minimark',
      value: [['p', {}, 'Paste the iframe snippet of the widget.']],
    },
  },
  {
    path: '/docs/fr/guides/product-embed',
    title: 'Intégrer une fiche produit',
    body: {
      type: 'minimark',
      value: [['p', {}, "Collez l'extrait iframe du widget."]],
    },
  },
  {
    path: '/docs/en/drafts/widget-roadmap',
    title: 'Widget roadmap',
    draft: true,
    body: { type: 'minimark', value: [['p', {}, 'widget']] },
  },
  {
    path: '/docs/en/archive/old-widget',
    title: 'Old widget',
    published: false,
    body: { type: 'minimark', value: [['p', {}, 'widget']] },
  },
  {
    path: '/guides/dishwasher/meilleur-lave-vaisselle',
    title: 'Meilleur lave-vaisselle',
    body: { type: 'minimark', value: [['p', {}, 'widget']] },
  },
]

/**
 * `queryCollection` of `@nuxt/content/server` over ROWS: `(event, collection)`, as in Nitro, where
 * the one-argument form of the app composable fails.
 */
const queryCollectionMock = vi.hoisted(() => vi.fn())
const whereCalls: unknown[][] = []

vi.mock('@nuxt/content/server', () => ({
  queryCollection: queryCollectionMock,
}))

vi.mock('h3', async importOriginal => ({
  ...(await importOriginal<typeof import('h3')>()),
  getQuery: (event: { query: Record<string, string> }) => event.query,
  getRequestHeader: (event: { host: string }, name: string) =>
    name === 'host' ? event.host : undefined,
}))

const fakeQueryCollection = (event: unknown, collection: unknown) => {
  if (!event || typeof event !== 'object' || collection !== 'docs') {
    throw new Error('queryCollection(event, "docs") expected')
  }
  let rows = ROWS
  const query = {
    where(field: string, operator: string, value: string) {
      whereCalls.push([field, operator, value])
      rows = rows.filter(row => {
        const actual = String(row[field] ?? '')
        return operator === 'LIKE'
          ? actual.startsWith(value.replace(/%$/u, ''))
          : actual === value
      })
      return query
    },
    all: async () => rows,
  }
  return query
}

type SearchResult = { path: string; title: string; excerpt: string }

let hostCounter = 0
const search = async (query: Record<string, string>) => {
  vi.stubGlobal('defineEventHandler', (handler: unknown) => handler)
  const handler = (await import('./search.get')).default as unknown as (
    event: unknown
  ) => Promise<SearchResult[]>
  // A new host per call: the route caches its index by host, locale and base path.
  const event = { query, host: `test-${(hostCounter += 1)}.nudger.fr` }
  return { event, results: await handler(event) }
}

describe('GET /api/docs/search', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    whereCalls.length = 0
    queryCollectionMock.mockImplementation(fakeQueryCollection)
  })

  it('finds an existing doc by a word of its body, through the server query', async () => {
    const { event, results } = await search({ locale: 'en', query: 'iframe' })

    expect(queryCollectionMock).toHaveBeenCalledWith(event, 'docs')
    expect(whereCalls).toEqual([['path', 'LIKE', '/docs/en/%']])
    expect(results.map(result => result.path)).toEqual([
      '/docs/en/guides/product-embed',
    ])
    expect(results[0]).toMatchObject({
      title: 'Embed a product card',
      excerpt: 'Show a Nudger product card on your site.',
    })
  })

  it('leaves out drafts, unpublished docs and guides outside the base path', async () => {
    const { results } = await search({ locale: 'en', query: 'widget' })

    expect(results.map(result => result.path)).toEqual([
      '/docs/en/guides/product-embed',
    ])
  })

  it('falls back to the default locale for an unknown one', async () => {
    const { results } = await search({ locale: 'de', query: 'iframe' })

    expect(whereCalls).toEqual([['path', 'LIKE', '/docs/en/%']])
    expect(results.map(result => result.path)).toEqual([
      '/docs/en/guides/product-embed',
    ])
  })

  it('searches the requested locale', async () => {
    const { results } = await search({ locale: 'fr', query: 'extrait' })

    expect(results.map(result => result.path)).toEqual([
      '/docs/fr/guides/product-embed',
    ])
  })

  it('returns no result for an empty query, without querying the collection', async () => {
    const { results } = await search({ locale: 'en', query: '  ' })

    expect(results).toEqual([])
    expect(queryCollectionMock).not.toHaveBeenCalled()
  })
})
