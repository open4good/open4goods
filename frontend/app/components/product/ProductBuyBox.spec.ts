import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it } from 'vitest'
import { createI18n } from 'vue-i18n'
import ProductBuyBox from './ProductBuyBox.vue'
import { AFFILIATE_LINK_REL } from '~/utils/_product-pricing'

const i18n = createI18n<object, string>({
  legacy: false,
  locale: 'fr-FR',
  messages: {
    'fr-FR': {
      product: {
        hero: {
          buyBox: {
            atMerchant: 'at {merchant}',
            cta: 'See the offer at {merchant}',
            ctaFallback: 'See the offer',
            compareOffers:
              'See the offer and the price history | Compare the {count} offers and the price history',
            disclosure: 'Affiliate links.',
          },
        },
      },
    },
  },
})

const offers = [
  { id: 'a', label: 'cdiscount.com', priceLabel: '1 302,20 €', url: '/a' },
  { id: 'b', label: 'manomano.fr', priceLabel: '1 375,54 €', url: '/b' },
  { id: 'c', label: 'fnac.com', priceLabel: '1 399,00 €', url: '/c' },
  { id: 'd', label: 'no-link.example', priceLabel: '1 100,00 €', url: null },
]

const mountBuyBox = (props: Record<string, unknown> = {}) =>
  mountSuspended(ProductBuyBox, {
    props: {
      condition: 'new',
      conditionLabel: 'New',
      priceTitle: 'Best price',
      priceLabel: '1 280,53',
      priceCurrency: '€',
      offersCount: 4,
      merchant: {
        name: 'Carrefour',
        url: 'https://merchant.example/offer',
        clientOnly: false,
      },
      offersList: offers,
      ...props,
    },
    global: { plugins: [i18n] },
  })

describe('ProductBuyBox', () => {
  it('names the merchant on one explicit, sponsored button', async () => {
    const wrapper = await mountBuyBox()

    const cta = wrapper.get('[data-test="product-buy-cta"]')
    expect(cta.text()).toContain('See the offer at Carrefour')
    expect(cta.attributes('href')).toBe('https://merchant.example/offer')
    expect(cta.attributes('rel')).toBe(AFFILIATE_LINK_REL)
    expect(wrapper.get('.product-buy-box__head').text()).toContain('New')
    expect(wrapper.text()).toContain('at Carrefour')
    await wrapper.unmount()
  })

  it('reports clicks on the button and on the offer rows', async () => {
    const wrapper = await mountBuyBox()

    await wrapper.get('[data-test="product-buy-cta"]').trigger('click')
    await wrapper.findAll('.product-buy-box__offer')[1]!.trigger('click')

    expect(wrapper.emitted('merchant-click')).toEqual([
      [{ name: 'Carrefour', url: 'https://merchant.example/offer' }],
      [{ name: 'manomano.fr', url: '/b' }],
    ])
    await wrapper.unmount()
  })

  it('lists two linked offers at most, the rest is in the price section', async () => {
    const wrapper = await mountBuyBox()

    const rows = wrapper.findAll('.product-buy-box__offer')
    expect(rows.map(row => row.text())).toEqual([
      expect.stringContaining('cdiscount.com'),
      expect.stringContaining('manomano.fr'),
    ])

    await wrapper.get('.product-buy-box__more').trigger('click')
    expect(wrapper.get('.product-buy-box__more').text()).toBe(
      'Compare the 4 offers and the price history'
    )
    expect(wrapper.emitted('view-offers')).toHaveLength(1)
    await wrapper.unmount()
  })

  it('offers no comparison link for a single offer', async () => {
    const wrapper = await mountBuyBox({ offersCount: 1, offersList: [] })

    expect(wrapper.find('.product-buy-box__more').exists()).toBe(false)
    expect(wrapper.find('.product-buy-box__offers').exists()).toBe(false)
    await wrapper.unmount()
  })
})
