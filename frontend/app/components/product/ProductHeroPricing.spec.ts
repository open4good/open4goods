import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it, vi } from 'vitest'
import { createI18n } from 'vue-i18n'
import { defineComponent, h } from 'vue'
import type { ProductDto } from '~~/shared/api-client'
import frFR from '~~/i18n/locales/fr-FR.json'
import ProductHeroPricing from './ProductHeroPricing.vue'
import {
  AFFILIATE_LINK_REFERRER_POLICY,
  AFFILIATE_LINK_REL,
} from '~/utils/_product-pricing'

interface MockPriceTrend {
  trend: string
  variation: number
  period?: number
  lastPriceDatasourceName?: string
}

vi.mock('vuetify', async () => {
  const actual = await vi.importActual<typeof import('vuetify')>('vuetify')
  return {
    ...actual,
    useDisplay: () => ({
      mdAndDown: { value: false },
      smAndDown: { value: false },
      mobile: { value: false },
    }),
  }
})

vi.mock('~/composables/useProductPriceTrend', async () => {
  const actual = await vi.importActual<
    typeof import('~/composables/useProductPriceTrend')
  >('~/composables/useProductPriceTrend')
  return {
    ...actual,
    useProductPriceTrend: () => ({
      resolveShownTrend: actual.resolveShownTrend,
      resolvePriceTrendLabel: (trend: MockPriceTrend | null) =>
        !trend
          ? null
          : trend.trend === 'PRICE_INCREASE'
            ? `Price increase of ${trend.variation}`
            : trend.trend === 'PRICE_DECREASE'
              ? `Price drop of ${Math.abs(trend.variation)}`
              : 'Price unchanged',
      resolvePriceTrendTone: (trend: MockPriceTrend | null) =>
        trend?.trend === 'PRICE_INCREASE'
          ? 'increase'
          : trend?.trend === 'PRICE_DECREASE'
            ? 'decrease'
            : 'stable',
      resolveTrendIcon: (tone: string) =>
        tone === 'increase'
          ? 'mdi-trending-up'
          : tone === 'decrease'
            ? 'mdi-trending-down'
            : 'mdi-trending-neutral',
      formatTrendTooltip: (trend: MockPriceTrend | null) =>
        trend
          ? `Deviation of ${Math.abs(trend.variation)} over ${trend.period}`
          : null,
    }),
  }
})

