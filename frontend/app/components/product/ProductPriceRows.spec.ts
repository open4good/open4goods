import { mountSuspended } from '@nuxt/test-utils/runtime'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { h, nextTick } from 'vue'
import { mdiTrendingDown } from '@mdi/js'
import { createI18n } from 'vue-i18n'
import frFR from '~~/i18n/locales/fr-FR.json'
import ProductPriceRows from './ProductPriceRows.vue'
import type {
  ProductCardDto,
  ProductDto,
  ProductLineDto,
} from '~~/shared/api-client'
import {
  AFFILIATE_LINK_REFERRER_POLICY,
  AFFILIATE_LINK_REL,
} from '~/utils/_product-pricing'

const trackAffiliateClickMock = vi.hoisted(() => vi.fn())
const trackProductRedirectMock = vi.hoisted(() => vi.fn())

vi.mock('~/composables/useAnalytics', () => ({
  useAnalytics: () => ({
    extractTokenFromLink: (link?: string | null) =>
      link?.split('/').filter(Boolean).pop() ?? null,
    isClientContribLink: (link?: string | null) =>
      Boolean(link?.startsWith('/contrib/')),
    trackAffiliateClick: trackAffiliateClickMock,
    trackProductRedirect: trackProductRedirectMock,
  }),
}))

const i18nMessages = {
  'fr-FR': {
    category: {
      lines: frFR.category.lines,
      products: {
        offerCount: frFR.category.products.offerCount,
        pricing: {
          newOfferLabel: 'Neuf',
          occasionOfferLabel: 'Occasion',
          bestOfferLabel: 'Meilleur prix',
        },
      },
    },
    product: {
      price: {
        condition: frFR.product.price.condition,
        trend: {
          decrease: 'Baisse de {amount} chez {merchant}',
          increase: 'Hausse de {amount} chez {merchant}',
          stable: 'Prix stable chez {merchant}',
        },
      },
      hero: {
        trendPeriodDays: 'depuis {count} jours',
        trendTooltip: '{deviation} {period} chez {merchant}',
      },
    },
  },
}

