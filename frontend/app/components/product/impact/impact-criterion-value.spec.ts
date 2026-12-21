import { describe, expect, it } from 'vitest'
import { resolveComputedCriterionValue } from './impact-criterion-value'

// GOU-4735: a computed criterion (OVEN_ENERGY_CONSUMPTION_ELECTRIC_EQUIVALENT) has no indexed attribute of
// its key; the value column showed "—" instead of its kWh.
describe('resolveComputedCriterionValue', () => {
  const kwhConfig = { filteringType: 'NUMERIC', suffix: 'kWh/cycle' } as const

  it('reads the raw value of the score, two decimals at most', () => {
    expect(
      resolveComputedCriterionValue(
        { virtual: false, absolute: { value: 0.6607799428752776 } },
        kwhConfig
      )
    ).toBe('0.66')
  })

  it('gives no value for a virtual score, whose value is a fallback', () => {
    expect(
      resolveComputedCriterionValue(
        { virtual: true, absolute: { value: 0.66 } },
        kwhConfig
      )
    ).toBeNull()
  })

  it('gives no value for a criterion without unit, such as DATA_QUALITY', () => {
    expect(
      resolveComputedCriterionValue(
        { virtual: false, absolute: { value: 3.2 } },
        { filteringType: 'NUMERIC' }
      )
    ).toBeNull()
  })

  it('gives no value without config or without absolute value', () => {
    expect(
      resolveComputedCriterionValue({ virtual: false, absolute: { value: 1 } })
    ).toBeNull()
    expect(
      resolveComputedCriterionValue({ virtual: false }, kwhConfig)
    ).toBeNull()
  })
})
