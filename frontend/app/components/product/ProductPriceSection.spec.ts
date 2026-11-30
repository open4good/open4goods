import { mountSuspended } from '@nuxt/test-utils/runtime'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h } from 'vue'
import { createI18n } from 'vue-i18n'
import type { CommercialEvent, ProductDto } from '~~/shared/api-client'
import ProductPriceSection from './ProductPriceSection.vue'
import {
  AFFILIATE_LINK_REFERRER_POLICY,
  AFFILIATE_LINK_REL,
} from '~/utils/_product-pricing'

vi.mock('vue-echarts', () => ({
  default: defineComponent({
    name: 'VueECharts',
    props: { option: { type: Object, default: () => ({}) } },
    setup(props, { slots }) {
      return () =>
        h(
          'div',
          {
            class: 'echart-stub',
            'data-option': JSON.stringify(props.option ?? {}),
          },
          slots.default?.()
        )
    },
  }),
}))

const i18nMessages = {
  'fr-FR': {
    product: {
      amazonSearch: {
        label: 'Rechercher sur Amazon',
        disclosure:
          'En tant que Partenaire Amazon, je réalise un bénéfice sur les achats remplissant les conditions requises.',
      },
      price: {
        title: 'Prix et évolution',
        subtitle: 'Suivez l’évolution des prix et comparez les offres.',
        newOffers: 'Offres neuves',
        occasionOffers: "Offres d'occasion",
        trend: {
          decrease: 'Baisse de {amount} chez {merchant}',
          increase: 'Hausse de {amount} chez {merchant}',
          stable: 'Prix stable chez {merchant}',
        },
        noOccasionHistory: "Pas d'historique pour les offres d'occasion.",
        offerList: 'Liste des offres',
        metrics: {
          bestOffer: 'Meilleure offre',
          unknownSource: 'Source inconnue',
          lowest: 'Prix le plus bas',
          average: 'Prix moyen',
          highest: 'Prix le plus haut',
          viewOffer: "Ouvrir l'offre chez {source}",
        },
        events: {
          toggleLabel: 'Afficher les offres commerciales',
          detailsTitle: 'Événement commercial',
          clearSelection: 'Effacer la sélection',
          dateLabel: 'Dates :',
          dateRange: '{start} au {end}',
          singleDay: '{date}',
          untitled: 'Événement commercial',
        },
        noHistory:
          "L'historique des prix n'est pas encore disponible pour ce produit.",
        noOffersBanner: "Pas d'offres actuellement !",
        noOffers: {
          new: "Pas d'offres neuves actuellement",
          occasion: "Pas d'offres d'occasion actuellement",
        },
        lastKnownPrice: 'Dernier prix relevé : {price} le {date}',
        competition: {
          title: 'Niveau de concurrence',
          count: '{count} offres',
          low: 'Concurrence faible !',
          lowDescription:
            'Peu d’offres disponibles, la comparaison est limitée.',
          correct: 'Concurrence correcte !',
          correctDescription: 'Assez d’offres pour comparer en toute sérénité.',
          super: 'Super concurrence !',
          superDescription:
            'Beaucoup d’offres pour décrocher le meilleur prix.',
        },
        headers: {
          source: 'Source',
          offer: 'Offre',
          price: 'Prix',
          condition: 'État',
          updated: 'Mise à jour',
        },
        condition: {
          new: 'Neuf',
          occasion: 'Occasion',
          used: 'Occasion',
          refurbished: 'Reconditionné',
          unknown: 'Inconnu',
        },
      },
    },
  },
  'en-US': {
    product: {
      price: {
        title: 'Prices and trends',
        subtitle: 'Track price evolution and compare offers.',
        newOffers: 'New offers',
        occasionOffers: 'Second-hand offers',
        trend: {
          decrease: 'Price drop of {amount}',
          increase: 'Price increase of {amount}',
          stable: 'Price unchanged',
        },
        noOccasionHistory: 'No history for second-hand offers.',
        offerList: 'Offer list',
        metrics: {
          bestOffer: 'Best offer',
          unknownSource: 'Unknown source',
          lowest: 'Lowest price',
          average: 'Average price',
          highest: 'Highest price',
          viewOffer: 'Open offer from {source}',
        },
        events: {
          toggleLabel: 'Show commercial offers',
          detailsTitle: 'Commercial event',
          clearSelection: 'Clear selection',
          dateLabel: 'Dates:',
          dateRange: '{start} to {end}',
          singleDay: '{date}',
          untitled: 'Commercial event',
        },
        competition: {
          title: 'Competition level',
          count: '{count} offers',
          low: 'Low competition!',
          lowDescription: 'Few offers available, limited comparison.',
          correct: 'Healthy competition!',
          correctDescription: 'Enough offers to compare with confidence.',
          super: 'Super competition!',
          superDescription: 'Plenty of offers to secure the best price.',
        },
        headers: {
          source: 'Source',
          offer: 'Offer',
          price: 'Price',
          condition: 'Condition',
          updated: 'Updated',
        },
        condition: {
          new: 'New',
          occasion: 'Second-hand',
          used: 'Second-hand',
          refurbished: 'Refurbished',
          unknown: 'Unknown',
        },
      },
    },
  },
}

