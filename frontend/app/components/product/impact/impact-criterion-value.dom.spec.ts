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

  // GOU-5285: derived criterion, "—" in the table while its card showed 7.5.
  it('reads REPAIRABILITY_OR_DURABILITY_INDEX, whose unit is /10', () => {
    const indexConfig = { filteringType: 'NUMERIC', suffix: '/10' } as const

    expect(
      resolveComputedCriterionValue(
        { virtual: false, absolute: { value: 7.5 } },
        indexConfig
      )
    ).toBe('7.5')
    expect(
      resolveComputedCriterionValue(
        { virtual: true, absolute: { value: 7.5 } },
        indexConfig
      )
    ).toBeNull()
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
