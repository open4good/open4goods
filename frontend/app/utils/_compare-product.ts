import type { CompareProductEntry } from '~/services/compare/CompareService'
import { resolveBrandCriterion } from '~/utils/_impact-score-brand-part'
import {
  resolveCriteriaCount,
  resolveImpactScoreV2,
} from '~/utils/_impact-score-v2'
import type { ProductScoresDto } from '~~/shared/api-client'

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
