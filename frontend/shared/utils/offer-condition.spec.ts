import { describe, expect, it } from 'vitest'

import type { FilterRequestDto } from '~~/shared/api-client'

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

  it('counts a page served under both second-hand states once, as refurbished', () => {
    const url = 'https://shop.example/1'
    const other = { price: 310, url: 'https://shop.example/2' }

    expect(
      offersOfBucket(
        {
          OCCASION: [{ price: 300, url, condition: 'OCCASION' }, other],
          REFURBISHED: [{ price: 300, url, condition: 'REFURBISHED' }],
        },
        'occasion'
      )
    ).toEqual([{ price: 300, url, condition: 'REFURBISHED' }, other])
  })

  it('leaves a malformed body as it is, for front-api to refuse', () => {
    for (const body of [
      { filters: [null] },
      { filters: 'OCCASION' },
      {
        filters: [
          { field: 'price.conditions', operator: 'term', terms: 'OCCASION' },
          { field: 'price.conditions', operator: 'term', terms: [1, null] },
        ],
      },
      { filterGroups: [null] },
    ]) {
      expect(() =>
        widenSecondHandFilters(body as unknown as FilterRequestDto)
      ).not.toThrow()
    }
    expect(
      widenSecondHandFilters({ filters: [null] } as unknown as FilterRequestDto)
    ).toEqual({ filters: [null] })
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
