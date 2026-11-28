import { describe, expect, it } from 'vitest'
import { isFiltersCollapsedCookie } from './category-filters'

describe('isFiltersCollapsedCookie (GOU-2825)', () => {
  it('is collapsed only for the raw value true', () => {
    expect(isFiltersCollapsedCookie('true')).toBe(true)
  })

  it.each(['%22true%22', '"true"', 'false', 'True', '', null, undefined, true])(
    'is expanded for %j',
    value => {
      expect(isFiltersCollapsedCookie(value)).toBe(false)
    }
  )
})