describe('ProductPriceSection', () => {
  const baseOffers: NonNullable<ProductDto['offers']> = {
    offersCount: 3,
    hasOccasions: true,
    bestPrice: {
      datasourceName: 'Merchant B',
      price: 799,
      currency: 'EUR',
      url: 'https://merchant-b.example',
      compensation: 2.5,
      affiliationToken: 'shared-token',
    },
    bestNewOffer: {
      datasourceName: 'Merchant B',
      price: 799,
      currency: 'EUR',
      url: 'https://merchant-b.example',
      compensation: 2.5,
      affiliationToken: 'abc123',
      favicon: 'https://merchant-b.example/icon.png',
    },
    bestOccasionOffer: {
      datasourceName: 'Merchant U',
      price: 649,
      currency: 'EUR',
      url: 'https://merchant-u.example',
      compensation: 1.5,
      condition: 'OCCASION',
      affiliationToken: 'def456',
      favicon: 'https://merchant-u.example/icon.png',
    },
    offersByCondition: {
      NEW: [
        {
          datasourceName: 'Merchant C',
          offerName: 'Offer C',
          price: 899,
          currency: 'EUR',
          condition: 'NEW',
          timeStamp: Date.UTC(2024, 5, 10),
          url: 'https://merchant-c.example',
          favicon: 'https://merchant-c.example/icon.png',
        },
        {
          datasourceName: 'Merchant B',
          offerName: 'Offer B',
          price: 799,
          currency: 'EUR',
          condition: 'NEW',
          timeStamp: Date.UTC(2024, 5, 8),
          url: 'https://merchant-b.example',
          favicon: 'https://merchant-b.example/icon.png',
        },
      ],
      OCCASION: [
        {
          datasourceName: 'Merchant U',
          offerName: 'Offer U',
          price: 649,
          currency: 'EUR',
          condition: 'OCCASION',
          timeStamp: Date.UTC(2024, 5, 6),
          url: 'https://merchant-u.example',
          favicon: 'https://merchant-u.example/icon.png',
        },
      ],
    },
    newHistory: {
      entries: [
        { timestamp: Date.UTC(2024, 3, 1), price: 949 },
        { timestamp: Date.UTC(2024, 4, 1), price: 899 },
        { timestamp: Date.UTC(2024, 5, 1), price: 799 },
      ],
    },
    occasionHistory: {
      entries: [
        { timestamp: Date.UTC(2024, 3, 20), price: 729 },
        { timestamp: Date.UTC(2024, 4, 15), price: 699 },
        { timestamp: Date.UTC(2024, 5, 1), price: 649 },
      ],
    },
    newTrend: {
      trend: 'PRICE_DECREASE',
      variation: -50,
      lastPriceDatasourceName: 'Merchant B',
    },
    historyPriceGap: 120,
  }

  const commercialEvents: CommercialEvent[] = [
    {
      label: 'Summer sales',
      startDate: new Date(Date.UTC(2024, 5, 5)),
      endDate: new Date(Date.UTC(2024, 5, 12)),
    },
  ]

  beforeEach(() => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date(Date.UTC(2024, 5, 15)))
  })

  afterEach(() => {
    vi.useRealTimers()
  })

  const mountComponent = async (
    overrides?: Partial<NonNullable<ProductDto['offers']>>,
    extraProps: Record<string, unknown> = {}
  ) => {
    const i18n = createI18n({
      legacy: false,
      locale: 'fr-FR',
      fallbackLocale: 'en-US',
      messages: i18nMessages,
    })

    const offers = JSON.parse(JSON.stringify(baseOffers)) as typeof baseOffers
    Object.assign(offers, overrides)

    return mountSuspended(ProductPriceSection, {
      props: {
        offers,
        commercialEvents,
        ...extraProps,
      },
      global: {
        plugins: [[i18n]],
        components: {
          ClientOnly: defineComponent({
            name: 'ClientOnlyStub',
            setup(_, { slots }) {
              return () => slots.default?.()
            },
          }),
          NuxtLink: defineComponent({
            name: 'NuxtLinkStub',
            props: { to: { type: String, required: true } },
            setup(props, { slots }) {
              return () =>
                h(
                  'a',
                  { href: props.to, class: 'nuxt-link-stub' },
                  slots.default?.()
                )
            },
          }),
        },
      },
    })
  }

  it('renders a trend label naming the merchant of the shown offer', async () => {
    const wrapper = await mountComponent()

    const trend = wrapper.find('.product-price__trend')
    expect(trend.exists()).toBe(true)
    expect(trend.text()).toMatch(/^Baisse de .*50.* chez Merchant B$/)

    await wrapper.unmount()
  })

  it('hides a trend compared with another merchant', async () => {
    const wrapper = await mountComponent({
      newTrend: {
        trend: 'PRICE_DECREASE',
        variation: -50,
        lastPriceDatasourceName: 'Merchant A',
      },
    })

    expect(wrapper.find('.product-price__trend').exists()).toBe(false)

    await wrapper.unmount()
  })

  it('hides a trend whose merchant is unknown', async () => {
    const wrapper = await mountComponent({
      newTrend: { trend: 'PRICE_DECREASE', variation: -50 },
    })

    expect(wrapper.find('.product-price__trend').exists()).toBe(false)

    await wrapper.unmount()
  })

  it('annotates charts with commercial events', async () => {
    const wrapper = await mountComponent()

    const chart = wrapper.find('.echart-stub')
    const option = JSON.parse(chart.attributes('data-option') ?? '{}')
    const lineSeries = option?.series?.find(
      (series: { type?: string }) => series.type === 'line'
    )
    const eventSeries = option?.series?.find(
      (series: { type?: string }) => series.type === 'custom'
    )
    expect(option?.grid?.length).toBe(2)
    expect(option?.xAxis?.length).toBe(2)
    expect(eventSeries?.data?.[0]?.value?.[3]).toBe('Summer sales')
    expect(lineSeries?.type).toBe('line')
    expect(lineSeries?.showSymbol).toBe(false)
    expect(lineSeries?.smooth).toBe(true)

    await wrapper.unmount()
  })

  it('renders metrics beneath each chart', async () => {
    const wrapper = await mountComponent()

    const metrics = wrapper.findAll('.product-price__metrics')
    expect(metrics).toHaveLength(2)
    expect(metrics[0]?.text()).toMatch(/799/)
    expect(metrics[0]?.text()).toMatch(/Prix le plus bas/)
    expect(wrapper.findAll('.product-price__metrics-stat-icon')).toHaveLength(6)

    await wrapper.unmount()
  })

  it('links to the affiliation redirect when best offers have a token', async () => {
    const wrapper = await mountComponent()

    const links = wrapper.findAll('.product-price__history-cta[href]')
    expect(links.length).toBeGreaterThanOrEqual(1)
    const hrefs = links.map(link => link.attributes('href'))
    expect(hrefs).toContain('/contrib/abc123')
    links.forEach(link => {
      expect(link.attributes('rel')).toBe(AFFILIATE_LINK_REL)
      expect(link.attributes('rel')).not.toContain('noreferrer')
      expect(link.attributes('referrerpolicy')).toBe(
        AFFILIATE_LINK_REFERRER_POLICY
      )
      expect(link.attributes('target')).toBe('_blank')
    })

    await wrapper.unmount()
  })

  it('displays compact favicon sizes for best offer highlights', async () => {
    const wrapper = await mountComponent()

    const icons = wrapper.findAll('.product-price__history-cta img')
    expect(icons.length).toBeGreaterThanOrEqual(1)
    expect(icons[0]?.attributes('src')).toContain('merchant-b.example/icon.png')

    await wrapper.unmount()
  })

  it('omits best offer highlight when no best new offer is available', async () => {
    const wrapper = await mountComponent({
      bestNewOffer: undefined,
      bestOccasionOffer: undefined,
    })

    expect(wrapper.find('.product-price__history-cta').exists()).toBe(false)

    await wrapper.unmount()
  })

  it('dates the last recorded price when no offer is live', async () => {
    const wrapper = await mountComponent({
      offersCount: 0,
      hasOccasions: false,
      bestPrice: undefined,
      bestNewOffer: undefined,
      bestOccasionOffer: undefined,
      offersByCondition: {},
      newHistory: {
        // Unordered on purpose: the label must use the most recent point.
        entries: [
          { timestamp: Date.UTC(2026, 4, 8), price: 599 },
          { timestamp: Date.UTC(2026, 8, 12, 2), price: 499 },
          { timestamp: Date.UTC(2026, 6, 22), price: 579 },
        ],
      },
      occasionHistory: { entries: [] },
    })

    expect(wrapper.text()).toContain("Pas d'offres actuellement !")
    const emptyCard = wrapper
      .findAll('.text-caption')
      .find(node => node.text().startsWith('Dernier prix relevé'))
    expect(emptyCard?.text()).toMatch(
      /^Dernier prix relevé : 499[\s\u202f,0]*€ le 12 septembre 2026$/
    )

    await wrapper.unmount()
  })

  it('dates the last known price with the last offer seen, not the last price change (GOU-1699)', async () => {
    const wrapper = await mountComponent({
      offersCount: 0,
      hasOccasions: false,
      bestPrice: undefined,
      bestNewOffer: undefined,
      bestOccasionOffer: undefined,
      offersByCondition: {},
      newHistory: {
        entries: [
          { timestamp: Date.UTC(2026, 9, 5, 0, 46), price: 449 },
          { timestamp: Date.UTC(2026, 9, 6, 22, 27), price: 449.99 },
          { timestamp: Date.UTC(2026, 10, 1, 4, 54), price: 849.99 },
        ],
      },
      occasionHistory: { entries: [] },
      // The price stayed at 849.99 until the offer was last seen on 3 November.
      newLastOfferSeen: Date.UTC(2026, 10, 3, 5, 29),
    })

    const emptyCard = wrapper
      .findAll('.text-caption')
      .find(node => node.text().startsWith('Dernier prix relevé'))
    expect(emptyCard?.text()).toMatch(
      /^Dernier prix relevé : 849,99[\s\u202f]*€ le 3 novembre 2026$/
    )

    await wrapper.unmount()
  })

  const noOffer = {
    offersCount: 0,
    hasOccasions: false,
    bestPrice: undefined,
    bestNewOffer: undefined,
    bestOccasionOffer: undefined,
    offersByCondition: {},
    amazonSearchLink: '/contrib/amazon-token',
  }

  it('shows the Amazon search link when the hero pricing panel is hidden (GOU-1396)', async () => {
    const wrapper = await mountComponent(noOffer, {
      showAmazonSearchLink: true,
    })

    const link = wrapper.find('.product-amazon-search__link')
    expect(link.attributes('href')).toBe('/contrib/amazon-token')
    expect(link.attributes('rel')).toBe(AFFILIATE_LINK_REL)
    expect(link.attributes('referrerpolicy')).toBe(
      AFFILIATE_LINK_REFERRER_POLICY
    )
    expect(wrapper.text()).toContain(
      'En tant que Partenaire Amazon, je réalise un bénéfice sur les achats remplissant les conditions requises.'
    )

    await wrapper.unmount()
  })

  it('leaves the Amazon search link to the hero pricing panel by default', async () => {
    const wrapper = await mountComponent(noOffer)

    expect(wrapper.find('.product-amazon-search').exists()).toBe(false)

    await wrapper.unmount()
  })

  it('never shows the Amazon search link next to offers', async () => {
    const wrapper = await mountComponent(
      { amazonSearchLink: '/contrib/amazon-token' },
      { showAmazonSearchLink: true }
    )

    expect(wrapper.find('.product-amazon-search').exists()).toBe(false)

    await wrapper.unmount()
  })

  it('omits the last recorded price while an offer is live', async () => {
    const wrapper = await mountComponent()

    expect(wrapper.text()).not.toContain('Dernier prix relevé')

    await wrapper.unmount()
  })

  it('hides charts when history has fewer than three points', async () => {
    const wrapper = await mountComponent({
      newHistory: {
        entries: [{ timestamp: Date.UTC(2024, 4, 1), price: 899 }],
      },
      occasionHistory: {
        entries: [
          { timestamp: Date.UTC(2024, 5, 1), price: 649 },
          { timestamp: Date.UTC(2024, 4, 15), price: 699 },
        ],
      },
      bestNewOffer: undefined,
      bestOccasionOffer: undefined,
    })

    expect(wrapper.findAll('.echart-stub')).toHaveLength(0)
    expect(wrapper.find('.product-price__charts-empty-message').exists()).toBe(
      true
    )

    await wrapper.unmount()
  })

  it('does not render a low competition card for < 2 offers', async () => {
    const wrapper = await mountComponent({
      offersByCondition: {
        NEW: [
          {
            datasourceName: 'Merchant B',
            price: 799,
            currency: 'EUR',
            condition: 'NEW',
            url: 'https://merchant-b.example',
          },
        ],
      },
      offersCount: 1,
    })

    const card = wrapper.find('.product-price__competition-card')
    expect(card.exists()).toBe(false)
    await wrapper.unmount()
  })

  it('does not render a competition card for 2 offers', async () => {
    const wrapper = await mountComponent({
      offersByCondition: {
        NEW: [
          {
            datasourceName: 'Merchant A',
            price: 100,
            currency: 'EUR',
            condition: 'NEW',
          },
          {
            datasourceName: 'Merchant B',
            price: 200,
            currency: 'EUR',
            condition: 'NEW',
          },
        ],
      },
      offersCount: 2,
    })

    const card = wrapper.find('.product-price__competition-card')
    expect(card.exists()).toBe(false)
    await wrapper.unmount()
  })

  it('renders a correct competition card for 3-4 offers', async () => {
    const wrapper = await mountComponent({
      offersByCondition: {
        NEW: [
          {
            datasourceName: 'Merchant A',
            price: 100,
            currency: 'EUR',
            condition: 'NEW',
          },
          {
            datasourceName: 'Merchant B',
            price: 200,
            currency: 'EUR',
            condition: 'NEW',
          },
          {
            datasourceName: 'Merchant C',
            price: 300,
            currency: 'EUR',
            condition: 'NEW',
          },
        ],
      },
      offersCount: 3,
    })

    const card = wrapper.find('.product-price__competition-card')
    expect(card.exists()).toBe(true)
    expect(card.text()).toContain('Concurrence correcte !')
    expect(card.text()).toContain(
      'Assez d’offres pour comparer en toute sérénité.'
    )

    await wrapper.unmount()
  })

  it('renders a super competition card for > 4 offers', async () => {
    const wrapper = await mountComponent({
      offersByCondition: {
        NEW: Array(5).fill({
          datasourceName: 'Merchant',
          price: 100,
          currency: 'EUR',
          condition: 'NEW',
        }),
      },
      offersCount: 5,
    })

    const card = wrapper.find('.product-price__competition-card')
    expect(card.exists()).toBe(true)
    expect(card.text()).toContain('Super concurrence !')
    expect(card.text()).toContain(
      'Beaucoup d’offres pour décrocher le meilleur prix.'
    )

    await wrapper.unmount()
  })
})
