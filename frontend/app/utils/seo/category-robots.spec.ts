import { describe, expect, it } from 'vitest'

import { resolveCategoryRobots } from './category-robots'

const base = { isLoggedIn: false, edition: 'de-AT' as const }
const translated = {
  enabled: true,
  alternates: { 'de-AT': 'https://nudger.at/fernseher' },
}

describe('resolveCategoryRobots', () => {
  it('keeps a category that is not open out of the index', () => {
    const category = { ...translated, enabled: false }

    for (const edition of ['fr-FR', 'de-AT'] as const) {
      expect(resolveCategoryRobots({ ...base, category, edition })).toBe(
        'noindex, nofollow'
      )
    }
    expect(
      resolveCategoryRobots({
        category,
        isLoggedIn: true,
        edition: 'fr-FR',
      })
    ).toBeUndefined()
  })

  it('makes a category noindex where it is not translated, never in French', () => {
    const category = { enabled: true }

    expect(resolveCategoryRobots({ ...base, category })).toBe('noindex, follow')
    expect(
      resolveCategoryRobots({ ...base, category, edition: 'fr-FR' })
    ).toBeUndefined()
    expect(
      resolveCategoryRobots({ ...base, category: translated })
    ).toBeUndefined()
  })

  it('needs the texts of the sub-category too', () => {
    const texts = { h1Title: 'a', metaTitle: 'b', metaDescription: 'c' }

    expect(
      resolveCategoryRobots({
        ...base,
        category: translated,
        subCategory: { h1Title: 'a' },
      })
    ).toBe('noindex, follow')
    expect(
      resolveCategoryRobots({
        ...base,
        category: translated,
        subCategory: texts,
      })
    ).toBeUndefined()
  })
})
