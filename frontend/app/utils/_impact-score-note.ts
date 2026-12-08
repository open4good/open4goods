import type { ProductCardDto, ProductDto } from '~~/shared/api-client'
import {
  isImpactScoreNotRated,
  resolveBetterThanPercent,
  resolveImpactScoreV2,
  resolvePositionLevel,
} from '~/utils/_impact-score-v2'
import type { ImpactScorePositionLevel } from '~/utils/_impact-score-v2'
import { resolvePrimaryImpactScore } from '~/utils/_product-scores'

/** Props of `ImpactScoreNote` read from a product (docs/design/note-et-score.md § 3). */
export interface ImpactScoreNoteData {
  /** Score out of 20; null when the product is not rated. */
  score: number | null
  level: ImpactScorePositionLevel | null
  betterThanPercent: number | null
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
  }
}

/** Plural name of the vertical written in the frame ("lave-linge"), from its home title. */
export const toVerticalPluralName = (
  title: string | null | undefined,
  locale?: string
): string => {
  const trimmed = title?.trim() ?? ''
  try {
    return trimmed.toLocaleLowerCase(locale)
  } catch {
    return trimmed.toLowerCase()
  }
}

/** Plural name of the product's vertical, from a map keyed by vertical id. */
export const resolveNoteCategory = (
  product: ProductDto | ProductCardDto,
  pluralNames: Readonly<Record<string, string>> | undefined
): string => {
  const verticalId = product.base?.vertical
  return (verticalId && pluralNames?.[verticalId]) || ''
}
