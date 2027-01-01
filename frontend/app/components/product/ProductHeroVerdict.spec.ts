import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it, vi } from 'vitest'
import { computed, ref } from 'vue'
import { createI18n } from 'vue-i18n'
import type { ProductDto } from '~~/shared/api-client'
import frFR from '~~/i18n/locales/fr-FR.json'
import { getPriceVerdict } from '~/utils/_product-verdict'
import ProductHeroVerdict from './ProductHeroVerdict.vue'

const verdictState = {
  price: ref<{
    level: string
    deviationPercent: number | null
    medianPrice: number | null
  } | null>(null),
}

vi.mock('~/composables/useProductVerdict', () => {
  return {
    useProductVerdict: () => ({
      priceVerdict: computed(() => verdictState.price.value),
      reliabilityVerdict: computed(() => null),
      hasVerdict: computed(() => true),
    }),
  }
})

const i18n = createI18n<object, string>({
  legacy: false,
  locale: 'fr-FR',
  messages: {
    'fr-FR': {
      components: {
        impactScoreNote: frFR.components.impactScoreNote,
        impactScore: {
          v2: {
            productsFallback: 'produits',
            positionLevels: { fair: 'En dessous de la médiane' },
          },
          v3: frFR.components.impactScore.v3,
        },
      },
      product: {
        hero: {
          verdict: {
            title: 'Verdict Nudger',
            sentence: '{price}, {impact}.',
            sentenceImpactOnly: '{impact}.',
            sentencePriceOnly: '{price}.',
            priceLabel: 'Prix',
            notRatedDetail: 'pas encore noté dans sa catégorie',
            note: frFR.product.hero.verdict.note,
            vsUsual: 'vs prix habituel {price}',
            methodLink: 'Comment Nudger arrive à ce verdict',
            price: frFR.product.hero.verdict.price,
            impact: {
              unrated: "pas encore d'Impact Score",
              v2: { fair: 'impact sous la médiane' },
              v3: frFR.product.hero.verdict.impact.v3,
            },
            impactLead: {
              unrated: "Pas encore d'Impact Score",
              v2: { fair: 'Impact sous la médiane' },
              v3: frFR.product.hero.verdict.impactLead.v3,
            },
          },
        },
      },
    },
  },
})

