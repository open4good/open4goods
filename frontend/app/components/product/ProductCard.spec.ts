import { mountSuspended } from '@nuxt/test-utils/runtime'
import { afterEach, describe, expect, it } from 'vitest'
import type { ProductCardDto } from '~~/shared/api-client'
import ProductCard from './ProductCard.vue'

const product = {
  gtin: 1,
  fullSlug: '/lave-linge/1-lg',
  base: { vertical: 'washing-machine' },
  identity: { bestName: 'LG F14X71WHST', brand: 'LG' },
  scores: {
    scores: { ECOSCORE: { value: 16.3 } },
    impactScore: {
      status: 'RATED',
      level: 'excellent',
      betterThanPercent: 97,
      ratedCount: 1645,
    },
  },
} as ProductCardDto

const mountCard = () =>
  mountSuspended(ProductCard, {
    props: { product, verticalPluralName: 'lave-linge' },
    global: {
      stubs: {
        ProductImage: true,
        ProductPriceRows: true,
        CompareToggleButton: true,
        ImpactScore: { template: '<div data-test="impact-score" />' },
      },
    },
  })

describe('ProductCard', () => {
  afterEach(() => {
    useRuntimeConfig().public.designV1Enabled = false
  })

  it('renders the v1 card pastille under the title when the flag is on', async () => {
    useRuntimeConfig().public.designV1Enabled = true
    const wrapper = await mountCard()

    const note = wrapper.get('.product-card__title-wrapper .impact-score-note')
    expect(note.classes()).toContain('impact-score-note--card')
    expect(note.attributes('data-level')).toBe('excellent')
    expect(note.attributes('aria-label')).toContain('lave-linge')
    expect(wrapper.find('[data-test="impact-score"]').exists()).toBe(false)
  })

  it('keeps the score in the corner when the flag is off', async () => {
    const wrapper = await mountCard()

    expect(wrapper.find('.impact-score-note').exists()).toBe(false)
    expect(
      wrapper.find('.product-card__corner [data-test="impact-score"]').exists()
    ).toBe(true)
  })
})
