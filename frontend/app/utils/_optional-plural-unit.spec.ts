import { describe, expect, it } from 'vitest'
import {
  endsWithUnit,
  hasOptionalPlural,
  resolveOptionalPlural,
} from './_optional-plural-unit'

describe('resolveOptionalPlural', () => {
  it.each([
    ['fr-FR', 'an(s)', 0, 'an'],
    ['fr-FR', 'an(s)', 1, 'an'],
    ['fr-FR', 'an(s)', 1.5, 'an'],
    ['fr-FR', 'an(s)', '1,5', 'an'],
    ['fr-FR', 'an(s)', 2, 'ans'],
    ['fr-FR', 'an(s)', '2', 'ans'],
    ['fr-FR', 'cycle(s)', 800, 'cycles'],
    ['fr-FR', 'cycle(s)', 1_000_000, 'cycles'],
    ['de-AT', 'Jahr(e)', 0, 'Jahre'],
    ['de-AT', 'Jahr(e)', 1, 'Jahr'],
    ['de-AT', 'Jahr(e)', 1.5, 'Jahre'],
    ['de-AT', 'Jahr(e)', 2, 'Jahre'],
  ])('%s: %s for %s is %s', (locale, unit, value, expected) => {
    expect(resolveOptionalPlural(unit, value, locale)).toBe(expected)
  })

  it.each(['kWh/an', 'Zyklus', 'kg', '"', 'LCP (s)'])(
    'leaves %s unchanged',
    unit => {
      expect(hasOptionalPlural(unit)).toBe(false)
      expect(resolveOptionalPlural(unit, 2, 'fr-FR')).toBe(unit)
    }
  )

  it.each(['A', '2 ans', '', null, undefined, Number.NaN])(
    'leaves the unit unchanged for the value %s',
    value => {
      expect(resolveOptionalPlural('an(s)', value, 'fr-FR')).toBe('an(s)')
    }
  )
})

describe('endsWithUnit', () => {
  it('recognises every form of the unit', () => {
    expect(endsWithUnit('1 an', 'an(s)')).toBe(true)
    expect(endsWithUnit('2 Ans', 'an(s)')).toBe(true)
    expect(endsWithUnit('45 cm', 'cm')).toBe(true)
    expect(endsWithUnit('2', 'an(s)')).toBe(false)
  })
})
