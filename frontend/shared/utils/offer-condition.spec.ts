import { describe, expect, it } from 'vitest'

import {
  offersOfBucket,
  resolveOfferBucket,
  widenSecondHandFilters,
} from './offer-condition'

describe('offer condition buckets (GOU-4579)', () => {
  it('puts every condition other than NEW in the second-hand bucket', () => {
    expect(
      ['NEW', 'OCCASION', 'REFURBISHED', '', null, undefined].map(
        resolveOfferBucket
      )
    ).toEqual(['new', 'occasion', 'occasion', null, null, null])
  })

  it('merges the second-hand offers, cheapest first, and leaves the new ones apart', () => {
    const offers = {
      NEW: [{ price: 500 }],
      OCCASION: [{ price: 300 }, { price: 340 }],
      REFURBISHED: [{ price: 320 }],
    }

    expect(offersOfBucket(offers, 'occasion')).toEqual([
      { price: 300 },
      { price: 320 },
      { price: 340 },
    ])
    expect(offersOfBucket(offers, 'new')).toEqual([{ price: 500 }])
    expect(offersOfBucket(undefined, 'occasion')).toEqual([])
  })

  it('widens the second-hand filters, groups included, and nothing else', () => {
    const condition = (...terms: string[]) => ({
      field: 'price.conditions',
      operator: 'term' as const,
      terms,
    })
    const brand = { ...condition('OCCASION'), field: 'brand' }

    expect(
      widenSecondHandFilters({
        filters: [condition('OCCASION'), brand],
        filterGroups: [
          { must: [condition('NEW')], should: [condition('NEW', 'OCCASION')] },
        ],
      })
    ).toEqual({
      filters: [condition('OCCASION', 'REFURBISHED'), brand],
      filterGroups: [
        {
          must: [condition('NEW')],
          should: [condition('NEW', 'OCCASION', 'REFURBISHED')],
        },
      ],
    })
    expect(widenSecondHandFilters(undefined)).toBeUndefined()
  })
})
