import { describe, expect, it } from 'vitest'

import { resolveSiteFigures } from './_site-figures'

describe('resolveSiteFigures (GOU-5738)', () => {
  it('reads the four figures, a category without rated product left out', () => {
    expect(
      resolveSiteFigures({
        affiliationPartnersCount: 141,
        impactScoreProductsCount: 17_166,
        gtinOpenDataItemsCount: 84_600_000,
        isbnOpenDataItemsCount: 51_100_000,
        detailedStats: {
          tv: { ratedProducts: 10 },
          oven: { ratedProducts: 0 },
          fridge: { ratedProducts: 3 },
          fan: {},
        },
      })
    ).toEqual({
      partnersCount: 141,
      ratedProductsCount: 17_166,
      ratedCategoriesCount: 2,
      openDataMillions: 136,
    })
  })

  it.each([null, undefined, {}])('gives no figure for %o', stats => {
    expect(Object.values(resolveSiteFigures(stats))).toEqual(
      Array(4).fill(undefined)
    )
  })

  it.each([
    { gtinOpenDataItemsCount: 84_600_000, isbnOpenDataItemsCount: null },
    { gtinOpenDataItemsCount: null, isbnOpenDataItemsCount: 51_100_000 },
    { gtinOpenDataItemsCount: 0, isbnOpenDataItemsCount: 0 },
    { gtinOpenDataItemsCount: 400_000, isbnOpenDataItemsCount: 0 },
  ])('hides the open data figure for %o', stats => {
    expect(resolveSiteFigures(stats).openDataMillions).toBeUndefined()
  })

  it('refuses a count that is negative or not a number', () => {
    const figures = resolveSiteFigures({
      affiliationPartnersCount: -1,
      impactScoreProductsCount: Number.NaN,
    })

    expect(figures.partnersCount).toBeUndefined()
    expect(figures.ratedProductsCount).toBeUndefined()
  })
})
