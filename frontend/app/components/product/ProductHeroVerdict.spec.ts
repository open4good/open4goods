import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it, vi } from 'vitest'
import { computed, defineComponent, h, ref } from 'vue'
import { createI18n } from 'vue-i18n'
import type { ProductDto } from '~~/shared/api-client'
import ProductHeroVerdict from './ProductHeroVerdict.vue'

const verdictState = {
  impact: ref<{ level: string } | null>(null),
  price: ref<{
    level: string
    deviationPercent: number | null
    medianPrice: number | null
  } | null>(null),
}

vi.mock('~/composables/useProductVerdict', () => ({
  useProductVerdict: () => ({
    impactVerdict: computed(() => verdictState.impact.value),
    priceVerdict: computed(() => verdictState.price.value),
    reliabilityVerdict: computed(() => null),
    hasVerdict: computed(() => true),
  }),
}))

const i18n = createI18n({
  legacy: false,
  locale: 'fr-FR',
  messages: {
    'fr-FR': {
      components: {
        impactScore: {
          v2: {
            productsFallback: 'produits',
            positionLevels: { fair: 'En dessous de la médiane' },
          },
        },
      },
      product: {
        hero: {
          energyClassAria: 'Classe énergie {label}',
          verdict: {
            title: 'Verdict Nudger',
            sentence: '{price}, {impact}.',
            sentenceImpactOnly: '{impact}.',
            impactLabel: 'Impact Score',
            energyLabel: 'Classe énergie',
            priceLabel: 'Prix',
            betterThan: 'mieux que {percent} % des {items}',
            notRatedBadge: 'Non noté',
            notRatedDetail: 'pas encore noté dans sa catégorie',
            energyPerYear: '{value} kWh/an',
            vsUsual: 'vs prix habituel {price}',
            methodLink: 'Comment Nudger arrive à ce verdict',
            price: { fair: 'Prix dans la moyenne', good: 'Bon prix' },
            impact: {
              unrated: "pas encore d'Impact Score",
              v2: { fair: 'impact sous la médiane' },
            },
            impactLead: {
              unrated: "Pas encore d'Impact Score",
              v2: { fair: 'Impact sous la médiane' },
            },
          },
        },
      },
    },
  },
})

const stubs = {
  ImpactScore: defineComponent({
    name: 'ImpactScoreStub',
    props: { score: { type: Number, default: null } },
    setup(props) {
      return () => h('span', { class: 'score-stub' }, String(props.score))
    },
  }),
}

const v2Fridge = {
  scores: {
    scores: { ECOSCORE: { value: 8.6 } },
    impactScore: {
      status: 'RATED',
      currentMethodologyVersion: 2,
      level: 'fair',
      betterThanPercent: 48,
      ratedCount: 2367,
    },
  },
  attributes: {
    indexedAttributes: {
      CLASSE_ENERGY: { value: 'E' },
      ENERGY_CONSUMPTION_ANNUAL: { numericValue: 234 },
    },
  },
  offers: { bestPrice: { price: 1280.53, currency: 'EUR' } },
} as unknown as ProductDto

const mountVerdict = (product: ProductDto, impactScore: number | null) =>
  mountSuspended(ProductHeroVerdict, {
    props: { product, impactScore, verticalPluralName: 'réfrigérateurs' },
    global: { plugins: [i18n], stubs },
  })

describe('ProductHeroVerdict', () => {
  it('sums up price and impact in one sentence, then shows each fact once', async () => {
    verdictState.impact.value = { level: 'fair' }
    verdictState.price.value = {
      level: 'fair',
      deviationPercent: 1,
      medianPrice: 1273.97,
    }

    const wrapper = await mountVerdict(v2Fridge, 8.6)

    expect(wrapper.get('.product-hero-verdict__sentence').text()).toBe(
      'Prix dans la moyenne, impact sous la médiane.'
    )
    expect(wrapper.findAll('.score-stub')).toHaveLength(1)
    expect(wrapper.text()).toContain('mieux que 48 % des réfrigérateurs')
    expect(wrapper.get('.energy-class-arrow').text()).toBe('E')
    expect(wrapper.text()).toContain('234 kWh/an')
    expect(wrapper.text()).toContain('+1 %')
    await wrapper.unmount()
  })

  it('speaks of the impact alone when the price has no usual reference', async () => {
    verdictState.impact.value = { level: 'fair' }
    verdictState.price.value = {
      level: 'insufficient',
      deviationPercent: null,
      medianPrice: null,
    }

    const wrapper = await mountVerdict(v2Fridge, 8.6)

    expect(wrapper.get('.product-hero-verdict__sentence').text()).toBe(
      'Impact sous la médiane.'
    )
    expect(wrapper.text()).not.toContain('%,')
    await wrapper.unmount()
  })

  it('never shows a score for a product that is not rated', async () => {
    verdictState.impact.value = { level: 'insufficient' }
    verdictState.price.value = null
    const notRated = {
      scores: {
        impactScore: { status: 'NOT_RATED', currentMethodologyVersion: 2 },
      },
    } as unknown as ProductDto

    const wrapper = await mountVerdict(notRated, null)

    expect(wrapper.find('.score-stub').exists()).toBe(false)
    expect(wrapper.text()).toContain('Non noté')
    expect(wrapper.get('.product-hero-verdict__sentence').text()).toBe(
      "Pas encore d'Impact Score."
    )
    await wrapper.unmount()
  })
})
