import { useI18n } from 'vue-i18n'
import type { ProductDto } from '~~/shared/api-client'

type ProductTrend = NonNullable<ProductDto['offers']>['newTrend']

/**
 * The trend of the shown offer, or `undefined` when front-api compared the price
 * with another merchant's (GOU-3044). A best price of 1,000 EUR at fnac.com
 * would otherwise read "drop of 50 EUR" while the best price rose from 399 EUR
 * because darty left. A trend without `lastPriceDatasourceName` is hidden too:
 * its merchant is unknown. So is the one of an offer under another barcode, even
 * at the same merchant: the trend follows the offers of the page (GOU-5504).
 */
export const resolveShownTrend = (
  trend: ProductTrend,
  shownOffer:
    | { datasourceName?: string | null; twinGtin?: string | null }
    | null
    | undefined
): ProductTrend => {
  const shownMerchant = shownOffer?.twinGtin ? null : shownOffer?.datasourceName
  if (!trend?.lastPriceDatasourceName || !shownMerchant) {
    return undefined
  }
  return trend.lastPriceDatasourceName === shownMerchant ? trend : undefined
}

export const useProductPriceTrend = () => {
  const { t, n } = useI18n()

  /** Expects a trend filtered by {@link resolveShownTrend}. */
  const resolvePriceTrendLabel = (trend: ProductTrend, currency: string) => {
    const merchant = trend?.lastPriceDatasourceName
    if (!trend?.trend || !merchant) {
      return null
    }

    if (trend.trend === 'PRICE_DECREASE') {
      return t('product.price.trend.decrease', {
        amount: n(Math.abs(trend.variation ?? 0), {
          style: 'currency',
          currency,
          maximumFractionDigits: 2,
        }),
        merchant,
      })
    }

    if (trend.trend === 'PRICE_INCREASE') {
      return t('product.price.trend.increase', {
        amount: n(Math.abs(trend.variation ?? 0), {
          style: 'currency',
          currency,
          maximumFractionDigits: 2,
        }),
        merchant,
      })
    }

    return t('product.price.trend.stable', { merchant })
  }

  const resolvePriceTrendTone = (trend: ProductTrend) => {
    if (trend?.trend === 'PRICE_DECREASE') {
      return 'decrease'
    }

    if (trend?.trend === 'PRICE_INCREASE') {
      return 'increase'
    }

    return 'stable'
  }

  const resolveTrendIcon = (tone: 'decrease' | 'increase' | 'stable') => {
    switch (tone) {
      case 'decrease':
        return 'mdi-trending-down'
      case 'increase':
        return 'mdi-trending-up'
      default:
        return 'mdi-trending-neutral'
    }
  }

  const formatTrendPeriod = (period?: number | null) => {
    if (!period || period <= 0) {
      return null
    }

    const minutes = Math.max(1, Math.round(period / 60000))
    const hours = Math.round(period / 3600000)
    const days = Math.round(period / 86400000)

    if (days >= 1) {
      return t('product.hero.trendPeriodDays', { count: days })
    }

    if (hours >= 1) {
      return t('product.hero.trendPeriodHours', { count: hours })
    }

    return t('product.hero.trendPeriodMinutes', { count: minutes })
  }

  /** Expects a trend filtered by {@link resolveShownTrend}. */
  const formatTrendTooltip = (trend: ProductTrend, currency: string) => {
    const merchant = trend?.lastPriceDatasourceName
    if (!trend || !merchant) {
      return null
    }

    const deviation =
      typeof trend.variation === 'number'
        ? n(Math.abs(trend.variation), {
            style: 'currency',
            currency,
            maximumFractionDigits: 2,
          })
        : null
    const periodLabel = formatTrendPeriod(trend.period)

    if (!deviation || !periodLabel) {
      return null
    }

    return t('product.hero.trendTooltip', {
      deviation,
      period: periodLabel,
      merchant,
    })
  }

  return {
    resolveShownTrend,
    resolvePriceTrendLabel,
    resolvePriceTrendTone,
    resolveTrendIcon,
    formatTrendTooltip,
  }
}
