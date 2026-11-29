import { describe, expect, it } from 'vitest'

import { resolveProductRobots } from './product-robots'

describe('resolveProductRobots', () => {
  it('keeps an indexable product of an enabled vertical indexed', () => {
    expect(
      resolveProductRobots({ category: { enabled: true }, indexable: true })
    ).toBeUndefined()
  })

  it('serves noindex, follow for a product without offer nor current ImpactScore', () => {
    expect(
      resolveProductRobots({ category: { enabled: true }, indexable: false })
    ).toBe('noindex, follow')
  })

  it('does not read a missing indexable flag as false', () => {
    expect(
      resolveProductRobots({ category: { enabled: true } })
    ).toBeUndefined()
    expect(
      resolveProductRobots({ category: { enabled: true }, indexable: null })
    ).toBeUndefined()
  })

  it('serves noindex, follow for an uncategorised product', () => {
    expect(resolveProductRobots({ category: null, indexable: true })).toBe(
      'noindex, follow'
    )
  })

  it('keeps a hidden vertical fully out of the index', () => {
    expect(
      resolveProductRobots({ category: { enabled: false }, indexable: true })
    ).toBe('noindex, nofollow')
  })

  describe('duplicate pages (GOU-2733)', () => {
    const duplicate = {
      master: false,
      masterFullSlug: '/lave-vaisselles/8000000000001-valberg-975370',
    }

    it('never serves noindex on a page canonicalised to its master', () => {
      expect(
        resolveProductRobots({
          category: { enabled: true },
          indexable: false,
          duplicateGroup: duplicate,
        })
      ).toBeUndefined()
    })

    it('keeps D2 for the master page and without group', () => {
      expect(
        resolveProductRobots({
          category: { enabled: true },
          indexable: false,
          duplicateGroup: { master: true, masterFullSlug: '/a/b' },
        })
      ).toBe('noindex, follow')
      expect(
        resolveProductRobots({
          category: { enabled: true },
          indexable: false,
          duplicateGroup: null,
        })
      ).toBe('noindex, follow')
    })

    it('keeps a hidden vertical fully out of the index', () => {
      expect(
        resolveProductRobots({
          category: { enabled: false },
          indexable: true,
          duplicateGroup: duplicate,
        })
      ).toBe('noindex, nofollow')
    })
  })
})
