import { mdiTagOutline, mdiShieldCheckOutline } from '@mdi/js'
import type {
  ProductDto,
  ProductPriceHistoryEntryDto,
} from '~~/shared/api-client'

/**
 * `unranked` is only used by the Impact Score V2: the product is rated, but the
 * front-api sends no position level.
 */
export type VerdictLevel =
  'excellent' | 'good' | 'fair' | 'poor' | 'insufficient' | 'unranked'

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
  const upper = prices[mid]
  const lower = prices[mid - 1]
  if (upper === undefined) return null
  if (prices.length % 2 !== 0 || lower === undefined) {
    return upper
  }
  return (lower + upper) / 2
}

/** Fewest price records for a usual price, as `ProductViewMapper.MIN_HISTORY_POINTS`. */
const MIN_HISTORY_POINTS = 3

const finitePrices = (
  entries: ProductPriceHistoryEntryDto[] | null | undefined
): ProductPriceHistoryEntryDto[] =>
  (entries ?? []).filter(
    entry => typeof entry?.price === 'number' && Number.isFinite(entry.price)
  )

/**
 * The usual price read in the best price history, when the merchant history
 * lacks 3 records of the shown merchant: the median of the shown offer's
 * merchant, when it has at least {@link MIN_HISTORY_POINTS} records, capped
 * by the median of all records. Without those records, none (GOU-3205); with
 * `merchantOnly` off, the median of all records.
 *
 * Same rule as `ProductViewMapper.bestPriceUsualPrice` (mcp-server), which
 * explains it: a marketplace seller's placeholder price on a day without the
 * cheap merchant pulls the median of all records up, and the cap keeps an
 * always expensive merchant flagged high.
 */
const bestPriceUsualPrice = (
  entries: ProductPriceHistoryEntryDto[],
  merchant: string | null | undefined,
  merchantOnly: boolean
): number | null => {
  const all =
    entries.length >= MIN_HISTORY_POINTS ? calculateMedianPrice(entries) : null
  const fallback = merchantOnly ? null : all
  if (all === null || !merchant) {
    return fallback
  }
  const own = entries.filter(entry => entry.datasourceName === merchant)
  if (own.length < MIN_HISTORY_POINTS) {
    return fallback
  }
  const ownMedian = calculateMedianPrice(own)
  return ownMedian !== null && ownMedian <= all ? ownMedian : all
}

/**
 * The usual price of the shown offer's merchant (GOU-3215): the median of its
 * own records in the merchant history (`newMerchantHistory`), when it has at
 * least {@link MIN_HISTORY_POINTS} there, whether it holds the best price or
 * not. Not capped: the merchant history mixes every merchant's prices.
 * Otherwise the rule on the best price history (`newHistory`), while the
 * merchant history is still short and for a product without vertical.
 *
 * Same rule as `ProductViewMapper.usualPrice` (mcp-server), which explains
 * it; both are tested on `_usual-price-cases.json`. Change both together.
 *
 * @param merchantOnly `runtimeConfig.public.usualPriceMerchantOnly`, for the
 * best price history rule
 */
export const calculateUsualPrice = (
  entries: ProductPriceHistoryEntryDto[] | undefined,
  merchant: string | null | undefined,
  merchantOnly = true,
  merchantEntries?: ProductPriceHistoryEntryDto[] | null
): number | null => {
  if (merchant) {
    const own = finitePrices(merchantEntries).filter(
      entry => entry.datasourceName === merchant
    )
    if (own.length >= MIN_HISTORY_POINTS) {
      return calculateMedianPrice(own)
    }
  }
  return bestPriceUsualPrice(finitePrices(entries), merchant, merchantOnly)
}

/**
 * @param merchantOnly `runtimeConfig.public.usualPriceMerchantOnly`: no verdict
 * without a usual price of the shown merchant (GOU-3205)
 * @returns no verdict either when an offer that the page puts forward comes from another barcode, the headline one
 * (second-hand first) or the best new one: the price history is the one of the page, and the page shows a better price
 * (GOU-5504)
 */
export const getPriceVerdict = (
  product: ProductDto,
  merchantOnly = true
): PriceVerdict => {
  const bestOffer =
    product.offers?.bestNewOffer?.price != null
      ? product.offers.bestNewOffer
      : product.offers?.bestPrice
  const shownOffer =
    bestOffer?.twinGtin || product.offers?.headlineOffer?.twinGtin
      ? undefined
      : bestOffer
  const currentPrice = shownOffer?.price ?? null
  const historyEntries = product.offers?.newHistory?.entries
  const usualPrice = calculateUsualPrice(
    historyEntries,
    shownOffer?.datasourceName,
    merchantOnly,
    product.offers?.newMerchantHistory
  )
  // front-api's average is the mean of all records: never a usual price of
  // the merchant, and only read with 3 records.
  const average =
    finitePrices(historyEntries).length >= MIN_HISTORY_POINTS
      ? (product.offers?.newHistory?.average ?? null)
      : null
  const medianPrice = merchantOnly ? usualPrice : (usualPrice ?? average)

  if (currentPrice === null || medianPrice === null || medianPrice === 0) {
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

/** Average data quality of the category, on the same scale as `getDataQualityOn20`. */
export const getDataQualityAverageOn20 = (
  product: ProductDto
): number | null => {
  const average = product.scores?.scores?.['DATA_QUALITY']?.relativ?.avg
  if (typeof average !== 'number' || !Number.isFinite(average)) {
    return null
  }
  return average * RELATIVE_TO_TWENTY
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
