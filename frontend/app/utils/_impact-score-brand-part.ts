import { toBrandSourceDate } from '~/utils/_brand-source-date'
import type {
  BrandServiceBarometerDto,
  ProductImpactScoreBrandCriterionDto,
  ProductImpactScoreStatusDto,
} from '~~/shared/api-client'

/**
 * Brand part of the ImpactScore (GOU-3914, study GOU-3874 § 7). front-api sends
 * `brandCriteria` only while a brand criterion is active for the vertical; when it
 * is absent, nothing of the brand part is rendered.
 */

/** Anchor of the "Part marque" section of the category methodology page. */
export const BRAND_PART_SECTION_ID = 'category-impact-brand-part'

/** Brand criterion of the product for a score id, null when none is active. */
export const resolveBrandCriterion = (
  status: ProductImpactScoreStatusDto | null | undefined,
  scoreId: string | null | undefined
): ProductImpactScoreBrandCriterionDto | null => {
  const id = scoreId?.trim().toUpperCase()
  if (!id) return null
  return (
    status?.brandCriteria?.find(
      criterion => criterion.criterion?.trim().toUpperCase() === id
    ) ?? null
  )
}

/** Brand criterion of a criterion row and the score on 20 it shows. */
export type BrandCriterionScore = {
  /** Brand criterion of the score, null for a product criterion or a V1 matrix. */
  criterion: ProductImpactScoreBrandCriterionDto | null
  /** Score on 20 to show, null when there is none. */
  on20: number | null
}

/**
 * Brand criterion of an ImpactScore criterion and the score on 20 that its table row and
 * its card both show (GOU-4675). For a brand criterion of a V2 matrix (`BRAND_RELIABILITY`,
 * `BRAND_SUSTAINABILITY`, set by `resolveBrandCriterion`), that is its `valueOn20` (14,6),
 * since the `on20` of the score is rounded by the api (15). Falls back on `on20` for any
 * other criterion, a V1 matrix or a brand criterion without value.
 */
export const resolveBrandCriterionScore = (score: {
  on20?: number | null
  brandCriterion?: ProductImpactScoreBrandCriterionDto | null
}): BrandCriterionScore => {
  const criterion = score.brandCriterion ?? null
  const value = criterion?.valueOn20 ?? score.on20
  return {
    criterion,
    on20:
      value != null && Number.isFinite(Number(value)) ? Number(value) : null,
  }
}

/**
 * Label of an ImpactScore criterion (GOU-4469). A brand criterion has no attribute
 * config, so front-api names its score after its key and the matrix lists it under
 * its key alone: a criterion id with a key in `components.impactScore.brandPart.criteria`
 * takes that label. Any other criterion keeps the given label, else its id.
 */
export const resolveImpactCriterionLabel = (
  scoreId: string,
  label: string | null | undefined,
  t: (key: string) => string,
  te: (key: string) => boolean
): string => {
  const id = scoreId.trim().toUpperCase()
  const key = `components.impactScore.brandPart.criteria.${id}`
  if (id && te(key)) {
    return t(key)
  }
  return label?.trim() || scoreId
}

/** Why a brand has no value for the brand criterion of a vertical. */
export type BrandPartGap = 'excluded' | 'absent'

/**
 * Whether the products of a brand get no value for the brand criterion of a vertical
 * (GOU-4469), approximating from `BrandDto` the rule of the api batch
 * (`BrandReliabilityResolver`): `excluded` for a brand of the distributor that
 * publishes the barometer (`barometerPublisherBrand`), `absent` when no note of the
 * criterion's edition, for a family covering the vertical, has a reliability. Null when
 * the brand has such a note. Where the api gives no value but this says null:
 * - a note only in a family without `routing` among several covering the vertical
 *   (the api routes no product there; the front does not see `routing`);
 * - conflicting notes for the same brand and family;
 * - a brand excluded only by the api property `impactscore.brand-reliability-excluded-brands`;
 * - a TV of the LED/OLED family the brand is not rated in.
 */
export const resolveBrandPartGap = (
  brand: {
    publisherBrand: boolean
    serviceBarometer: readonly BrandServiceBarometerDto[]
  },
  verticalId: string | null | undefined,
  edition: string
): BrandPartGap | null => {
  if (brand.publisherBrand) {
    return 'excluded'
  }
  const vertical = verticalId?.trim()
  const wanted = edition.trim().toLowerCase()
  const rated =
    Boolean(vertical) &&
    brand.serviceBarometer.some(
      note =>
        note.edition?.trim().toLowerCase() === wanted &&
        (note.verticalIds ?? []).includes(vertical ?? '') &&
        note.reliability != null
    )
  return rated ? null : 'absent'
}

/**
 * Label of a barometer family id ("lave-linge-hublot"): `brands.barometer.families`,
 * else the id with hyphens read as spaces.
 */
export const barometerFamilyLabel = (
  family: string,
  t: (key: string) => string,
  te: (key: string) => boolean
): string => {
  const key = `brands.barometer.families.${family}`
  if (te(key)) {
    return t(key)
  }
  const words = family.replace(/[-_]+/g, ' ').trim()
  return words.charAt(0).toUpperCase() + words.slice(1)
}

/** Year of an edition: the edition id when it is one, else the publication year. */
export const barometerEditionYear = (
  edition: string,
  publishedAt: Date | string | null | undefined
): string => {
  if (/^\d{4}$/.test(edition)) return edition
  return toBrandSourceDate(publishedAt, 'en')?.iso.slice(0, 4) ?? edition
}

/** Share between 0 and 1 as a percentage ("4,8 %"), null when not a number. */
export const formatBrandPartShare = (
  value: number | null | undefined,
  locale: string
): string | null =>
  typeof value === 'number' && Number.isFinite(value)
    ? new Intl.NumberFormat(locale, {
        style: 'percent',
        maximumFractionDigits: 1,
      }).format(value)
    : null