describe('ProductHeroPricing', () => {
  // The app ships fr-FR only: each case picks the labels fed to that locale.
  const labels = {
    english: {
      product: {
        amazonSearch: {
          label: 'Search on Amazon',
          disclosure:
            'As an Amazon Associate I earn from qualifying purchases.',
        },
        hero: {
          bestPriceTitle: 'Best price',
          buyBox: { atMerchant: 'at {merchant}' },
          viewSingleOffer: 'View the offer',
          viewOffersCount: 'View the {count} offers',
          offersCountLabel: '{count} offers',
          offerConditions: {
            occasion: 'Second-hand',
            new: 'New',
          },
          noOffers: {
            new: 'No new offers yet!',
            occasion: 'No second-hand offers yet!',
          },
          noOffersUnified: 'No offers available right now',
          moreOffersBadge:
            '+{count} more offer below | +{count} more offers below',
          alternativeOffers: {
            label: 'All offers',
            placeholder: 'Select another offer',
            unknownMerchant: 'Unknown merchant',
          },
          trendTooltip: 'Deviation of {deviation} over {period}',
          trendPeriodDays: '{count} day | {count} days',
          trendPeriodHours: '{count} hour | {count} hours',
          trendPeriodMinutes: '{count} minute | {count} minutes',
        },
        price: {
          trend: {
            decrease: 'Price drop of {amount}',
            increase: 'Price increase of {amount}',
            stable: 'Price unchanged',
          },
        },
      },
    },
    french: {
      product: {
        amazonSearch: {
          label: 'Rechercher sur Amazon',
          disclosure:
            'En tant que Partenaire Amazon, je réalise un bénéfice sur les achats remplissant les conditions requises.',
        },
        hero: {
          bestPriceTitle: 'Meilleur prix',
          viewSingleOffer: "Voir l'offre",
          viewOffersCount: 'Voir les {count} offres',
          offersCountLabel: '{count} offres',
          offerConditions: {
            occasion: 'Occasion',
            new: 'Neuf',
          },
          noOffers: {
            new: 'Aucune offre neuve',
            occasion: 'Aucune offre occasion',
          },
          noOffersUnified: 'Aucune offre disponible',
          moreOffersBadge:
            '+{count} autre offre ci-dessous | +{count} autres offres ci-dessous',
          alternativeOffers: {
            label: 'Toutes les offres',
            placeholder: 'Choisir une autre offre',
            unknownMerchant: 'Marchand inconnu',
          },
          trendTooltip: 'Ecart de {deviation} sur {period}',
          trendPeriodDays: '{count} jour | {count} jours',
          trendPeriodHours: '{count} heure | {count} heures',
          trendPeriodMinutes: '{count} minute | {count} minutes',
        },
        price: {
          condition: frFR.product.price.condition,
          trend: {
            decrease: 'Baisse de prix de {amount}',
            increase: 'Hausse de prix de {amount}',
            stable: 'Prix stable',
          },
        },
      },
    },
  }

  const createWrapper = async (
    offers: NonNullable<ProductDto['offers']>,
    language: keyof typeof labels = 'english'
  ) => {
    const i18n = createI18n<object, string>({
      legacy: false,
      locale: 'fr-FR',
      messages: { 'fr-FR': labels[language] },
    })

    return mountSuspended(ProductHeroPricing, {
      props: {
        product: {
          offers,
        } as ProductDto,
      },
      global: {
        plugins: [i18n],
        stubs: {
          NuxtLink: defineComponent({
            name: 'NuxtLinkStub',
            props: { to: { type: [String, Object], required: true } },
            setup(props, { slots, attrs }) {
              return () =>
                h(
                  'a',
                  {
                    class: ['nuxt-link-stub', attrs.class],
                    href: typeof props.to === 'string' ? props.to : '#',
                    target: attrs.target as string | undefined,
                    rel: attrs.rel as string | undefined,
                  },
                  slots.default?.()
                )
            },
          }),
          ClientOnly: defineComponent({
            name: 'ClientOnlyStub',
            setup(_, { slots }) {
              return () =>
                h('div', { class: 'client-only-stub' }, slots.default?.())
            },
          }),
          'v-btn': defineComponent({
            name: 'VBtnStub',
            setup(_, { slots, attrs }) {
              return () =>
                h(
                  'button',
                  {
                    class: ['v-btn-stub', attrs.class],
                    type: 'button',
                    onClick: attrs.onClick as
                      ((event: MouseEvent) => void) | undefined,
                  },
                  slots.default?.()
                )
            },
          }),
          'v-icon': defineComponent({
            name: 'VIconStub',
            props: { icon: { type: String, default: '' } },
            setup(props) {
              return () => h('span', { class: 'v-icon-stub' }, props.icon)
            },
          }),
          'v-tooltip': defineComponent({
            name: 'VTooltipStub',
            props: { text: { type: String, default: '' } },
            setup(_, { slots }) {
              return () =>
                h('div', { class: 'v-tooltip-stub' }, [
                  slots.activator
                    ? slots.activator({ props: {} })
                    : slots.default?.(),
                ])
            },
          }),
        },
      },
    })
  }

  it('renders both condition panels with price and merchant', async () => {
    const wrapper = await createWrapper({
      offersCount: 3,
      bestPrice: {
        price: 799,
        currency: 'EUR',
        datasourceName: 'Shop',
        url: 'https://shop.example',
        favicon: 'https://shop.example/favicon.ico',
        condition: 'NEW',
        offerName: 'Shop offer',
      },
      bestOccasionOffer: {
        price: 649,
        currency: 'EUR',
        datasourceName: 'Merchant U',
        url: 'https://merchant-u.example',
        favicon: 'https://merchant-u.example/favicon.ico',
        condition: 'OCCASION',
        offerName: 'Used offer',
      },
      bestNewOffer: {
        price: 799,
        currency: 'EUR',
        datasourceName: 'Shop',
        url: 'https://shop.example',
        favicon: 'https://shop.example/favicon.ico',
        condition: 'NEW',
        offerName: 'Shop offer',
      },
      occasionTrend: {
        trend: 'PRICE_INCREASE',
        variation: 5,
        period: 86400000,
        // Compared with another merchant: not the shown offer's trend
        lastPriceDatasourceName: 'Other shop',
      },
      newTrend: {
        trend: 'PRICE_DECREASE',
        variation: -10,
        period: 3600000,
        lastPriceDatasourceName: 'Shop',
      },
    })

    const panels = wrapper.findAll('.product-buy-box')
    expect(panels).toHaveLength(2)
    expect(panels[0]?.text()).toContain('Second-hand')
    expect(panels[0]?.text()).toContain('649')
    expect(panels[0]?.text()).not.toContain('Price increase')
    expect(panels[1]?.text()).toContain('New')
    expect(panels[1]?.text()).toContain('799')
    expect(panels[1]?.text()).toContain('Price drop of 10')

    await wrapper.unmount()
  })

  // GOU-4562: new at 500 EUR, occasion at 300 EUR. The panel open by default is
  // the first one: the headline offer of front-api, also described by the
  // JSON-LD and the Google CSS input.
  it('opens the panel of the headline offer computed by front-api', async () => {
    const newOffer = {
      price: 500,
      currency: 'EUR',
      datasourceName: 'darty.com',
      url: '/contrib/new',
      condition: 'NEW',
    }
    const occasion = {
      price: 300,
      currency: 'EUR',
      datasourceName: 'backmarket.fr',
      url: '/contrib/occasion',
      condition: 'OCCASION',
    }
    const wrapper = await createWrapper({
      offersCount: 3,
      bestPrice: occasion,
      bestNewOffer: newOffer,
      bestOccasionOffer: occasion,
      headlineOffer: occasion,
      offersByCondition: {
        NEW: [newOffer],
        OCCASION: [occasion, { ...occasion, price: 340, url: '/contrib/o2' }],
      },
    } as unknown as NonNullable<ProductDto['offers']>)

    const panels = wrapper.findAll('.product-buy-box')
    expect(panels).toHaveLength(2)
    // The first panel is the one open by default (activeTab).
    expect(panels[0]?.text()).toContain('Second-hand')
    expect(panels[0]?.text()).toContain('300')
    expect(panels[1]?.text()).toContain('500')

    await wrapper.unmount()
  })

  it('shows a page served under both second-hand states once (GOU-4580)', async () => {
    const used = {
      price: 300,
      currency: 'EUR',
      datasourceName: 'backmarket.fr',
      url: 'https://shop.example/1',
      condition: 'OCCASION',
    }
    const wrapper = await createWrapper(
      {
        offersCount: 2,
        bestPrice: used,
        bestOccasionOffer: used,
        headlineOffer: used,
        offersByCondition: {
          OCCASION: [used],
          REFURBISHED: [{ ...used, condition: 'REFURBISHED' }],
        },
      } as unknown as NonNullable<ProductDto['offers']>,
      'french'
    )

    expect(wrapper.findAll('.product-buy-box__offer-name')).toHaveLength(0)
    expect(wrapper.get('.product-buy-box__head').text()).toContain('1 offre')
    expect(wrapper.text()).not.toContain('2 offres')

    await wrapper.unmount()
  })

  it('gathers occasion and refurbished offers in one panel and names the state of each (GOU-4579)', async () => {
    const offer = (
      price: number,
      condition: string,
      datasourceName: string
    ) => ({
      price,
      currency: 'EUR',
      datasourceName,
      url: `https://shop.example/${price}`,
      condition,
    })
    const refurbished = offer(300, 'REFURBISHED', 'backmarket.fr')
    const newOffer = offer(500, 'NEW', 'darty.com')
    const wrapper = await createWrapper(
      {
        offersCount: 4,
        bestPrice: refurbished,
        bestNewOffer: newOffer,
        bestOccasionOffer: refurbished,
        headlineOffer: refurbished,
        offersByCondition: {
          NEW: [newOffer],
          OCCASION: [offer(320, 'OCCASION', 'fnac.com')],
          REFURBISHED: [
            refurbished,
            offer(310, 'REFURBISHED', 'certideal.com'),
          ],
        },
      } as unknown as NonNullable<ProductDto['offers']>,
      'french'
    )

    const [occasionPanel, newPanel] = wrapper.findAll('.product-buy-box')
    expect(wrapper.findAll('.v-tab').map(tab => tab.text())).toEqual([
      expect.stringContaining('Occasion'),
      expect.stringContaining('Neuf'),
    ])
    const head = occasionPanel?.get('.product-buy-box__head').text()
    expect(head).toContain('Reconditionné')
    expect(head).toContain('3 offres')
    expect(head).not.toContain('Occasion')
    // Cheapest first across both conditions, and the state where it differs.
    expect(
      occasionPanel
        ?.findAll('.product-buy-box__offer-name')
        .map(row => row.text())
    ).toEqual(['certideal.com', 'fnac.com · Occasion'])
    expect(newPanel?.get('.product-buy-box__head').text()).toContain('Neuf')
    expect(newPanel?.text()).not.toContain('backmarket.fr')

    await wrapper.unmount()
  })

  it('puts the new offer first when front-api says it is the headline offer', async () => {
    const newOffer = {
      price: 500,
      currency: 'EUR',
      datasourceName: 'darty.com',
      url: '/contrib/new',
      condition: 'NEW',
    }
    const occasion = { ...newOffer, price: 300, condition: 'OCCASION' }
    const wrapper = await createWrapper({
      offersCount: 2,
      bestPrice: occasion,
      bestNewOffer: newOffer,
      bestOccasionOffer: occasion,
      headlineOffer: newOffer,
    } as unknown as NonNullable<ProductDto['offers']>)

    const panels = wrapper.findAll('.product-buy-box')
    expect(panels[0]?.text()).toContain('New')
    expect(panels[0]?.text()).toContain('500')

    await wrapper.unmount()
  })

  it('collapses empty condition panels and renders only the one with offers', async () => {
    const wrapper = await createWrapper({
      offersCount: 1,
      bestPrice: {
        price: 649,
        currency: 'EUR',
        datasourceName: 'Merchant U',
        url: 'https://merchant-u.example',
        favicon: 'https://merchant-u.example/favicon.ico',
        condition: 'OCCASION',
        offerName: 'Used offer',
      },
      bestOccasionOffer: {
        price: 649,
        currency: 'EUR',
        datasourceName: 'Merchant U',
        url: 'https://merchant-u.example',
        favicon: 'https://merchant-u.example/favicon.ico',
        condition: 'OCCASION',
        offerName: 'Used offer',
      },
      occasionTrend: {
        trend: 'PRICE_STABLE',
        variation: 0,
      },
    })

    const panels = wrapper.findAll('.product-buy-box')
    expect(panels).toHaveLength(1)
    expect(panels[0]?.text()).toContain('649')
    expect(panels[0]?.text()).toContain('Second-hand')

    await wrapper.unmount()
  })

  it('excludes the best offer from the alternatives list and renders alternatives as clickable rows', async () => {
    const wrapper = await createWrapper({
      offersCount: 3,
      bestPrice: {
        price: 799,
        currency: 'EUR',
        datasourceName: 'Shop',
        url: 'https://shop.example',
        favicon: 'https://shop.example/favicon.ico',
        condition: 'NEW',
        offerName: 'Shop offer',
      },
      bestNewOffer: {
        price: 799,
        currency: 'EUR',
        datasourceName: 'Shop',
        url: 'https://shop.example',
        favicon: 'https://shop.example/favicon.ico',
        condition: 'NEW',
        offerName: 'Shop offer',
      },
      offersByCondition: {
        NEW: [
          {
            price: 799,
            currency: 'EUR',
            datasourceName: 'Shop',
            url: 'https://shop.example',
            favicon: 'https://shop.example/favicon.ico',
            condition: 'NEW',
            offerName: 'Shop offer',
          },
          {
            price: 829,
            currency: 'EUR',
            datasourceName: 'MegaStore',
            url: 'https://megastore.example',
            favicon: 'https://megastore.example/favicon.ico',
            condition: 'NEW',
            offerName: 'MegaStore offer',
          },
        ],
      },
    })

    const alternatives = wrapper.findAll('.product-buy-box__offer')

    expect(alternatives).toHaveLength(1)
    expect(alternatives[0]?.text()).toContain('MegaStore')
    // Best merchant must not be duplicated inside the alternatives list
    expect(alternatives[0]?.text()).not.toContain('Shop')

    await wrapper.unmount()
  })

  it('hides the alternatives list entirely when only the best offer exists', async () => {
    const wrapper = await createWrapper({
      offersCount: 1,
      bestPrice: {
        price: 799,
        currency: 'EUR',
        datasourceName: 'Shop',
        url: 'https://shop.example',
        favicon: 'https://shop.example/favicon.ico',
        condition: 'NEW',
        offerName: 'Shop offer',
      },
      bestNewOffer: {
        price: 799,
        currency: 'EUR',
        datasourceName: 'Shop',
        url: 'https://shop.example',
        favicon: 'https://shop.example/favicon.ico',
        condition: 'NEW',
        offerName: 'Shop offer',
      },
      offersByCondition: {
        NEW: [
          {
            price: 799,
            currency: 'EUR',
            datasourceName: 'Shop',
            url: 'https://shop.example',
            favicon: 'https://shop.example/favicon.ico',
            condition: 'NEW',
            offerName: 'Shop offer',
          },
        ],
      },
    })

    expect(wrapper.find('.product-buy-box__offers').exists()).toBe(false)

    await wrapper.unmount()
  })

  it('renders unified empty state when no condition has offers', async () => {
    const wrapper = await createWrapper({
      offersCount: 0,
    })

    expect(wrapper.find('.product-hero__pricing-empty').exists()).toBe(true)
    expect(wrapper.findAll('.product-buy-box')).toHaveLength(0)

    await wrapper.unmount()
  })

  it('shows the Amazon search link and its disclosure when there is no offer (GOU-1396)', async () => {
    const wrapper = await createWrapper(
      {
        offersCount: 0,
        amazonSearchLink: '/contrib/amazon-token',
      },
      'french'
    )

    const link = wrapper.find('.product-amazon-search__link')
    expect(link.exists()).toBe(true)
    expect(link.text()).toBe('Rechercher sur Amazon')
    expect(link.attributes('href')).toBe('/contrib/amazon-token')
    expect(link.attributes('target')).toBe('_blank')
    expect(link.attributes('rel')).toBe(AFFILIATE_LINK_REL)
    expect(link.attributes('rel')).toContain('sponsored nofollow')
    expect(link.attributes('referrerpolicy')).toBe(
      AFFILIATE_LINK_REFERRER_POLICY
    )
    expect(link.find('img').exists()).toBe(false)
    expect(wrapper.find('.product-amazon-search__disclosure').text()).toBe(
      'En tant que Partenaire Amazon, je réalise un bénéfice sur les achats remplissant les conditions requises.'
    )

    await wrapper.unmount()
  })

  it('never shows the Amazon search link next to an offer', async () => {
    const wrapper = await createWrapper({
      offersCount: 1,
      amazonSearchLink: '/contrib/amazon-token',
      bestPrice: {
        price: 799,
        currency: 'EUR',
        datasourceName: 'Shop',
        url: 'https://shop.example',
        condition: 'NEW',
      },
      bestNewOffer: {
        price: 799,
        currency: 'EUR',
        datasourceName: 'Shop',
        url: 'https://shop.example',
        condition: 'NEW',
      },
    })

    expect(wrapper.findAll('.product-buy-box')).toHaveLength(1)
    expect(wrapper.find('.product-amazon-search').exists()).toBe(false)

    await wrapper.unmount()
  })

  it('shows no Amazon search link without one from the API', async () => {
    const wrapper = await createWrapper({ offersCount: 0 })

    expect(wrapper.find('.product-hero__pricing-empty').exists()).toBe(true)
    expect(wrapper.find('.product-amazon-search').exists()).toBe(false)

    await wrapper.unmount()
  })

  it('formats prices with the active Nuxt locale during hydration', async () => {
    const wrapper = await createWrapper(
      {
        offersCount: 1,
        bestPrice: {
          price: 1234.5,
          currency: 'EUR',
          datasourceName: 'Shop',
          url: 'https://shop.example',
          favicon: 'https://shop.example/favicon.ico',
          condition: 'NEW',
          offerName: 'Shop offer',
        },
        bestNewOffer: {
          price: 1234.5,
          currency: 'EUR',
          datasourceName: 'Shop',
          url: 'https://shop.example',
          favicon: 'https://shop.example/favicon.ico',
          condition: 'NEW',
          offerName: 'Shop offer',
        },
      },
      'french'
    )

    expect(wrapper.text()).toContain('1\u202f234,5')

    await wrapper.unmount()
  })

  it('links the merchant panel to the affiliation redirect with sponsored rel when a token exists', async () => {
    const wrapper = await createWrapper({
      offersCount: 1,
      bestPrice: {
        price: 799,
        currency: 'EUR',
        datasourceName: 'Shop',
        url: 'https://shop.example',
        favicon: 'https://shop.example/favicon.ico',
        condition: 'NEW',
        offerName: 'Shop offer',
        affiliationToken: 'tok-abc',
      },
      bestNewOffer: {
        price: 799,
        currency: 'EUR',
        datasourceName: 'Shop',
        url: 'https://shop.example',
        favicon: 'https://shop.example/favicon.ico',
        condition: 'NEW',
        offerName: 'Shop offer',
        affiliationToken: 'tok-abc',
      },
    })

    const link = wrapper.find('[data-test="product-buy-cta"]')
    expect(link.attributes('href')).toBe('/contrib/tok-abc')
    expect(link.attributes('rel')).toBe(AFFILIATE_LINK_REL)
    expect(link.attributes('rel')).not.toContain('noreferrer')
    expect(link.attributes('referrerpolicy')).toBe(
      AFFILIATE_LINK_REFERRER_POLICY
    )
    expect(link.attributes('target')).toBe('_blank')

    await wrapper.unmount()
  })

  it('shows no responsible-choice badge for second-hand offers', async () => {
    const wrapper = await createWrapper({
      offersCount: 1,
      bestPrice: {
        price: 649,
        currency: 'EUR',
        datasourceName: 'Merchant U',
        url: 'https://merchant-u.example',
        favicon: 'https://merchant-u.example/favicon.ico',
        condition: 'OCCASION',
        offerName: 'Used offer',
      },
      bestOccasionOffer: {
        price: 649,
        currency: 'EUR',
        datasourceName: 'Merchant U',
        url: 'https://merchant-u.example',
        favicon: 'https://merchant-u.example/favicon.ico',
        condition: 'OCCASION',
        offerName: 'Used offer',
      },
    })

    expect(wrapper.text()).not.toContain('Responsible choice')
    expect(wrapper.text()).not.toContain('Meilleur choix responsable')

    await wrapper.unmount()
  })

  it('renders the merchant name whole and breaks it between words only', async () => {
    const wrapper = await createWrapper({
      offersCount: 1,
      bestPrice: {
        price: 1280.53,
        currency: 'EUR',
        datasourceName: 'Carrefour - marketplace',
        url: 'https://carrefour.example',
        condition: 'NEW',
        offerName: 'Carrefour offer',
      },
      bestNewOffer: {
        price: 1280.53,
        currency: 'EUR',
        datasourceName: 'Carrefour - marketplace',
        url: 'https://carrefour.example',
        condition: 'NEW',
        offerName: 'Carrefour offer',
      },
    })

    expect(wrapper.get('.product-buy-box__merchant').text()).toContain(
      'Carrefour - marketplace'
    )

    // Layout is not computed in jsdom: guard the CSS that keeps words whole.
    // `overflow-wrap: anywhere` broke the name letter by letter at 1440px.
    const source = (await import('./ProductBuyBox.vue?raw')).default as string
    const rule = (selector: string) =>
      source.match(new RegExp(`\\n\\${selector} \\{([^}]*)\\}`))?.[1] ?? ''
    expect(rule('.product-buy-box__merchant')).toContain(
      'overflow-wrap: break-word'
    )
    expect(source).not.toContain('overflow-wrap: anywhere')

    await wrapper.unmount()
  })

  it.each([
    [
      'unknown quantity',
      { timeStamp: Date.UTC(2026, 11, 23, 23, 5), shippingTimeDays: 1 },
      [
        'Disponibilité à vérifier chez le marchand',
        'Livrée sous 1 jour',
        'Prix relevé le 24 déc. à 00:05',
      ],
      'Meilleur prix',
    ],
    [
      'no stock',
      { timeStamp: Date.UTC(2026, 11, 23, 23, 5), quantityInStock: 0 },
      ['Prix relevé le 24 déc. à 00:05'],
      'Offre en rupture de stock',
    ],
    ['stock and nothing else', { quantityInStock: 2 }, [], 'Meilleur prix'],
    [
      'found under another barcode (GOU-5504)',
      { quantityInStock: 2, twinGtin: '4000000000002' },
      ['Meilleur prix sous un autre code-barres'],
      'Meilleur prix',
    ],
    [
      'merchant of another country (GOU-5348)',
      { shippingCost: 0, shippingTimeDays: 1, homeMarket: 'FR' },
      [
        'Disponibilité à vérifier chez le marchand',
        'Marchand situé dans un autre pays',
      ],
      'Meilleur prix',
    ],
    [
      'import date of the network (GOU-5190)',
      {
        timeStamp: Date.UTC(2026, 11, 24, 10, 0),
        importedAt: Date.UTC(2026, 11, 23, 23, 5),
        quantityInStock: 2,
      },
      ['Prix relevé le 24 déc. à 00:05'],
      'Meilleur prix',
    ],
    [
      'unknown import date',
      {
        timeStamp: Date.UTC(2026, 11, 23, 23, 5),
        importedAt: null,
        quantityInStock: 2,
      },
      ['Prix relevé le 24 déc. à 00:05'],
      'Meilleur prix',
    ],
  ])(
    'writes what is known of the offer: %s (GOU-5032)',
    async (_, fields, expected, title) => {
      const wrapper = await mountSuspended(ProductHeroPricing, {
        props: {
          product: {
            gtin: '6978965500146',
            offers: {
              bestNewOffer: {
                price: 799,
                currency: 'EUR',
                datasourceName: 'darty.com',
                url: 'https://darty.example',
                condition: 'NEW',
                ...fields,
              },
            },
          } as unknown as ProductDto,
        },
        global: {
          plugins: [
            createI18n<object, string>({
              legacy: false,
              locale: 'fr-FR',
              messages: { 'fr-FR': frFR },
            }),
          ],
        },
      })

      expect(
        wrapper.findAll('.product-offer-mentions span').map(span => span.text())
      ).toEqual(expected)
      expect(wrapper.find('.product-offer-mentions').exists()).toBe(
        expected.length > 0
      )
      expect(wrapper.get('.product-buy-box__head').text()).toContain(title)

      const report = wrapper.get('.product-offer-report')
      expect(report.attributes('rel')).toBe('nofollow')
      const url = new URL(report.attributes('href')!, 'https://nudger.fr')
      expect(url.pathname).toBe('/contact')
      expect(url.searchParams.get('subject')).toBe(
        'Erreur sur une offre : 6978965500146 chez darty.com'
      )
      await wrapper.unmount()
    }
  )
})
