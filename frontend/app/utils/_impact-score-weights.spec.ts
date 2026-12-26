import { describe, expect, it } from 'vitest'
import { roundImpactWeights } from './_impact-score-weights'

const sum = (values: Record<string, number>) =>
  Object.values(values).reduce((total, value) => total + value, 0)

/** Matrices served in production on 2026-12-26, with the total the former per-weight rounding displayed. */
const MATRICES: Array<[string, number, Record<string, number>]> = [
  [
    'tv',
    101,
    {
      MINAVAILABILITYSPAREPARTSYEARS: 0.0963855,
      MINAVAILABILITYSOFTWAREUPDATESYEARS: 0.0843373,
      MINGUARANTEEDSUPPORTYEARS: 0.060241,
      POWER_CONSUMPTION_OFF: 0.0361446,
      CLASSE_ENERGY_SDR: 0.1686747,
      WARRANTY: 0.0843373,
      POWER_CONSUMPTION_STANDBY_NETWORKD: 0.060241,
      REPAIRABILITY_OR_DURABILITY_INDEX: 0.1686747,
      CLASSE_ENERGY_HDR: 0.0481928,
      POWER_DENSITY_SDR: 0.0963855,
      POWER_CONSUMPTION_SDR: 0.0963855,
    },
  ],
  [
    'oven',
    101,
    {
      OVEN_ENERGY_CONSUMPTION_ELECTRIC_EQUIVALENT: 0.4117647,
      WARRANTY: 0.2352941,
      WEIGHT: 0.1176471,
      CLASSE_ENERGY: 0.2352941,
    },
  ],
  [
    'washing-machine',
    98,
    {
      WATER_CONSUMPTION: 0.2045455,
      WARRANTY: 0.1136364,
      ENERGY_EFFICIENCY_INDEX: 0.25,
      NOISE_LEVEL: 0.0340909,
      POWER_CONSUMPTION_OFF: 0.0227273,
      WEIGHT: 0.0340909,
      REPAIRABILITY_OR_DURABILITY_INDEX: 0.1363636,
      CLASSE_ENERGY: 0.2045455,
    },
  ],
  [
    'wine-cooler',
    99,
    {
      CLASSE_ENERGY: 0.3529412,
      ENERGY_CONSUMPTION_ANNUAL: 0.2941176,
      NOISE_LEVEL: 0.1176471,
      WARRANTY: 0.1411765,
      WEIGHT: 0.0941176,
    },
  ],
]

describe('roundImpactWeights', () => {
  it.each(MATRICES)(
    'displays exactly 100 %% for %s (%i %% when each weight is rounded alone)',
    (_vertical, formerTotal, weights) => {
      expect(
        sum(
          Object.fromEntries(
            Object.entries(weights).map(([key, weight]) => [
              key,
              Math.round(weight * 100),
            ])
          )
        )
      ).toBe(formerTotal)

      const rounded = roundImpactWeights(weights)
      expect(Object.keys(rounded)).toEqual(Object.keys(weights))
      expect(sum(rounded)).toBe(100)
      for (const [key, weight] of Object.entries(weights)) {
        expect(Math.abs(rounded[key]! - weight * 100)).toBeLessThan(1)
      }
    }
  )

  it.each(MATRICES)(
    'never shows a heavier criterion of %s below a lighter one',
    (_vertical, _formerTotal, weights) => {
      const rounded = roundImpactWeights(weights)
      const byWeight = Object.entries(weights)
        .sort(([, a], [, b]) => b - a)
        .map(([key]) => rounded[key]!)
      expect(byWeight).toEqual([...byWeight].sort((a, b) => b - a))
    }
  )

  it('breaks a tie on the remainder in the order of the matrix, every time', () => {
    const third = 1 / 3
    expect(roundImpactWeights({ B: third, A: third, C: third })).toEqual({
      B: 34,
      A: 33,
      C: 33,
    })
    expect(roundImpactWeights({ C: third, B: third, A: third })).toEqual({
      C: 34,
      B: 33,
      A: 33,
    })
  })

  it('serves the larger weight first when the remainders are equal', () => {
    // 9.41176 and 29.41176: same remainder, the matrix lists the lighter one first.
    const rounded = roundImpactWeights({
      WEIGHT: 0.0941176,
      ENERGY_CONSUMPTION_ANNUAL: 0.2941176,
      CLASSE_ENERGY: 0.3529412,
      NOISE_LEVEL: 0.1176471,
      WARRANTY: 0.1411765,
    })
    expect(rounded.ENERGY_CONSUMPTION_ANNUAL).toBe(30)
    expect(rounded.WEIGHT).toBe(9)
  })

  it('leaves exact percentages alone, float noise included', () => {
    expect(roundImpactWeights({ A: 0.29, B: 0.57, C: 0.14 })).toEqual({
      A: 29,
      B: 57,
      C: 14,
    })
  })

  it('keeps the real total of an incomplete matrix and reads a missing weight as 0', () => {
    expect(roundImpactWeights({ A: 0.3, B: 0.25, C: null })).toEqual({
      A: 30,
      B: 25,
      C: 0,
    })
    expect(roundImpactWeights({})).toEqual({})
  })
})
