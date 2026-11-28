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
})
