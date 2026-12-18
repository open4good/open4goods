import { toBrandSourceDate } from '~/utils/_brand-source-date'
import type {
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
