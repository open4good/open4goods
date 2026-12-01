import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it, vi } from 'vitest'
import { createI18n } from 'vue-i18n'
import type { ProductDto } from '~~/shared/api-client'
import ProductStickyPriceBanner from './ProductStickyPriceBanner.vue'

vi.mock('~/composables/useAnalytics', () => ({
  useAnalytics: () => ({
    extractTokenFromLink: () => null,
    isClientContribLink: () => false,
    trackAffiliateClick: vi.fn(),
    trackProductRedirect: vi.fn(),
  }),
}))

const i18n = createI18n({
  legacy: false,
  locale: 'fr-FR',
  messages: {
    'fr-FR': {
      product: {
        start_impact_text: 'Envie de soutenir un projet à impact ?',
        start_impact_subtext: 'Faites vos achats via Nudger !',
        partners_link: 'nos partenaires',
      },
      category: {
        products: {
          pricing: {
            newOfferLabel: 'Neuf',
            occasionOfferLabel: 'Occasion',
            bestOfferLabel: 'Meilleur prix',
          },
        },
      },
    },
  },
})

const product: ProductDto = {
  offers: {
    offersCount: 3,
    bestNewOffer: {
      price: 1280.5,
      currency: 'EUR',
      shortPrice: '1280.5',
      datasourceName: 'Carrefour - marketplace',
    },
  },
}

const mountBanner = () =>
  mountSuspended(ProductStickyPriceBanner, {
    props: { open: true, product, impactScore: 8.6 },
    global: { plugins: [i18n] },
  })

describe('ProductStickyPriceBanner', () => {
  it('stays desktop-only through the Vuetify display utilities', async () => {
    const wrapper = await mountBanner()
    const banner = wrapper.get('.product-sticky-banner')

    expect(banner.classes()).toEqual(
      expect.arrayContaining(['d-none', 'd-md-flex'])
    )

    // Vuetify 4 utilities live in a cascade layer without !important: a
    // scoped `display` on the root would beat `d-none` and show the banner
    // on mobile, where it overflows the page.
    const source = (await import('./ProductStickyPriceBanner.vue?raw'))
      .default as string
    const rootRule = source.match(/\n\.product-sticky-banner \{([^}]*)\}/)
    expect(rootRule?.[1]).toBeDefined()
    expect(rootRule?.[1]).not.toMatch(/(^|[\s;])display\s*:/)
  })

  it('formats the price and the score like the rest of the page', async () => {
    const wrapper = await mountBanner()

    expect(
      wrapper.get('.product-price-rows__amount').text().replace(/\s/g, ' ')
    ).toBe('1 280,50 €')
    expect(wrapper.get('.product-sticky-banner__score-chip').text()).toBe(
      '8,6/20'
    )
  })
})
