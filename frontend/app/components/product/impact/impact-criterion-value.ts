import type { AttributeConfigDto, ProductScoreDto } from '~~/shared/api-client'

/**
 * The value of a computed criterion, that no indexed attribute of the same key carries
 * (OVEN_ENERGY_CONSUMPTION_ELECTRIC_EQUIVALENT, POWER_DENSITY_SDR: GOU-4735). Its raw value is the
 * absolute value of the score, in the unit of its attribute config (suffix). A virtual score (a
 * missing value replaced by a fallback) and a criterion without a unit (DATA_QUALITY, brand scores,
 * whose absolute value is not a measure) give no value: the table keeps "—".
 */
export const resolveComputedCriterionValue = (
  score: Pick<ProductScoreDto, 'virtual' | 'absolute'>,
  attributeConfig?: Pick<AttributeConfigDto, 'filteringType' | 'suffix'> | null
): string | null => {
  if (score.virtual) {
    return null
  }

  if (
    attributeConfig?.filteringType !== 'NUMERIC' ||
    !attributeConfig.suffix?.trim()
  ) {
    return null
  }

  const value = score.absolute?.value
  if (typeof value !== 'number' || !Number.isFinite(value)) {
    return null
  }

  // Same rendering as a numeric indexed attribute ("1.42"), at most two decimals.
  return String(Math.round(value * 100) / 100)
}
