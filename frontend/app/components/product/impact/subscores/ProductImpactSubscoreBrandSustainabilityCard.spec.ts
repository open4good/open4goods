import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it } from 'vitest'
import { defineComponent, h, provide, ref } from 'vue'
import ProductImpactSubscoreBrandSustainabilityCard from './ProductImpactSubscoreBrandSustainabilityCard.vue'
import { impactMethodologyHrefKey, type ScoreView } from '../impact-types'
import type { ProductImpactScoreBrandCriterionDto } from '~~/shared/api-client'

// Brand part of the ImpactScore on the product page (GOU-4409, study GOU-3874 § 7),
// rendered with the fr-FR messages of the app.
const VALUED: ProductImpactScoreBrandCriterionDto = {
  criterion: 'BRAND_RELIABILITY',
  status: 'VALUED',
  value: 162,
  valueOn20: 16.2,
  family: 'tv-led',
  edition: '2026',
  publishedAt: '2026-10-08',
  url: 'https://www.darty.com/barometre-sav/televiseur',
  weight: 0.05,
  effectiveWeight: 0.0483,
}

const NO_VALUE: ProductImpactScoreBrandCriterionDto = {
  criterion: 'BRAND_RELIABILITY',
  status: 'NO_VALUE',
  value: null,
  valueOn20: null,
  family: null,
  edition: null,
  publishedAt: null,
  url: null,
  weight: 0.05,
  effectiveWeight: null,
}

const score = (overrides: Partial<ScoreView>): ScoreView => ({
  id: 'BRAND_RELIABILITY',
  label: 'Fiabilité de la marque',
  relativeValue: 16.2,
  on20: 16.2,
  ...overrides,
})

// The ImpactScore card provides the category methodology page to the criteria.
const mountCard = (scoreView: ScoreView) =>
  mountSuspended(
    defineComponent({
      setup() {
        provide(impactMethodologyHrefKey, ref('/televiseurs/ecoscore'))
        return () =>
          h(ProductImpactSubscoreBrandSustainabilityCard, {
            score: scoreView,
            productName: 'Samsung QE55',
            productBrand: 'SAMSUNG',
            productModel: 'QE55',
            productImage: '/cover.png',
            verticalTitle: 'téléviseurs',
          })
      },
    })
  )

describe('ProductImpactSubscoreBrandSustainabilityCard', () => {
  it('shows the brand value, its family, edition, source and effective weight', async () => {
    const wrapper = await mountCard(score({ brandCriterion: VALUED }))

    const card = wrapper.get('[data-test="brand-criterion-card"]')
    expect(card.get('[data-test="brand-criterion-notice"]').text()).toBe(
      'Donnée de marque, pas du produit.'
    )
    expect(card.get('[data-test="brand-criterion-value"]').text()).toBe(
      '162/200'
    )
    expect(card.get('[data-test="brand-criterion-family"]').text()).toBe(
      'TV LED'
    )
    const edition = card.get('[data-test="brand-criterion-edition"]')
    expect(edition.text()).toBe('2026 · publiée le 8 octobre 2026')
    expect(edition.get('time').attributes('datetime')).toBe('2026-10-08')
    expect(
      card
        .get('[data-test="brand-criterion-effective-weight"]')
        .text()
        .replace(/\s/g, ' ')
    ).toBe('4,8 %')
    expect(card.text()).toContain('16,2')

    const source = card.get('[data-test="brand-criterion-source"]')
    expect(source.attributes('href')).toBe(
      'https://www.darty.com/barometre-sav/televiseur'
    )
    expect(source.attributes('rel')).toContain('noopener')
    expect(
      card.get('[data-test="brand-criterion-method"]').attributes('href')
    ).toBe('/televiseurs/ecoscore#category-impact-brand-part')
  })

  // GOU-4675: on20 is rounded by the api (15); the card, like its table row, shows
  // the value on 20 of the brand criterion (Hisense 100E7Q Pro on beta, 20/12/2026).
  it('shows the value on 20 of the brand criterion, not the rounded on20', async () => {
    const wrapper = await mountCard(
      score({
        relativeValue: 15,
        on20: 15,
        brandCriterion: { ...VALUED, value: 146, valueOn20: 14.6 },
      })
    )

    expect(wrapper.get('.impact-subscore-header__score-value').text()).toBe(
      '14,6'
    )
  })

  it('says the weight is carried over when the brand has no value', async () => {
    const wrapper = await mountCard(
      score({
        relativeValue: null,
        on20: null,
        notFilled: true,
        brandCriterion: NO_VALUE,
      })
    )

    const card = wrapper.get('[data-test="brand-criterion-card"]')
    expect(card.get('[data-test="brand-criterion-notice"]').text()).toBe(
      'Pas de donnée de marque, poids reporté sur les critères du produit.'
    )
    for (const field of ['value', 'family', 'edition', 'effective-weight']) {
      expect(card.find(`[data-test="brand-criterion-${field}"]`).exists()).toBe(
        false
      )
    }
    expect(card.find('[data-test="brand-criterion-source"]').exists()).toBe(
      false
    )
    expect(card.find('.impact-subscore-header__score').exists()).toBe(false)
    expect(card.find('[data-test="brand-criterion-method"]').exists()).toBe(
      true
    )
  })

  it('renders no brand part when the criterion is inactive for the vertical', async () => {
    // V1 matrix or flag off: front-api sends no brandCriteria.
    const wrapper = await mountCard(
      score({ id: 'BRAND_SUSTAINABILITY', label: 'Durabilité de la marque' })
    )

    expect(wrapper.find('[data-test="brand-criterion-card"]').exists()).toBe(
      false
    )
    expect(wrapper.text()).not.toContain('Donnée de marque')
    expect(wrapper.text()).not.toContain('Pas de donnée de marque')
    expect(wrapper.find('.impact-subscore').exists()).toBe(true)
  })
})
