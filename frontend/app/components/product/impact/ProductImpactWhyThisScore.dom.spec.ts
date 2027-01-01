import { describe, it, expect } from 'vitest'
import { mount } from '@vue/test-utils'
import { createI18n } from 'vue-i18n'
import ProductImpactWhyThisScore from './ProductImpactWhyThisScore.vue'
import ProductImpactWhyV3 from './ProductImpactWhyV3.vue'
import enUS from '~~/i18n/locales/en-US.json'
import frFR from '~~/i18n/locales/fr-FR.json'
import type { ProductImpactScoreStatusDto } from '~~/shared/api-client'
import type { ScoreView } from './impact-types'
import { resolveFrozenCriterion } from '~/utils/_impact-score-v3'

const mountBlock = (
  props: Record<string, unknown>,
  language: 'en' | 'fr' = 'en'
) => {
  // The app ships fr-FR only: each case feeds its own labels to that locale.
  const i18n = createI18n<object, string>({
    legacy: false,
    locale: 'fr-FR',
    messages: { 'fr-FR': language === 'en' ? enUS : frFR },
  })
  return mount(ProductImpactWhyThisScore, {
    props: {
      itemsLabel: 'televisions',
      methodologyHref: '/tv/ecoscore',
      ...props,
    },
    global: {
      plugins: [i18n],
      stubs: { NuxtLink: { template: '<a><slot /></a>' } },
    },
  })
}

const scores: ScoreView[] = [
  {
    id: 'POWER',
    label: 'Power use',
    relativeValue: 5,
    coefficient: 2,
    attributeValue: '41',
    attributeSuffix: 'W',
    absolute: { avg: 78 },
  },
  { id: 'WARRANTY', label: 'Warranty', relativeValue: 4, coefficient: 1 },
  { id: 'PARTS', label: 'Spare parts', relativeValue: 0.5, coefficient: 1 },
  {
    id: 'REPAIR',
    label: 'Repairability',
    relativeValue: null,
    notFilled: true,
  },
]

const rated = (
  level: string,
  extra: Partial<ProductImpactScoreStatusDto> = {}
): ProductImpactScoreStatusDto => ({
  status: 'RATED',
  level: level as ProductImpactScoreStatusDto['level'],
  ratedCount: 412,
  betterThanPercent: 97,
  realCriteriaCount: 3,
  totalCriteriaCount: 4,
  methodologyVersion: 2,
  scoredAt: Date.UTC(2026, 10, 8, 12),
  ...extra,
})

describe('ProductImpactWhyThisScore', () => {
  it('top variant: score, position, strengths with category average, caveat', () => {
    const text = mountBlock({
      status: rated('excellent'),
      scores,
      score: 14.2,
    }).text()
    expect(text).toContain('Why this score?')
    expect(text).toContain('14,2/20')
    expect(text).toContain(
      'above 97% of the products rated by Nudger in the televisions category'
    )
    expect(text).toContain('Power use (41 W, versus 78 W on average')
    expect(text).toContain('Spare parts')
    expect(text).toContain('Repairability')
    expect(text).toContain('3 of 4 criteria')
    expect(text).toContain('A high score does not mean no impact')
  })

  it('middle variant: no caveat, favourable and limiting points', () => {
    const text = mountBlock({
      status: rated('good'),
      scores,
      score: 11,
    }).text()
    expect(text).toContain('Favourable points')
    expect(text).toContain('Points that limit the score')
    expect(text).not.toContain('does not mean no impact')
  })

  it('bottom variant: leads with what weighs on the score', () => {
    const wrapper = mountBlock({
      status: rated('poor', { betterThanPercent: 8 }),
      scores,
      score: 4,
    })
    const items = wrapper.findAll('li').map(li => li.text())
    expect(wrapper.text()).toContain('ahead of 8%')
    expect(items[0]).toContain('What weighs most on the score')
    expect(wrapper.text()).toContain('does not measure its real impact')
  })

  it('Non noté: reason, missing data, no number, no level', () => {
    const wrapper = mountBlock({
      status: {
        status: 'NOT_RATED',
        notRatedReason: 'LOW_COVERAGE',
        realCriteriaCount: 1,
        totalCriteriaCount: 4,
      },
      scores,
      score: null,
    })
    const text = wrapper.text()
    expect(text).toContain('Not rated')
    expect(text).toContain('1 of 4 criteria are provided')
    expect(text).toContain('Missing data: Repairability')
    expect(text).toContain('not rated lower')
    expect(text).not.toMatch(/\/20/)
  })

  it('omits the headline when the score is missing, with no placeholder', () => {
    const text = mountBlock({
      status: rated('good'),
      scores,
      score: null,
    }).text()
    expect(text).not.toContain('/20')
    expect(text).not.toContain('undefined')
  })

  it('single rated product: no percentage', () => {
    const text = mountBlock({
      status: rated('good', { ratedCount: 1, betterThanPercent: 100 }),
      scores,
      score: 12,
    }).text()
    expect(text).toContain('only rated product')
    expect(text).not.toContain('100%')
  })

  it('says nothing of the other products without a rank', () => {
    const text = mountBlock({
      status: rated('good', {
        position: null,
        ratedCount: null,
        betterThanPercent: null,
      }),
      scores,
      score: 12,
    }).text()
    expect(text).not.toMatch(/only rated product|ranks|\/20/)
    expect(text).toContain('3 of 4 criteria')
  })

  it('renders in French', () => {
    const text = mountBlock(
      {
        status: rated('excellent'),
        scores,
        score: 14.2,
        itemsLabel: 'téléviseurs',
      },
      'fr'
    ).text()
    expect(text).toContain('Pourquoi cette note ?')
    expect(text).toContain('mieux classé que 97 %')
    expect(text).toContain('Critères non renseignés : Repairability')
  })

  it('renders nothing without a V2 status', () => {
    expect(mountBlock({ status: null, scores }).find('section').exists()).toBe(
      false
    )
  })

  it('keeps forbidden claims out of the block texts', () => {
    const forbidden =
      /écologique|ecological|\bvert\b|\bgreen\b|responsable|sobre|planète|planet/i
    for (const messages of [enUS, frFR]) {
      const why = (
        messages as { components: { impactScore: { why: unknown } } }
      ).components.impactScore.why
      expect(JSON.stringify(why)).not.toMatch(forbidden)
    }
  })
})

