import { describe, expect, it } from 'vitest'

import { isNoindexPath, resolveNoindexRobots } from './sitemap-config'

describe('resolveNoindexRobots', () => {
  it.each([
    '/metriks',
    '/docs-browser',
    '/comparer',
    '/vergleich',
    '/docs/api/overview',
  ])('marks %s noindex, follow', path => {
    expect(resolveNoindexRobots(path)).toBe('noindex, follow')
  })

  it('marks /rechercher noindex only when it carries a query', () => {
    expect(resolveNoindexRobots('/rechercher', { q: 'lave' })).toBe(
      'noindex, follow'
    )
    expect(resolveNoindexRobots('/rechercher')).toBeNull()
    expect(resolveNoindexRobots('/suche', { q: 'wasch' })).toBe(
      'noindex, follow'
    )
  })

  it('leaves commercial pages indexable', () => {
    expect(resolveNoindexRobots('/')).toBeNull()
    expect(resolveNoindexRobots('/contact')).toBeNull()
    expect(isNoindexPath('/documentation-produit')).toBe(false)
  })
})

describe('questions tracking', () => {
  it('marks /questions/suivi noindex', () => {
    expect(isNoindexPath('/questions/suivi/abc')).toBe(true)
    expect(isNoindexPath('/fragen/verfolgen/abc')).toBe(true)
    expect(isNoindexPath('/questions')).toBe(false)
  })
})
