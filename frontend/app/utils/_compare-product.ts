import type { CompareProductEntry } from '~/services/compare/CompareService'
import { resolveBrandCriterion } from '~/utils/_impact-score-brand-part'
import {
  resolveCriteriaCount,
  resolveImpactScoreV2,
} from '~/utils/_impact-score-v2'
import type { AttributeConfigDto, ProductScoresDto } from '~~/shared/api-client'

/** Model shown for a compared product: its reference, else its title. */
export const productModelLabel = (entry: CompareProductEntry): string =>
  entry.model ?? entry.title ?? '—'

/** Brand and model, to name a compared product in a sentence. */
export const productName = (entry: CompareProductEntry): string =>
  [entry.brand, productModelLabel(entry)].filter(Boolean).join(' ')

/** Initials that stand for a product without image. */
export const productInitials = (title: string): string =>
  title
    .split(/\s+/)
    .filter(Boolean)
    .map(part => part[0]?.toUpperCase())
    .slice(0, 2)
    .join('')

/**
 * Criteria of the matrix that the score of a product rests on: weighted above 0, filled in, brand criteria apart since
 * they are out of the coverage. Null when they do not add up to the count of the API: the matrix is then not the one
 * of the score.
 */
export const resolveFilledCriteria = (
  scores: ProductScoresDto | null | undefined,
  weights: Readonly<Record<string, number>> | null | undefined
): ReadonlySet<string> | null => {
  const count = resolveCriteriaCount(resolveImpactScoreV2(scores))
  if (!count || !weights) return null
  const filled = new Set(
    Object.entries(scores?.scores ?? {})
      .filter(([, score]) => score && !score.virtual)
      .map(([id]) => id.toUpperCase())
  )
  const criteria = new Set(
    Object.entries(weights)
      .filter(
        ([id, weight]) =>
          weight > 0 &&
          filled.has(id.toUpperCase()) &&
          !resolveBrandCriterion(scores?.impactScore, id)
      )
      .map(([id]) => id.toUpperCase())
  )
  return criteria.size === count.count ? criteria : null
}

/** Attributes without a better direction: a size suits a place, the biggest is not the best. */
const ATTRIBUTES_WITHOUT_BEST = new Set(['HEIGHT', 'WIDTH', 'DEPTH'])

/**
 * Direction of the best value of an attribute, or null when it has none. The API answers `GREATER` for an attribute
 * that declares no direction, so its configuration alone does not tell.
 */
export const resolveBetterDirection = (
  key: string,
  config: Pick<AttributeConfigDto, 'userBetterIs'> | null | undefined
): 'higher' | 'lower' | null => {
  if (ATTRIBUTES_WITHOUT_BEST.has(key)) return null
  return config?.userBetterIs === 'LOWER' ? 'lower' : 'higher'
}

/**
 * Columns that hold the best value of a row, judged on the value the visitor reads: two scores shown "14,5" are a tie,
 * two equal prices too, one being refurbished or not. None with fewer than two values, or when they are all equal:
 * nothing is then better than the rest.
 */
export const resolveBestColumns = (
  values: ReadonlyArray<number | null>,
  labels: ReadonlyArray<string | null>,
  preference: 'higher' | 'lower'
): Set<number> => {
  const candidates = values.flatMap((value, index) =>
    value === null ? [] : [{ index, value, label: labels[index] ?? null }]
  )
  if (candidates.length < 2) return new Set()
  const target = (preference === 'higher' ? Math.max : Math.min)(
    ...candidates.map(({ value }) => value)
  )
  const bestLabels = new Set(
    candidates
      .filter(({ value, label }) => value === target && label !== null)
      .map(({ label }) => label)
  )
  const best = candidates.filter(
    ({ value, label }) => value === target || bestLabels.has(label)
  )
  return best.length === candidates.length
    ? new Set()
    : new Set(best.map(({ index }) => index))
}