describe('ProductPriceRows', () => {
  const baseProduct: ProductDto = {
    gtin: 123,
    offers: {
      offersCount: 1,
      bestPrice: {
        price: 100,
        currency: 'EUR',
      },
      offersByCondition: {},
    },
  }

  const mountComponent = async (
    product: ProductDto | ProductCardDto,
    options: {
      limit?: number
      slots?: Record<string, () => unknown>
      attachTo?: HTMLElement
    } = {}
  ) => {
    const i18n = createI18n<object, string>({
      legacy: false,
      locale: 'fr-FR',
      messages: i18nMessages,
    })

    return mountSuspended(ProductPriceRows, {
      props: {
        product,
        limit: options.limit,
      },
      slots: options.slots,
      attachTo: options.attachTo,
      global: {
        plugins: [[i18n]],
      },
    })
  }

  beforeEach(() => {
    vi.clearAllMocks()
  })

  it('renders a decrease trend correctly', async () => {
    const product: ProductDto = {
      ...baseProduct,
      offers: {
        ...baseProduct.offers,
        bestNewOffer: {
          price: 90,
          currency: 'EUR',
          datasourceName: 'fnac.com',
        },
        newTrend: {
          trend: 'PRICE_DECREASE',
          variation: -10,
          period: 86400000 * 2, // 2 days
          lastPriceDatasourceName: 'fnac.com',
        },
        offersByCondition: {
          NEW: [{ price: 90, currency: 'EUR', condition: 'NEW' }],
        },
      },
    }

    const wrapper = await mountComponent(product)

    // A plain icon, readable by the keyboard and the screen readers (GOU-5558)
    const trendIcon = wrapper.get('.product-price-rows__trend')

    expect(trendIcon.classes()).toContain('text-success')
    expect(trendIcon.get('svg path').attributes('d')).toBe(mdiTrendingDown)
    expect(trendIcon.attributes('tabindex')).toBe('0')
    expect(trendIcon.attributes('role')).toBe('img')
    expect(trendIcon.attributes('aria-label')).toBeTruthy()
  })

  it('creates the trend tooltip on the first hover or keyboard focus', async () => {
    vi.stubGlobal('visualViewport', new EventTarget())
    const product: ProductDto = {
      ...baseProduct,
      offers: {
        ...baseProduct.offers,
        bestNewOffer: {
          price: 90,
          currency: 'EUR',
          datasourceName: 'fnac.com',
        },
        newTrend: {
          trend: 'PRICE_DECREASE',
          variation: -10,
          period: 86400000 * 2,
          lastPriceDatasourceName: 'fnac.com',
        },
        offersByCondition: {
          NEW: [{ price: 90, currency: 'EUR', condition: 'NEW' }],
        },
      },
    }
    const hovered = await mountComponent(product, { attachTo: document.body })
    const trendIcon = hovered.get('.product-price-rows__trend')

    expect(hovered.findComponent({ name: 'VTooltip' }).exists()).toBe(false)
    await trendIcon.trigger('mouseenter')
    const tooltip = hovered.findComponent({ name: 'VTooltip' })
    expect(tooltip.props('modelValue')).toBe(true)
    expect(tooltip.props('text')).toBe(trendIcon.attributes('aria-label'))
    expect(tooltip.props('activator')).toBe(trendIcon.element)
    await trendIcon.trigger('mouseleave')
    expect(tooltip.props('modelValue')).toBe(false)
    await hovered.unmount()

    const focused = await mountComponent(product, { attachTo: document.body })
    ;(focused.get('.product-price-rows__trend').element as HTMLElement).focus()
    await nextTick()
    expect(
      focused.findComponent({ name: 'VTooltip' }).props('modelValue')
    ).toBe(true)
    await focused.unmount()
    vi.unstubAllGlobals()
  })

  it('hides a trend compared with another merchant', async () => {
    const product: ProductDto = {
      ...baseProduct,
      offers: {
        ...baseProduct.offers,
        bestNewOffer: {
          price: 1000,
          currency: 'EUR',
          datasourceName: 'fnac.com',
        },
        newTrend: {
          trend: 'PRICE_INCREASE',
          variation: 601,
          period: 86400000 * 2,
          lastPriceDatasourceName: 'darty.com',
        },
        offersByCondition: {
          NEW: [{ price: 1000, currency: 'EUR', condition: 'NEW' }],
        },
      },
    }

    const wrapper = await mountComponent(product)

    expect(wrapper.find('.product-price-rows__trend').exists()).toBe(false)
  })

  it('hides the trend of the page for an offer under another barcode (GOU-5504)', async () => {
    const offer = {
      price: 90,
      currency: 'EUR' as const,
      datasourceName: 'fnac.com',
      twinGtin: '4000000000002',
    }
    const trend = {
      trend: 'PRICE_DECREASE' as const,
      variation: -10,
      period: 86400000 * 2,
      lastPriceDatasourceName: 'fnac.com',
    }
    const wrapper = await mountComponent({
      ...baseProduct,
      offers: {
        bestNewOffer: offer,
        bestOccasionOffer: offer,
        newTrend: trend,
        occasionTrend: trend,
      },
    })

    expect(wrapper.findAll('.product-price-rows__row')).toHaveLength(2)
    expect(wrapper.find('.product-price-rows__trend').exists()).toBe(false)
  })

  it('shows the merchant name next to the favicon, which uses it as alt', async () => {
    const product: ProductDto = {
      ...baseProduct,
      offers: {
        ...baseProduct.offers,
        bestNewOffer: {
          price: 90,
          currency: 'EUR',
          datasourceName: 'boutique.example',
          favicon: 'https://boutique.example/favicon.ico',
        },
        bestOccasionOffer: {
          price: 70,
          currency: 'EUR',
          datasourceName: 'Seconde Main',
          favicon: 'https://seconde.example/favicon.ico',
        },
      },
    }

    const wrapper = await mountComponent(product)
    const names = wrapper.findAll('[data-testid="price-row-merchant"]')

    expect(names.map(n => n.text())).toEqual([
      'boutique.example',
      'Seconde Main',
    ])
    expect(wrapper.findAll('img').map(i => i.attributes('alt'))).toEqual([
      'boutique.example',
      'Seconde Main',
    ])
  })

  it('formats prices with the French locale, not the backend shortPrice', async () => {
    const product: ProductDto = {
      ...baseProduct,
      offers: {
        ...baseProduct.offers,
        bestNewOffer: {
          price: 1280.5,
          currency: 'EUR',
          shortPrice: '1280.5',
        },
        bestOccasionOffer: {
          price: 705.8,
          currency: 'EUR',
          shortPrice: '705.8',
        },
      },
    }

    const wrapper = await mountComponent(product)
    const amounts = wrapper
      .findAll('.product-price-rows__amount')
      .map(amount => amount.text().replace(/\s/g, ' '))

    expect(amounts).toEqual(['1 280,50 €', '705,80 €'])
  })

  it.each([
    [undefined, 2],
    [1, 1],
    [0, 0],
  ])('shows %s offer lines out of 2: %i', async (limit, rows) => {
    const product: ProductDto = {
      ...baseProduct,
      offers: {
        ...baseProduct.offers,
        bestNewOffer: { price: 899, currency: 'EUR' },
        bestOccasionOffer: { price: 650, currency: 'EUR' },
      },
    }

    const wrapper = await mountComponent(product, { limit })

    expect(wrapper.findAll('.product-price-rows__row')).toHaveLength(rows)
  })

  const emptyLink = () => h('a', { class: 'empty-link' }, 'Voir la fiche')

  it('renders the empty slot instead of the unavailable price line', async () => {
    // GOU-4392: a new offer without a usable price and no best price.
    const product: ProductDto = {
      gtin: 123,
      offers: { bestNewOffer: { currency: 'EUR', shortPrice: ' ' } },
    }

    const wrapper = await mountComponent(product, {
      slots: { empty: emptyLink },
    })

    expect(wrapper.find('.product-price-rows').exists()).toBe(false)
    expect(wrapper.find('.empty-link').exists()).toBe(true)
  })

  it('ignores the empty slot when an offer line shows', async () => {
    const wrapper = await mountComponent(baseProduct, {
      slots: { empty: emptyLink },
    })

    expect(wrapper.findAll('.product-price-rows__row')).toHaveLength(1)
    expect(wrapper.find('.empty-link').exists()).toBe(false)
  })

  it('falls back to shortPrice when the offer has no numeric price', async () => {
    const product: ProductDto = {
      ...baseProduct,
      offers: {
        ...baseProduct.offers,
        bestNewOffer: { currency: 'EUR', shortPrice: '330 €' },
      },
    }

    const wrapper = await mountComponent(product)

    expect(wrapper.find('.product-price-rows__amount').text()).toBe('330 €')
  })

  it('omits the merchant name when the API does not expose one', async () => {
    const product: ProductDto = {
      ...baseProduct,
      offers: {
        ...baseProduct.offers,
        bestNewOffer: { price: 90, currency: 'EUR' },
      },
    }

    const wrapper = await mountComponent(product)

    expect(wrapper.find('[data-testid="price-row-merchant"]').exists()).toBe(
      false
    )
  })

  it('renders the offer link with sponsored rel and a /contrib/ href when a token exists', async () => {
    const product: ProductDto = {
      ...baseProduct,
      offers: {
        ...baseProduct.offers,
        bestNewOffer: {
          price: 90,
          currency: 'EUR',
          datasourceName: 'Test Merchant',
          url: 'https://merchant.example/offer',
          affiliationToken: 'tok-123',
        },
        offersByCondition: {
          NEW: [{ price: 90, currency: 'EUR', condition: 'NEW' }],
        },
      },
    }

    const wrapper = await mountComponent(product)
    const link = wrapper.find('a.product-price-rows__content')

    expect(link.attributes('href')).toBe('/contrib/tok-123')
    expect(link.attributes('rel')).toBe(AFFILIATE_LINK_REL)
    expect(link.attributes('rel')).not.toContain('noreferrer')
    expect(link.attributes('referrerpolicy')).toBe(
      AFFILIATE_LINK_REFERRER_POLICY
    )
    expect(link.attributes('target')).toBe('_blank')
  })

  it('offers the other second-hand offers of a listing card', async () => {
    const product: ProductCardDto = {
      gtin: 123,
      offers: {
        offersCount: 2,
        bestOccasionOffer: {
          price: 80,
          currency: 'EUR',
          datasourceName: 'Merchant A',
          url: 'https://a.example/offer',
          condition: 'OCCASION',
        },
        offersByCondition: {
          OCCASION: [
            {
              price: 80,
              currency: 'EUR',
              datasourceName: 'Merchant A',
              url: 'https://a.example/offer',
              condition: 'OCCASION',
            },
            {
              price: 95,
              currency: 'EUR',
              datasourceName: 'Merchant B',
              url: 'https://b.example/offer',
              condition: 'OCCASION',
            },
          ],
        },
      },
    }

    const wrapper = await mountComponent(product)

    expect(wrapper.find('.product-price-rows__more-btn').exists()).toBe(true)
  })

  it('names a refurbished offer and lists the occasion ones beside it (GOU-4579)', async () => {
    const offer = (price: number, condition: string) => ({
      price,
      currency: 'EUR',
      datasourceName: `Merchant ${price}`,
      url: `https://shop.example/${price}`,
      condition,
    })
    const wrapper = await mountComponent({
      ...baseProduct,
      offers: {
        offersCount: 2,
        bestOccasionOffer: offer(80, 'REFURBISHED'),
        offersByCondition: {
          OCCASION: [offer(95, 'OCCASION')],
          REFURBISHED: [offer(80, 'REFURBISHED')],
        },
      },
    } as unknown as ProductCardDto)

    expect(wrapper.get('.product-price-rows__label').text()).toBe(
      'Reconditionné'
    )
    vi.stubGlobal('visualViewport', new EventTarget())
    await wrapper.get('.product-price-rows__more-btn').trigger('click')
    await vi.waitFor(() =>
      expect(
        document.querySelector('.product-price-rows__menu-item')?.textContent
      ).toMatch(/Merchant 95\s*Occasion/)
    )

    await wrapper.unmount()
    vi.unstubAllGlobals()
  })

  it('offers no empty menu when one page is listed under both second-hand states (GOU-4580)', async () => {
    const used = {
      price: 300,
      currency: 'EUR',
      datasourceName: 'backmarket.fr',
      url: 'https://shop.example/1',
      condition: 'OCCASION',
    }
    const wrapper = await mountComponent({
      ...baseProduct,
      offers: {
        offersCount: 2,
        bestOccasionOffer: used,
        offersByCondition: {
          OCCASION: [used],
          REFURBISHED: [{ ...used, condition: 'REFURBISHED' }],
        },
      },
    } as unknown as ProductCardDto)

    expect(wrapper.text()).toContain('backmarket.fr')
    expect(wrapper.find('.product-price-rows__more-btn').exists()).toBe(false)

    await wrapper.unmount()
  })

  it('tracks affiliate clicks before opening a contrib link', async () => {
    const product: ProductDto = {
      ...baseProduct,
      gtin: 1234567890123,
      fullSlug: 'televisions/test-product',
      base: { vertical: 'televisions' },
      offers: {
        ...baseProduct.offers,
        bestNewOffer: {
          price: 90,
          currency: 'EUR',
          datasourceName: 'Test Merchant',
          affiliationToken: 'tok-123',
        },
        offersByCondition: {},
      },
    }
    const wrapper = await mountComponent(product, { attachTo: document.body })
    let cardClicks = 0
    const countCardClick = () => cardClicks++
    document.body.addEventListener('click', countCardClick)

    await wrapper.find('a.product-price-rows__content').trigger('click')

    // The click opens the merchant, not the product page of the card.
    expect(cardClicks).toBe(0)
    document.body.removeEventListener('click', countCardClick)
    expect(trackProductRedirectMock).toHaveBeenCalledWith({
      token: 'tok-123',
      placement: 'price-row',
      source: 'Test Merchant',
      url: '/contrib/tok-123',
    })
    expect(trackAffiliateClickMock).toHaveBeenCalledWith(
      expect.objectContaining({
        token: 'tok-123',
        placement: 'price-row',
        productId: 1234567890123,
        categorySlug: 'televisions',
      })
    )
  })

  it('opens the other offers menu by keyboard and gives the focus back on Escape', async () => {
    vi.stubGlobal('visualViewport', new EventTarget())
    const offer = (price: number) => ({
      price,
      currency: 'EUR',
      datasourceName: `Merchant ${price}`,
      url: `https://shop.example/${price}`,
      affiliationToken: `tok-${price}`,
      condition: 'OCCASION',
    })
    const wrapper = await mountComponent(
      {
        ...baseProduct,
        gtin: 1234567890123,
        offers: {
          offersCount: 2,
          bestOccasionOffer: offer(80),
          offersByCondition: {
            OCCASION: [offer(80), offer(95), offer(99)],
          },
        },
      } as unknown as ProductCardDto,
      { attachTo: document.body }
    )
    const more = wrapper.get('.product-price-rows__more-btn')

    // The menu is created on its first opening only (GOU-5558).
    expect(more.attributes('aria-haspopup')).toBe('menu')
    expect(more.attributes('aria-expanded')).toBe('false')
    expect(wrapper.findComponent({ name: 'VMenu' }).exists()).toBe(false)

    const focusedOffer = () => document.activeElement?.getAttribute('href')
    const closeByEscape = async () => {
      window.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }))
      await vi.waitFor(() =>
        expect(more.attributes('aria-expanded')).toBe('false')
      )
      await vi.waitFor(() => expect(document.activeElement).toBe(more.element))
    }

    // One key press opens the menu and focuses the first offer (GOU-5570).
    ;(more.element as HTMLElement).focus()
    await more.trigger('keydown', { key: 'ArrowDown' })
    await vi.waitFor(() => expect(focusedOffer()).toBe('/contrib/tok-95'))
    expect(more.attributes('aria-expanded')).toBe('true')
    expect(wrapper.findComponent({ name: 'VMenu' }).props('activator')).toBe(
      more.element
    )

    const item = document.querySelector<HTMLAnchorElement>(
      '.product-price-rows__menu-item'
    )!
    expect(item.getAttribute('href')).toBe('/contrib/tok-95')
    expect(item.getAttribute('target')).toBe('_blank')
    expect(item.getAttribute('rel')).toBe(AFFILIATE_LINK_REL)
    await closeByEscape()

    // The next openings do the same, and the up arrow starts from the last offer.
    await more.trigger('keydown', { key: 'ArrowDown' })
    await vi.waitFor(() => expect(focusedOffer()).toBe('/contrib/tok-95'))
    await closeByEscape()
    await more.trigger('keydown', { key: 'ArrowUp' })
    await vi.waitFor(() => expect(focusedOffer()).toBe('/contrib/tok-99'))
    await closeByEscape()

    await wrapper.unmount()
    vi.unstubAllGlobals()
  })

  it('tracks a click on another offer of the menu', async () => {
    vi.stubGlobal('visualViewport', new EventTarget())
    const offer = (price: number) => ({
      price,
      currency: 'EUR',
      datasourceName: `Merchant ${price}`,
      url: `https://shop.example/${price}`,
      affiliationToken: `tok-${price}`,
      condition: 'NEW',
    })
    const wrapper = await mountComponent(
      {
        ...baseProduct,
        gtin: 1234567890123,
        offers: {
          offersCount: 2,
          bestNewOffer: offer(80),
          offersByCondition: { NEW: [offer(80), offer(95)] },
        },
      } as unknown as ProductCardDto,
      { attachTo: document.body }
    )

    await wrapper.get('.product-price-rows__more-btn').trigger('click')
    await vi.waitFor(() =>
      expect(
        document.querySelector('.product-price-rows__menu-item')
      ).not.toBeNull()
    )
    document
      .querySelector<HTMLElement>('.product-price-rows__menu-item')!
      .click()

    expect(trackAffiliateClickMock).toHaveBeenCalledWith(
      expect.objectContaining({
        token: 'tok-95',
        placement: 'price-row-alternative',
        merchantName: 'Merchant 95',
      })
    )

    await wrapper.unmount()
    vi.unstubAllGlobals()
  })

  // GOU-5763
  describe('of a line', () => {
    const line = {
      offersCount: 60,
      bestPrice: {
        condition: 'OCCASION',
        price: 424.98,
        currency: 'EUR',
        fullSlug: '/smartphones/2-s25-bleu',
      },
      newPrice: {
        condition: 'NEW',
        price: 649,
        currency: 'EUR',
        fullSlug: '/smartphones/1-s25-noir',
      },
      usedPrice: {
        condition: 'OCCASION',
        price: 424.98,
        currency: 'EUR',
        fullSlug: '/smartphones/2-s25-bleu',
      },
      colors: [
        {
          gtin: '1',
          color: 'BLACK',
          label: 'Noir',
          fullSlug: '/smartphones/1-s25-noir',
        },
        {
          gtin: '2',
          color: 'BLUE',
          label: 'Bleu',
          fullSlug: '/smartphones/2-s25-bleu',
        },
      ],
    } satisfies ProductLineDto
    const product = {
      ...baseProduct,
      names: { cardName: 'Samsung Galaxy S25 128 Go' },
      offers: {
        offersCount: 3,
        bestNewOffer: {
          price: 700,
          currency: 'EUR',
          datasourceName: 'fnac.com',
          url: '/contrib/tok',
        },
        line,
      },
    } as ProductCardDto

    it('shows the prices of the line, each leading to the page that has it', async () => {
      const wrapper = await mountComponent(product)

      const links = wrapper.findAll('a')
      expect(links.map(link => link.attributes('href'))).toEqual([
        '/smartphones/1-s25-noir',
        '/smartphones/2-s25-bleu',
      ])
      expect(links[1]!.attributes('target')).toBeUndefined()
      expect(
        links[1]!.attributes('aria-label')!.replace(/[\u00a0\u202f]/g, ' ')
      ).toBe('Samsung Galaxy S25 128 Go, Occasion : dès 424,98 €')
      expect(links[1]!.text()).toMatch(/^dès\s*424,98/)
      expect(wrapper.text()).not.toContain('700')
      expect(wrapper.text()).not.toContain('fnac.com')
      expect(wrapper.get('.product-price-rows__count').text()).toBe('60 offres')
    })

    it('shows on one row the price that the list sorts', async () => {
      const wrapper = await mountComponent(product, { limit: 1 })

      const links = wrapper.findAll('a')
      expect(links).toHaveLength(1)
      expect(links[0]!.attributes('href')).toBe('/smartphones/2-s25-bleu')
      expect(wrapper.get('.product-price-rows__label').text()).toBe('Occasion')
    })

    it('shows the offers of the page without a line', async () => {
      const wrapper = await mountComponent({
        ...product,
        offers: { ...product.offers, line: undefined },
      })

      expect(wrapper.get('a').attributes('href')).toBe('/contrib/tok')
      expect(wrapper.find('.product-price-rows__count').exists()).toBe(false)
    })
  })
})
