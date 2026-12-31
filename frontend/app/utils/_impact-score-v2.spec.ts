import { describe, expect, it } from 'vitest'
import {
  haveDifferentCriteriaSets,
  shouldShowNotRatedAfterRatedNotice,
  resolveCoveragePercent,
  resolveLowCoverage,
  resolveCriteriaCount,
  resolveImpactScoreV2,
  resolveNotRatedReasonKey,
  resolveReservedPlaces,
} from './_impact-score-v2'
import type { ProductImpactScoreStatusDto } from '~~/shared/api-client'

const status = (real?: number, total?: number, version = 2) => ({
  status: 'RATED' as const,
  currentMethodologyVersion: version,
  realCriteriaCount: real,
  totalCriteriaCount: total,
})

describe('resolveImpactScoreV2', () => {
  it('returns null on a V1 vertical', () => {
    expect(resolveImpactScoreV2({ impactScore: status(3, 5, 1) })).toBeNull()
  })
})

describe('resolveCriteriaCount', () => {
  it('returns the counter in V2 and null when a count is missing', () => {
    expect(resolveCriteriaCount(status(3, 5))).toEqual({ count: 3, total: 5 })
    expect(resolveCriteriaCount(status(undefined, 5))).toBeNull()
    expect(resolveCriteriaCount(null)).toBeNull()
  })
})

describe('haveDifferentCriteriaSets', () => {
  it('is false for equal sets, V1 products and a single product', () => {
    expect(haveDifferentCriteriaSets([status(3, 5), status(3, 5)])).toBe(false)
    expect(haveDifferentCriteriaSets([status(3, 5), null])).toBe(false)
    expect(haveDifferentCriteriaSets([status(3, 5)])).toBe(false)
  })
  it('is true when counts differ', () => {
    expect(haveDifferentCriteriaSets([status(3, 5), status(4, 5)])).toBe(true)
  })
  it('compares the criteria themselves when counts are equal, and falls back on the counts when unknown', () => {
    const differ = (...criteria: Array<Set<string> | null>) =>
      haveDifferentCriteriaSets(
        criteria.map(() => status(2, 5)),
        criteria
      )
    expect(differ(new Set(['A', 'B']), new Set(['B', 'A']))).toBe(false)
    expect(differ(new Set(['A', 'B']), new Set(['A', 'C']))).toBe(true)
    expect(differ(new Set(['A', 'B']), null, new Set(['A', 'C']))).toBe(true)
    expect(differ(new Set(['A', 'B']), null)).toBe(false)
  })
})

describe('shouldShowNotRatedAfterRatedNotice', () => {
  const v2 = { scores: { impactScore: status(3, 5) } } as never
  const v1 = { scores: { impactScore: status(3, 5, 1) } } as never

  it('shows only on the Impact Score sort of a V2 vertical', () => {
    expect(
      shouldShowNotRatedAfterRatedNotice('scores.ECOSCORE.value', [v2])
    ).toBe(true)
    expect(shouldShowNotRatedAfterRatedNotice('price', [v2])).toBe(false)
    expect(shouldShowNotRatedAfterRatedNotice(null, [v2])).toBe(false)
    expect(
      shouldShowNotRatedAfterRatedNotice('scores.ECOSCORE.value', [v1])
    ).toBe(false)
  })
})

describe('resolveCoveragePercent', () => {
  it('never rounds up to the threshold (GOU-5744)', () => {
    expect(resolveCoveragePercent(0.795)).toBe(79)
    expect(resolveCoveragePercent(0.7999)).toBe(79)
    expect(resolveCoveragePercent(0.8)).toBe(80)
    // 0.29 * 100 is 28.999999999999996
    expect(resolveCoveragePercent(0.29)).toBe(29)
    expect(resolveCoveragePercent(1)).toBe(100)
    expect(resolveCoveragePercent(null)).toBeNull()
  })
})

describe('resolveLowCoverage', () => {
  const rule = (minRealWeightCoverage: number) => ({
    reservedPlaces: { places: 10, minRealWeightCoverage },
  })

  it('compares the exact coverage with the threshold of the category (GOU-5788)', () => {
    const low = (realWeightCoverage: number | null) =>
      resolveLowCoverage({ realWeightCoverage }, rule(0.8))

    expect(low(0.6)).toEqual({ percent: 60, threshold: 80 })
    expect(low(0.795)).toEqual({ percent: 79, threshold: 80 })
    expect(low(0)).toEqual({ percent: 0, threshold: 80 })
    expect(low(0.8)).toBeNull()
    // A sum of weights the batch accepts, with the same tolerance.
    expect(low(0.7999999999999999)).toBeNull()
    expect(low(0.86)).toBeNull()
    expect(low(null)).toBeNull()
  })

  it('follows the threshold of each category', () => {
    expect(resolveLowCoverage({ realWeightCoverage: 0.86 }, rule(0.9))).toEqual(
      { percent: 86, threshold: 90 }
    )
  })

  it('says nothing without coverage or without reserved places', () => {
    expect(resolveLowCoverage(undefined, rule(0.8))).toBeNull()
    expect(resolveLowCoverage({ realWeightCoverage: 0.2 }, null)).toBeNull()
    expect(
      resolveLowCoverage(
        { realWeightCoverage: 0.2 },
        { minRealWeightCoverage: 0.5 }
      )
    ).toBeNull()
  })
})

describe('resolveReservedPlaces', () => {
  it('gives the values of the sentence, or null when no place is reserved', () => {
    expect(
      resolveReservedPlaces({
        reservedPlaces: { places: 10, minRealWeightCoverage: 0.8 },
      })
    ).toEqual({ places: 10, percent: 80 })
    expect(resolveReservedPlaces({})).toBeNull()
    expect(resolveReservedPlaces(null)).toBeNull()
  })
})

describe('resolveNotRatedReasonKey', () => {
  const notRated = (reason: string) =>
    resolveNotRatedReasonKey({
      status: 'NOT_RATED',
      notRatedReason: reason as ProductImpactScoreStatusDto['notRatedReason'],
    })

  it.each(['LOW_COVERAGE', 'FEW_CRITERIA', 'NO_REAL_CRITERIA'])(
    'explains %s by missing data',
    reason => {
      expect(notRated(reason)).toBe('coverage')
    }
  )

  it('explains other reasons by a recalculation', () => {
    expect(notRated('OUTDATED_METHOD')).toBe('recalculating')
  })
})