// Invented weights, scales, reasons and sources.
describe('ProductImpactWhyV3 (GOU-5826)', () => {
  const config = {
    methodologyVersion: 3,
    scaleRevision: 'rev-1',
    criteria: [
      {
        criterion: 'WARRANTY',
        scaleType: 'bounds' as const,
        worstValue: 0,
        bestValue: 5,
        reason: 'Raison inventée.',
        sources: [{ title: 'Source inventée', url: 'https://example.org/a' }],
      },
      {
        criterion: 'POWER',
        scaleType: 'bounds' as const,
        worstValue: 200,
        bestValue: 60,
        reason: 'Autre raison inventée.',
        sources: [],
      },
    ],
  }
  const status: ProductImpactScoreStatusDto = {
    ...rated('good', {
      methodologyVersion: 3,
      currentMethodologyVersion: 3,
      scaleRevision: 'rev-1',
      betterThanPercent: 71,
      possibleMin: 11.2,
      possibleMax: 14.2,
      realCriteriaCount: 1,
      totalCriteriaCount: 2,
    }),
    criteria: [
      { criterion: 'PARTS', status: 'notApplicable' },
      {
        criterion: 'POWER',
        status: 'unknown',
        relativeValue: 1,
        points: 0.7,
        maxPoints: 3.4,
      },
      {
        criterion: 'WARRANTY',
        status: 'known',
        value: 2,
        relativeValue: 2,
        points: 6.64,
        maxPoints: 16.6,
      },
    ],
  }
  const LABELS = {
    WARRANTY: ['Garantie', 'an(s)'],
    POWER: ['Consommation', 'kWh'],
    PARTS: ['Pièces détachées', null],
  } as const

  const mountV3 = (shown: ProductImpactScoreStatusDto = status) =>
    mount(ProductImpactWhyV3, {
      props: {
        status: shown,
        scores: Object.entries(LABELS).map(([id, [label, unit]]) => ({
          id,
          label,
          relativeValue: null,
          frozen: resolveFrozenCriterion(shown, config, id, unit),
        })),
        score: 12.8,
        itemsLabel: 'téléviseurs',
        methodologyHref: '/tv/ecoscore',
        gtin: '123',
      },
      global: {
        plugins: [
          createI18n<object, string>({
            legacy: false,
            locale: 'fr-FR',
            messages: { 'fr-FR': frFR },
          }),
        ],
        stubs: { NuxtLink: { template: '<a><slot /></a>' } },
      },
    })
  const textOf = (wrapper: { text: () => string }) =>
    wrapper.text().replace(/\s+/g, ' ')

  it('gives the points, the scale and the reason of each criterion', () => {
    const wrapper = mountV3()
    expect(textOf(wrapper)).toContain(
      '1 critère connu sur 2 · note possible entre 11 et 15'
    )
    const [warranty, power, parts] = wrapper
      .findAll('[data-test="why-criterion"]')
      .map(textOf)
    expect(warranty).toMatch(/^Garantie ?2 ans/)
    expect(warranty).toContain('6,64 points sur 16,6')
    expect(warranty).toContain('9,96 points perdus sur ce critère')
    expect(warranty).toContain('0 an vaut 0/20, 5 ans ou plus valent 20/20.')
    expect(warranty).toContain('Raison inventée.Source : Source inventée')
    expect(power).toContain(
      'Inconnu : nous comptons 0,7 point sur 3,4, une valeur basse de la catégorie'
    )
    expect(power).toContain('Choix de Nudger')
    expect(parts).toContain(
      'Sans objet pour ce produit : ce critère ne compte pas'
    )
    expect(textOf(wrapper)).toContain('arrondis au centième')
    expect(textOf(wrapper)).not.toMatch(/réparti|moins bon|undefined/)
    // A file: a plain link, which the router leaves to the browser.
    const link = wrapper.get('[data-test="why-calculation"]')
    expect(link.attributes()).toMatchObject({
      href: '/api/products/123/impact-score-calculation',
      download: '',
    })
  })

  it('keeps the rank and the count when the score has no detail', () => {
    const text = textOf(mountV3({ ...status, criteria: undefined }))
    expect(text).toContain('mieux classé que 71 %')
    expect(text).toContain('1 critère connu sur 2')
    expect(text).toContain('Méthode version 3 · calculée le 8 nov. 2026')
    expect(text).not.toMatch(/Refaire le calcul|échelle|réparti|arrondis/)
  })

  it('says nothing of the other products without a position', () => {
    const text = textOf(
      mountV3({
        ...status,
        position: null,
        ratedCount: null,
        betterThanPercent: null,
      })
    )
    expect(text).not.toMatch(/seul produit|classé|0 sur 0/i)
    expect(text).toContain('note possible entre 11 et 15')
  })
})