const v2Fridge = {
  base: { vertical: 'refrigerator' },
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
    props: { product, impactScore },
    global: { plugins: [i18n] },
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
  it('sums up price and impact in one sentence, then shows each fact once', async () => {
    verdictState.price.value = {
      level: 'fair',
      deviationPercent: 1,
      medianPrice: 1273.97,
    }

    const wrapper = await mountVerdict(v2Fridge, 8.6)

    expect(wrapper.get('.product-hero-verdict__sentence').text()).toBe(
      'Prix dans la moyenne, impact sous la médiane.'
    )
    expect(wrapper.findAll('.impact-score-note')).toHaveLength(1)
    await wrapper.unmount()
  })

  it('shows neither the energy class nor the yearly consumption', async () => {
    verdictState.price.value = null

    const wrapper = await mountVerdict(v2Fridge, 8.6)

    expect(wrapper.text()).not.toMatch(/classe énergie|kWh/i)
    expect(wrapper.findAll('.product-hero-verdict__fact')).toHaveLength(1)
    await wrapper.unmount()
  })

  it.each([
    ['good', -12, '−12 %', 'high'],
    ['poor', 8, '+8 %', 'mid'],
  ])(
    'shows the price block for a %s price',
    async (level, deviationPercent, label, tone) => {
      verdictState.price.value = { level, deviationPercent, medianPrice: 769 }

      const wrapper = await mountVerdict(v2Fridge, 8.6)

      const chip = wrapper.get('.product-hero-verdict__chip')
      expect(chip.text()).toBe(label)
      expect(chip.classes()).toContain(`product-hero-verdict__chip--${tone}`)
      expect(wrapper.text()).toContain('vs prix habituel 769')
      await wrapper.unmount()
    }
  )

  it.each([-4, 0, 4])(
    'keeps only the sentence for an average price (%i %%)',
    async deviationPercent => {
      verdictState.price.value = {
        level: 'fair',
        deviationPercent,
        medianPrice: 769,
      }

      const wrapper = await mountVerdict(v2Fridge, 8.6)

      expect(wrapper.get('.product-hero-verdict__sentence').text()).toContain(
        'Prix dans la moyenne'
      )
      expect(wrapper.find('.product-hero-verdict__chip').exists()).toBe(false)
      expect(wrapper.text()).not.toContain('prix habituel')
      // No empty fact left in the grid.
      expect(wrapper.findAll('.product-hero-verdict__fact')).toHaveLength(1)
      await wrapper.unmount()
    }
  )

  it('speaks of the impact alone when the price has no usual reference', async () => {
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

  // GOU-5504: new offer of the page at 480 EUR, usual price 380 EUR. The panel opens on the second-hand offer.
  it.each([
    [2, 'own', "Prix au-dessus de l'habituel, impact sous la médiane."],
    [2, 'twin', 'Impact sous la médiane.'],
    [2, 'second-hand twin', 'Impact sous la médiane.'],
    [1, 'second-hand twin', null],
  ])(
    'says nothing of the price beside an offer of another barcode (V%i, %s)',
    async (version, shown, sentence) => {
      const own = {
        price: 480,
        currency: 'EUR',
        datasourceName: 'shop',
        condition: 'NEW',
      }
      const priced = shown === 'own'
      const headlineOffer = priced
        ? own
        : {
            ...own,
            price: 300,
            twinGtin: '4000000000002',
            condition: shown === 'twin' ? 'NEW' : 'OCCASION',
          }
      const product = structuredClone(v2Fridge)
      product.scores!.impactScore!.currentMethodologyVersion = version
      product.offers = {
        headlineOffer,
        bestPrice: headlineOffer,
        bestNewOffer: shown === 'twin' ? headlineOffer : own,
        newHistory: {
          entries: [370, 380, 390].map((price, timestamp) => ({
            price,
            timestamp,
            datasourceName: 'shop',
          })),
        },
      } as unknown as ProductDto['offers']
      verdictState.price.value = getPriceVerdict(product)

      const wrapper = await mountVerdict(product, 8.6)

      const phrase = wrapper.find('.product-hero-verdict__sentence')
      expect(phrase.exists() ? phrase.text() : null).toBe(sentence)
      expect(wrapper.find('.product-hero-verdict__chip').exists()).toBe(priced)
      expect(wrapper.text().includes('prix habituel')).toBe(priced)
      expect(wrapper.findAll('.product-hero-verdict__fact')).toHaveLength(
        priced ? 2 : 1
      )
      await wrapper.unmount()
    }
  )

  it('never shows a score for a product that is not rated', async () => {
    verdictState.price.value = null
    const notRated = {
      scores: {
        impactScore: { status: 'NOT_RATED', currentMethodologyVersion: 2 },
      },
    } as unknown as ProductDto

    const wrapper = await mountVerdict(notRated, null)

    expect(wrapper.find('.impact-score-note__value--none').exists()).toBe(true)
    expect(wrapper.get('.product-hero-verdict__sentence').text()).toBe(
      "Pas encore d'Impact Score."
    )
    await wrapper.unmount()
  })

  it('keeps the score of a V2 product rated without a position', async () => {
    verdictState.price.value = null

    const wrapper = await mountVerdict(
      v2Unranked({ betterThanPercent: null, ratedCount: null }),
      12.3
    )

    expect(wrapper.get('.impact-score-note__value').text()).toBe('12,3')
    expect(wrapper.text()).not.toMatch(/pas encore/i)
    expect(wrapper.text()).not.toContain('positionLevels')
    expect(wrapper.find('.product-hero-verdict__sentence').exists()).toBe(false)
    await wrapper.unmount()
  })

  describe('DA v1 note', () => {
    it('renders the header pastille and its frame sentence', async () => {
      const wrapper = await mountVerdict(v2Fridge, 8.6)

      const note = wrapper.get(
        '[data-test="product-hero-verdict-note"] .impact-score-note--header'
      )
      expect(note.attributes('data-level')).toBe('fair')
      expect(note.text()).toContain(
        'Mieux classé que 48 % des réfrigérateurs notés par Nudger.'
      )
      expect(wrapper.find('.product-hero-verdict__note-link').exists()).toBe(
        false
      )
      await wrapper.unmount()
    })

    it.each([
      [1, 100, 'Le mieux classé des 2 367 réfrigérateurs notés par Nudger.'],
      [1, 99, 'Premier ex æquo sur 2 367 réfrigérateurs notés par Nudger.'],
      [2, 99, 'Mieux classé que 99 % des réfrigérateurs notés par Nudger.'],
    ])(
      'says the rank of position %i, better than %i %%',
      async (position, betterThanPercent, sentence) => {
        const top = structuredClone(v2Fridge)
        Object.assign(top.scores!.impactScore!, {
          level: 'excellent',
          position,
          betterThanPercent,
        })
        const wrapper = await mountVerdict(top, 17.2)

        const text = wrapper.text().replace(/\s/g, ' ')
        expect(text).toContain(sentence)
        expect(text).not.toContain('100 %')
        await wrapper.unmount()
      }
    )

    it('links a low score to better rated products at a close price', async () => {
      const poor = structuredClone(v2Fridge)
      poor.scores!.impactScore!.level = 'poor'
      const wrapper = await mountVerdict(poor, 8.6)

      expect(wrapper.get('.impact-score-note--header').text()).toContain(
        'Parmi les 10 % les moins bien classés des réfrigérateurs notés.'
      )
      const link = wrapper.get('.product-hero-verdict__note-link')
      expect(link.attributes('href')).toBe('#alternatives')
      expect(link.text()).toBe(
        'Voir des réfrigérateurs mieux notés à prix proche'
      )
      await link.trigger('click')
      expect(wrapper.emitted('navigate')).toEqual([['alternatives']])
      await wrapper.unmount()
    })

    it('agrees the frame and the link with a feminine category', async () => {
      const poor = structuredClone(v2Fridge)
      poor.base!.vertical = 'wine-cooler'
      poor.scores!.impactScore!.level = 'poor'
      const wrapper = await mountVerdict(poor, 6.2)

      expect(wrapper.get('.impact-score-note--header').text()).toContain(
        'Parmi les 10 % les moins bien classés des caves à vin notées.'
      )
      expect(wrapper.get('.product-hero-verdict__note-link').text()).toBe(
        'Voir des caves à vin mieux notées à prix proche'
      )
      await wrapper.unmount()
    })

    it('keeps the pastille neutral, without link, for a vertical missing from the table', async () => {
      const unknown = structuredClone(v2Fridge)
      unknown.base!.vertical = 'unknown-vertical'
      unknown.scores!.impactScore!.level = 'poor'
      const wrapper = await mountVerdict(unknown, 6.2)

      const note = wrapper.get('.impact-score-note--header')
      expect(note.attributes('data-level')).toBe('neutral')
      expect(note.find('.impact-score-note__frame').exists()).toBe(false)
      expect(wrapper.find('.product-hero-verdict__note-link').exists()).toBe(
        false
      )
      await wrapper.unmount()
    })

    it('leaves the fixed-threshold V1 impact out of the sentence', async () => {
      verdictState.price.value = {
        level: 'fair',
        deviationPercent: 1,
        medianPrice: 1273.97,
      }
      const v1Fridge = {
        base: { vertical: 'refrigerator' },
        scores: {
          scores: { ECOSCORE: { value: 14.2 } },
          impactScore: {
            currentMethodologyVersion: 1,
            level: 'good',
          },
        },
      } as unknown as ProductDto

      const wrapper = await mountVerdict(v1Fridge, 14.2)
      expect(wrapper.get('.product-hero-verdict__sentence').text()).toBe(
        'Prix dans la moyenne.'
      )
      const note = wrapper.get('.impact-score-note--header')
      expect(note.attributes('data-level')).toBe('good')
      expect(note.text()).toContain('dans les réfrigérateurs notés')
      await wrapper.unmount()
    })
  })

  it('leaves the impact out of the sentence for a V2 product ranked without a position label', async () => {
    verdictState.price.value = {
      level: 'fair',
      deviationPercent: 1,
      medianPrice: 1273.97,
    }

    const wrapper = await mountVerdict(
      v2Unranked({ betterThanPercent: 60, ratedCount: 50 }),
      12.3
    )

    expect(wrapper.get('.impact-score-note__value').text()).toBe('12,3')
    expect(wrapper.get('.product-hero-verdict__sentence').text()).toBe(
      'Prix dans la moyenne.'
    )
    expect(wrapper.text()).not.toMatch(/pas encore/i)
    await wrapper.unmount()
  })

  it('gives the rank in percent, the known criteria and the possible score in version 3 (GOU-5826)', async () => {
    const v3Fridge = (rank: object) =>
      ({
        ...v2Fridge,
        scores: {
          ...v2Fridge.scores,
          impactScore: {
            ...v2Fridge.scores!.impactScore,
            methodologyVersion: 3,
            currentMethodologyVersion: 3,
            realCriteriaCount: 8,
            totalCriteriaCount: 10,
            possibleMin: 7.9,
            possibleMax: 10.1,
            ...rank,
          },
        },
      }) as unknown as ProductDto
    const ranked = await mountVerdict(v3Fridge({}), 8.6)
    expect(ranked.get('.product-hero-verdict__sentence').text()).toBe(
      'Prix dans la moyenne, mieux classé que 48 % des réfrigérateurs.'
    )
    expect(ranked.get('[data-test="product-hero-verdict-known"]').text()).toBe(
      '8 critères connus sur 10 · note possible entre 7 et 11'
    )
    expect(ranked.text()).not.toMatch(/médiane|Moitié/)

    // No rated offer: no position, nothing on the other products.
    const unranked = await mountVerdict(
      v3Fridge({ level: null, betterThanPercent: null, ratedCount: null }),
      8.6
    )
    expect(unranked.text()).not.toMatch(/classé|seul|0 sur 0/i)
    expect(unranked.text()).toContain('8 critères connus sur 10')
  })
})
