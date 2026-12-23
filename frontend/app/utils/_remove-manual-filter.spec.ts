import { describe, expect, it } from 'vitest'
import type { Filter } from '~~/shared/api-client'
import { removeManualFilter } from './_remove-manual-filter'

const brands: Filter = {
  field: 'brand',
  operator: 'term',
  terms: ['CANDY', 'BOSCH'],
}
const color: Filter = { field: 'color', operator: 'term', terms: ['CANDY'] }
const price: Filter = { field: 'price', operator: 'range', min: 1, max: 2 }

describe('removeManualFilter', () => {
  it('removes only the given value, without mutating the filters', () => {
    const filters = [brands, color, price]

    expect(removeManualFilter(filters, 'brand', 'term', 'CANDY')).toEqual([
      { ...brands, terms: ['BOSCH'] },
      color,
      price,
    ])
    expect(filters).toEqual([brands, color, price])
    expect(brands.terms).toEqual(['CANDY', 'BOSCH'])
  })

  it('removes the filter with its last value', () => {
    expect(
      removeManualFilter([color, price], 'color', 'term', 'CANDY')
    ).toEqual([price])
  })

  it('removes the range of the field only', () => {
    const priceTerm: Filter = { field: 'price', operator: 'term', terms: ['1'] }

    expect(
      removeManualFilter([brands, priceTerm, price], 'price', 'range', null)
    ).toEqual([brands, priceTerm])
  })
})
