import { mount } from '@vue/test-utils'
import { defineComponent, h } from 'vue'
import { createI18n } from 'vue-i18n'
import { describe, expect, it } from 'vitest'
import type { ProductPriceTrendDto } from '~~/shared/api-client'
import { resolveShownTrend, useProductPriceTrend } from './useProductPriceTrend'

const withTrendHelpers = () => {
  let helpers!: ReturnType<typeof useProductPriceTrend>
  const i18n = createI18n<object, string>({
    legacy: false,
    locale: 'fr-FR',
    messages: {
      'fr-FR': {
        product: {
          price: {
            trend: {
              decrease: 'Baisse de {amount} chez {merchant}',
              increase: 'Hausse de {amount} chez {merchant}',
              stable: 'Prix stable chez {merchant}',
            },
          },
          hero: {
            trendPeriodDays: '{count} jours',
            trendTooltip: 'Écart de {deviation} sur {period} chez {merchant}',
          },
        },
      },
    },
  })
  mount(
    defineComponent({
      setup() {
        helpers = useProductPriceTrend()
        return () => h('div')
      },
    }),
    { global: { plugins: [i18n] } }
  )
  return helpers
}

const fnacDrop: ProductPriceTrendDto = {
  trend: 'PRICE_DECREASE',
  variation: -50,
  period: 86400000 * 3,
  lastPriceDatasourceName: 'fnac.com',
}

describe('resolveShownTrend', () => {
  it('keeps the trend of the shown merchant', () => {
    expect(resolveShownTrend(fnacDrop, { datasourceName: 'fnac.com' })).toBe(
      fnacDrop
    )
  })

  it('hides a trend compared with another merchant', () => {
    expect(
      resolveShownTrend(fnacDrop, { datasourceName: 'darty.com' })
    ).toBeUndefined()
  })

  it('hides a trend whose merchant is unknown', () => {
    const { lastPriceDatasourceName: _, ...withoutMerchant } = fnacDrop
    expect(
      resolveShownTrend(withoutMerchant, { datasourceName: 'fnac.com' })
    ).toBeUndefined()
    expect(resolveShownTrend(fnacDrop, undefined)).toBeUndefined()
  })

  it('hides the trend of the page when the offer is under another barcode, even at the same merchant (GOU-5504)', () => {
    expect(
      resolveShownTrend(fnacDrop, {
        datasourceName: 'fnac.com',
        twinGtin: '4000000000002',
      })
    ).toBeUndefined()
  })
})

describe('useProductPriceTrend', () => {
  it('names the merchant in the label and the tooltip', () => {
    const { resolvePriceTrendLabel, formatTrendTooltip } = withTrendHelpers()

    expect(resolvePriceTrendLabel(fnacDrop, 'EUR')).toMatch(
      /^Baisse de 50.*€ chez fnac\.com$/
    )
    expect(formatTrendTooltip(fnacDrop, 'EUR')).toMatch(
      /^Écart de 50.*€ sur 3 jours chez fnac\.com$/
    )
  })

  it('has no label without the merchant', () => {
    const { resolvePriceTrendLabel, formatTrendTooltip } = withTrendHelpers()
    const withoutMerchant = { ...fnacDrop, lastPriceDatasourceName: null }

    expect(resolvePriceTrendLabel(withoutMerchant, 'EUR')).toBeNull()
    expect(formatTrendTooltip(withoutMerchant, 'EUR')).toBeNull()
  })
})
