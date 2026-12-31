import { ECOSCORE_RELATIVE_FIELD } from '~/constants/scores'
import type {
  ImpactScoreConfigDto,
  ProductCardDto,
  ProductImpactScoreStatusDto,
  ProductScoresDto,
} from '~~/shared/api-client'

/** First methodology version whose `impactScore` block the frontend displays. */
export const IMPACT_SCORE_V2_MIN_VERSION = 2

export type ImpactScorePositionLevel = 'excellent' | 'good' | 'fair' | 'poor'

const POSITION_LEVELS: readonly ImpactScorePositionLevel[] = [
  'excellent',
  'good',
  'fair',
  'poor',
]

export type ImpactScoreNotRatedReasonKey = 'coverage' | 'recalculating'

/**
 * Returns the `impactScore` status block only when the vertical runs the
 * method V2 or later. In V1 it returns null: the caller keeps the historical
 * rendering untouched. The version rule itself lives in the front-api.
 */
export const resolveImpactScoreV2 = (
  scores?: ProductScoresDto | null
): ProductImpactScoreStatusDto | null => {
  const status = scores?.impactScore
  if (!status) return null
  if ((status.currentMethodologyVersion ?? 1) < IMPACT_SCORE_V2_MIN_VERSION) {
    return null
  }
  return status
}

export const isImpactScoreNotRated = (
  status: ProductImpactScoreStatusDto | null | undefined
): boolean => status?.status === 'NOT_RATED'

export const resolvePositionLevel = (
  level?: string | null
): ImpactScorePositionLevel | null =>
  POSITION_LEVELS.find(candidate => candidate === level) ?? null

/**
 * Rank level of the product page ImpactScore panel. The panel names the rank
 * in the category in every methodology version, like the hero pill (GOU-3883,
 * GOU-4068): a level, or null for no level word.
 */
export const resolvePanelPositionLevel = (
  scores: ProductScoresDto | null | undefined
): ImpactScorePositionLevel | null =>
  resolvePositionLevel(scores?.impactScore?.level)

/** Reasons for missing data; FEW_CRITERIA (GOU-3467) is not in the generated client until its release. */
const COVERAGE_REASONS: ReadonlyArray<string> = [
  'LOW_COVERAGE',
  'FEW_CRITERIA',
  'NO_REAL_CRITERIA',
]

export const resolveNotRatedReasonKey = (
  status: ProductImpactScoreStatusDto
): ImpactScoreNotRatedReasonKey =>
  COVERAGE_REASONS.includes(status.notRatedReason ?? '')
    ? 'coverage'
    : 'recalculating'

/** Position in percent, only when the rated population allows a comparison. */
export const resolveBetterThanPercent = (
  status: ProductImpactScoreStatusDto
): number | null => {
  const percent = status.betterThanPercent
  if (typeof percent !== 'number' || !Number.isFinite(percent)) return null
  if ((status.ratedCount ?? 0) <= 1) return null
  return Math.max(0, Math.min(Math.round(percent), 100))
}

export interface ImpactScoreCriteriaCount {
  count: number
  total: number
}

/** "x criteria out of y filled in", only when both counts are known. */
export const resolveCriteriaCount = (
  status: ProductImpactScoreStatusDto | null | undefined
): ImpactScoreCriteriaCount | null => {
  const count = status?.realCriteriaCount
  const total = status?.totalCriteriaCount
  if (typeof count !== 'number' || typeof total !== 'number') return null
  return { count, total }
}

const isSameSet = (a: ReadonlySet<string>, b: ReadonlySet<string>): boolean =>
  a.size === b.size && [...a].every(id => b.has(id))

/**
 * Whether the compared V2 products rest on different criteria: their counts or
 * totals differ, or, at equal counts, the criteria themselves when `criteria`
 * gives them (same order as `statuses`, null when unknown). Products without a
 * V2 block (V1) or without counts are ignored.
 */
export const haveDifferentCriteriaSets = (
  statuses: ReadonlyArray<ProductImpactScoreStatusDto | null | undefined>,
  criteria: ReadonlyArray<ReadonlySet<string> | null> = []
): boolean => {
  const counts = statuses
    .map(resolveCriteriaCount)
    .filter((c): c is ImpactScoreCriteriaCount => c !== null)
  if (counts.length < 2) return false
  const [first] = counts
  if (counts.some(c => c.count !== first!.count || c.total !== first!.total)) {
    return true
  }
  const [firstSet, ...otherSets] = criteria.filter(set => set !== null)
  return otherSets.some(set => !isSameSet(firstSet!, set))
}

/** Same as `ImpactScoreCoverage.TOLERANCE` of the batch: a sum of weights is not exact. */
const COVERAGE_TOLERANCE = 1e-9

/**
 * Whole percent of the weight of the criteria filled in, rounded down: 79.5 %
 * never reads "80 %" next to a rule that asks for 80 % (GOU-5744).
 */
export const resolveCoveragePercent = (
  coverage: number | null | undefined
): number | null =>
  typeof coverage === 'number' && Number.isFinite(coverage)
    ? Math.floor((coverage + COVERAGE_TOLERANCE) * 100)
    : null

/**
 * Values of the sentence on the first places a category reserves to well
 * documented products (GOU-5744), or null when it reserves none.
 */
export const resolveReservedPlaces = (
  config: ImpactScoreConfigDto | null | undefined
): { places: number; percent: number } | null => {
  const places = config?.reservedPlaces?.places
  const percent = resolveCoveragePercent(
    config?.reservedPlaces?.minRealWeightCoverage
  )
  return places && percent ? { places, percent } : null
}

/**
 * Percents of the « low data quality » alert (GOU-5788): the criteria filled in
 * weigh less than the category asks for its first places. Null when they reach
 * it, when the coverage is unknown and when the category reserves no place.
 */
export const resolveLowCoverage = (
  status: ProductImpactScoreStatusDto | null | undefined,
  config: ImpactScoreConfigDto | null | undefined
): { percent: number; threshold: number } | null => {
  const coverage = status?.realWeightCoverage
  const minCoverage = config?.reservedPlaces?.minRealWeightCoverage
  const percent = resolveCoveragePercent(coverage)
  const threshold = resolveCoveragePercent(minCoverage)
  if (percent === null || threshold === null) return null
  return coverage! < minCoverage! - COVERAGE_TOLERANCE
    ? { percent, threshold }
    : null
}

/**
 * The front-api already lists the not rated products last: the page only
 * says so when the active sort is the Impact Score on a V2 vertical.
 */
export const shouldShowNotRatedAfterRatedNotice = (
  sortField: string | null | undefined,
  products: ReadonlyArray<ProductCardDto>
): boolean =>
  sortField === ECOSCORE_RELATIVE_FIELD &&
  products.some(product => resolveImpactScoreV2(product.scores) !== null)
