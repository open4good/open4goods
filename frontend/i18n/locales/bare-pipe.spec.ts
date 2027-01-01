import { createI18n } from 'vue-i18n'
import { describe, expect, it } from 'vitest'

import enUS from './en-US.json'
import frFR from './fr-FR.json'

// vue-i18n reads a bare "|" as its plural separator. Only the messages listed
// here are real plurals (called with a count); any other message must write
// the separator as a literal: {'|'}.
const PLURAL_KEYS = new Set([
  'brands.barometer.edition',
  'brands.page.productsLink',
  'brands.page.rankValue',
  'brands.recalls.total',
  'category.ecoscorePage.method.products.ratedCompared',
  'common.count.months',
  'common.count.years',
  'compare.errors.incomplete',
  'compare.header.criteriaShort',
  'components.impactScore.v2.criteria',
  'components.impactScore.v3.known',
  'components.impactScore.v3.notRated',
  'components.impactScore.v3.why.lost',
  'components.impactScore.v3.why.points',
  'components.impactScore.v3.why.unknown',
  'metriks.excludedVisits',
  'metriks.revenue.merchants.withoutSale',
  'metriks.revenue.networks.totalExcluding',
  'metriks.revenue.origins.withoutSale',
  'metriks.searchConsole.delta.position',
  'metriks.searchConsole.lag',
  'product.docs.pageCount',
  'product.hero.buyBox.compareOffers',
  'product.hero.offersCountLabel',
  'product.hero.trendPeriodDays',
  'product.hero.trendPeriodHours',
  'product.hero.trendPeriodMinutes',
  'product.price.competition.cta',
  'product.price.shipping.delay',
  'product.vigilance.teaser.alertCount',
  'releases.sections.features.count',
  'releases.sections.features.label',
  'releases.sections.fixes.count',
  'releases.sections.fixes.label',
  'siteIdentity.menu.account.privacy.compare.count',
  'topRatedInset.lead',
])

const collectBarePipes = (node: unknown, path = ''): string[] => {
  if (typeof node === 'string') {
    return node.replace(/\{'\|'\}/g, '').includes('|') ? [path] : []
  }
  if (node && typeof node === 'object') {
    return Object.entries(node).flatMap(([key, value]) =>
      collectBarePipes(value, path ? `${path}.${key}` : key),
    )
  }
  return []
}

describe('i18n bare pipe', () => {
  it.each([
    ['fr-FR', frFR],
    ['en-US', enUS],
  ])('only allows a bare "|" in plural messages in %s', (_locale, messages) => {
    const offenders = collectBarePipes(messages).filter(
      (key) => !PLURAL_KEYS.has(key),
    )

    expect(offenders).toEqual([])
  })

  it.each([
    ['fr-FR', 'product.meta.serp.title.withImpact.compact', { productName: 'X', score: '15' }, 'X : meilleur prix | ImpactScore 15/20'],
    ['fr-FR', 'dataviz.page.metaTitle', { category: 'TV', siteName: 'Nudger' }, 'Statistiques et données - TV | Nudger'],
    ['fr-FR', 'metriks.seo.title', {}, 'Metriks - Tableau de bord | Nudger'],
  ])('renders the whole title for %s %s', (_locale, key, params, expected) => {
    const i18n = createI18n({
      legacy: false,
      locale: 'fr-FR',
      messages: { 'fr-FR': frFR, 'en-US': enUS },
    })

    expect(String(i18n.global.t(key, params))).toBe(expected)
  })
})
