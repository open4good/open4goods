import { mdiTagOutline, mdiShieldCheckOutline } from '@mdi/js'
import type {
  ProductDto,
  ProductPriceHistoryEntryDto,
} from '~~/shared/api-client'

export type VerdictLevel =
  'excellent' | 'good' | 'fair' | 'poor' | 'insufficient'

export interface VerdictDimension {
  level: VerdictLevel
  score: number | null
  scoreOutOf?: number
  labelKey: string
  color: string
  icon: string
  text?: string
}

export interface PriceVerdict {
  level: 'good' | 'fair' | 'poor' | 'insufficient'
  deviationPercent: number | null
  currentPrice: number | null
  medianPrice: number | null
  labelKey: string
  color: string
  icon: string
}

export const getImpactLevel = (score: number): VerdictLevel => {
  if (score >= 17) return 'excellent'
  if (score >= 14) return 'good'
  if (score >= 11) return 'fair'
  if (score >= 8) return 'poor'
  return 'insufficient'
}

export const getImpactColor = (level: VerdictLevel): string => {
  switch (level) {
    case 'excellent':
    case 'good':
      return 'success'
    case 'fair':
    case 'poor':
      return 'warning'
    case 'insufficient':
    default:
      return 'error'
  }
}

export const calculateMedianPrice = (
  entries?: ProductPriceHistoryEntryDto[]
): number | null => {
  if (!entries || entries.length === 0) return null
  const prices = entries
    .map(e => e.price)
    .filter((p): p is number => typeof p === 'number' && Number.isFinite(p))
    .sort((a, b) => a - b)

  if (prices.length === 0) return null
  const mid = Math.floor(prices.length / 2)
  if (prices.length % 2 !== 0) {
    return prices[mid]
  }
  return (prices[mid - 1] + prices[mid]) / 2
}

/** Fewest price records for a usual price, as `ProductViewMapper.MIN_HISTORY_POINTS`. */
const MIN_HISTORY_POINTS = 3

/**
 * The usual price of a history: the median of the shown offer's merchant, when
 * it has at least {@link MIN_HISTORY_POINTS} records, capped by the median of
 * all records. Without those records, none (GOU-3205); with `merchantOnly` off
 * (`runtimeConfig.public.usualPriceMerchantOnly`), the median of all records.
 *
 * Same rule as `ProductViewMapper.usualPrice` (mcp-server), which explains it:
 * a marketplace seller's placeholder price on a day without the cheap merchant
 * pulls the median of all records up, and the cap keeps an always expensive
 * merchant flagged high. Most merchants have no 3 records yet: the history
 * records the best price only, and its records before GOU-3000 no merchant.
 * Change both together.
 */
export const calculateUsualPrice = (
  entries: ProductPriceHistoryEntryDto[] | undefined,
  merchant: string | null | undefined,
  merchantOnly = true
): number | null => {
  const all = calculateMedianPrice(entries)
  const fallback = merchantOnly ? null : all
  if (all === null || !merchant) {
    return fallback
  }
  const own = (entries ?? []).filter(
    entry =>
      entry.datasourceName === merchant &&
      typeof entry.price === 'number' &&
      Number.isFinite(entry.price)
  )
  if (own.length < MIN_HISTORY_POINTS) {
    return fallback
  }
  const ownMedian = calculateMedianPrice(own)
  return ownMedian !== null && ownMedian <= all ? ownMedian : all
}

/**
 * @param merchantOnly `runtimeConfig.public.usualPriceMerchantOnly`: no verdict
 * without a usual price of the shown merchant (GOU-3205)
 */
export const getPriceVerdict = (
  product: ProductDto,
  merchantOnly = true
): PriceVerdict => {
  const shownOffer =
    product.offers?.bestNewOffer?.price != null
      ? product.offers.bestNewOffer
      : product.offers?.bestPrice
  const currentPrice = shownOffer?.price ?? null
  const historyEntries = product.offers?.newHistory?.entries
  const usualPrice = calculateUsualPrice(
    historyEntries,
    shownOffer?.datasourceName,
    merchantOnly
  )
  // front-api's average is the mean of all records: never a usual price of
  // the merchant.
  const medianPrice = merchantOnly
    ? usualPrice
    : (usualPrice ?? product.offers?.newHistory?.average ?? null)

  const validHistoryCount = (historyEntries ?? [])
    .map(e => e.price)
    .filter(
      (p): p is number => typeof p === 'number' && Number.isFinite(p)
    ).length

  if (
    currentPrice === null ||
    medianPrice === null ||
    medianPrice === 0 ||
    validHistoryCount < 3
  ) {
    return {
      level: 'insufficient',
      deviationPercent: null,
      currentPrice,
      medianPrice,
      labelKey: 'product.verdict.priceLevels.insufficient',
      color: 'grey',
      icon: mdiTagOutline,
    }
  }

  const deviationPercent = ((currentPrice - medianPrice) / medianPrice) * 100

  let level: 'good' | 'fair' | 'poor'
  let color: string
  if (deviationPercent <= -5) {
    level = 'good'
    color = 'success'
  } else if (deviationPercent >= 5) {
    level = 'poor'
    color = 'error'
  } else {
    level = 'fair'
    color = 'warning'
  }

  return {
    level,
    deviationPercent: Math.round(deviationPercent),
    currentPrice,
    medianPrice,
    labelKey: `product.verdict.priceLevels.${level}`,
    color,
    icon: mdiTagOutline,
  }
}

export const getReliabilityLevel = (score: number): VerdictLevel => {
  if (score >= 17) return 'excellent'
  if (score >= 14) return 'good'
  if (score >= 11) return 'fair'
  if (score >= 8) return 'poor'
  return 'insufficient'
}

/** Ratio between the 0-20 display scale and the 0-5 relative score scale. */
const RELATIVE_TO_TWENTY = 4

/**
 * Data quality of the product compared with its category, on a 0-20 scale.
 *
 * DATA_QUALITY.value is the raw number of filled criteria, which depends on
 * the category: only its relative value can be compared with a fixed scale.
 */
export const getDataQualityOn20 = (product: ProductDto): number | null => {
  const relative = product.scores?.scores?.['DATA_QUALITY']?.relativ?.value
  if (typeof relative !== 'number' || !Number.isFinite(relative)) {
    return null
  }
  return relative * RELATIVE_TO_TWENTY
}

/** Whether the product has less filled data than the average of its category. */
export const isDataQualityBelowCategoryAverage = (
  product: ProductDto
): boolean => {
  const relative = product.scores?.scores?.['DATA_QUALITY']?.relativ
  if (
    typeof relative?.value !== 'number' ||
    typeof relative?.avg !== 'number'
  ) {
    return false
  }
  return relative.value < relative.avg
}

export const getReliabilityVerdict = (
  product: ProductDto
): VerdictDimension => {
  const dqScore = getDataQualityOn20(product)

  if (dqScore === null) {
    return {
      level: 'insufficient',
      score: null,
      scoreOutOf: 20,
      labelKey: 'product.verdict.reliabilityLevels.insufficient',
      color: 'grey',
      icon: mdiShieldCheckOutline,
    }
  }

  const level = getReliabilityLevel(dqScore)
  let color: string
  if (level === 'excellent' || level === 'good') {
    color = 'success'
  } else if (level === 'fair' || level === 'poor') {
    color = 'warning'
  } else {
    color = 'error'
  }

  return {
    level,
    score: dqScore,
    scoreOutOf: 20,
    labelKey: `product.verdict.reliabilityLevels.${level}`,
    color,
    icon: mdiShieldCheckOutline,
  }
}
