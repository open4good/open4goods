import { mountSuspended } from '@nuxt/test-utils/runtime'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { computed, defineComponent, h, ref } from 'vue'
import type { Ref } from 'vue'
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
  /** Take the impact verdict from the real composable, fed by the product. */
  realImpact: false,
}

vi.mock('~/composables/useProductVerdict', async importOriginal => {
  const actual =
    await importOriginal<typeof import('~/composables/useProductVerdict')>()
  return {
    useProductVerdict: (product: Ref<ProductDto>) => ({
      impactVerdict: verdictState.realImpact
        ? actual.useProductVerdict(product).impactVerdict
        : computed(() => verdictState.impact.value),
      priceVerdict: computed(() => verdictState.price.value),
      reliabilityVerdict: computed(() => null),
      hasVerdict: computed(() => true),
    }),
  }
})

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
            positionUnavailable: 'Position dans la catégorie non disponible',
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
            sentencePriceOnly: '{price}.',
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

/** V2 product rated, without position fields (GOU-3871). */
const v2Unranked = (position: {
  betterThanPercent: number | null
  ratedCount: number | null
}) =>
  ({
    scores: {
      scores: { ECOSCORE: { value: 12.3 } },
      impactScore: {
        status: 'RATED',
        currentMethodologyVersion: 2,
        level: null,
        ...position,
      },
    },
  }) as unknown as ProductDto

describe('ProductHeroVerdict', () => {
  afterEach(() => {
    verdictState.realImpact = false
  })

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

  it('keeps the score of a V2 product rated without a position', async () => {
    verdictState.realImpact = true
    verdictState.price.value = null

    const wrapper = await mountVerdict(
      v2Unranked({ betterThanPercent: null, ratedCount: null }),
      12.3
    )

    expect(wrapper.get('.score-stub').text()).toBe('12.3')
    expect(wrapper.text()).not.toContain('Non noté')
    expect(wrapper.text()).not.toMatch(/pas encore/i)
    expect(wrapper.text()).not.toContain('positionLevels')
    expect(wrapper.text()).toContain(
      'Position dans la catégorie non disponible'
    )
    expect(wrapper.find('.product-hero-verdict__sentence').exists()).toBe(false)
    await wrapper.unmount()
  })

  it('keeps the percent of a V2 product ranked without a position label', async () => {
    verdictState.realImpact = true
    verdictState.price.value = {
      level: 'fair',
      deviationPercent: 1,
      medianPrice: 1273.97,
    }

    const wrapper = await mountVerdict(
      v2Unranked({ betterThanPercent: 60, ratedCount: 50 }),
      12.3
    )

    expect(wrapper.get('.score-stub').text()).toBe('12.3')
    expect(wrapper.get('.product-hero-verdict__sentence').text()).toBe(
      'Prix dans la moyenne.'
    )
    expect(wrapper.text()).toContain('mieux que 60 % des réfrigérateurs')
    expect(wrapper.text()).not.toMatch(/pas encore/i)
    expect(wrapper.text()).not.toContain('non disponible')
    await wrapper.unmount()
  })
})
