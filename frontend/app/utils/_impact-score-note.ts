import type { ProductCardDto, ProductDto } from '~~/shared/api-client'
import {
  isImpactScoreNotRated,
  resolveBetterThanPercent,
  resolveImpactScoreV2,
  resolvePositionLevel,
} from '~/utils/_impact-score-v2'
import type { ImpactScorePositionLevel } from '~/utils/_impact-score-v2'
import { isImpactScoreV3 } from '~/utils/_impact-score-v3'
import { resolvePrimaryImpactScore } from '~/utils/_product-scores'

/** Props of `ImpactScoreNote` read from a product (docs/design/note-et-score.md § 3). */
export interface ImpactScoreNoteData {
  /** Score out of 20; null when the product is not rated. */
  score: number | null
  level: ImpactScorePositionLevel | null
  betterThanPercent: number | null
  /** Vertical id: the component reads its plural name in the i18n table. */
  verticalId: string | null
  /** Version 3: the rank in percent is the only scale of words, without level. */
  rankOnly?: boolean
}

/**
 * The position level is read in every methodology version: the front-api
 * exposes it in V1 too (GOU-3883). As in the current rendering, only a V2
 * "not rated" status hides the score.
 */
export const resolveImpactScoreNote = (
  product: ProductDto | ProductCardDto
): ImpactScoreNoteData => {
  const status = product.scores?.impactScore ?? null
  const score = isImpactScoreNotRated(resolveImpactScoreV2(product.scores))
    ? null
    : resolvePrimaryImpactScore(product)
  return {
    score,
    level: score === null ? null : resolvePositionLevel(status?.level),
    betterThanPercent:
      score === null || !status ? null : resolveBetterThanPercent(status),
    verticalId: product.base?.vertical ?? null,
    ...(isImpactScoreV3(status) && { rankOnly: true }),
  }
}

/**
 * i18n key of the vertical in `components.impactScoreNote.categories` (plural
 * name and agreed participle), or null when the table has no entry: the note
 * then stays neutral.
 */
export const resolveNoteCategoryKey = (
  verticalId: string | null | undefined,
  te: (key: string) => boolean
): string | null => {
  const id = verticalId?.trim()
  if (!id) return null
  const key = `components.impactScoreNote.categories.${id}`
  return te(`${key}.name`) ? key : null
}
