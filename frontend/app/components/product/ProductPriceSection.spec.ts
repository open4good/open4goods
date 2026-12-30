import { mountSuspended } from '@nuxt/test-utils/runtime'
import { init, type EChartsOption } from 'echarts'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, nextTick } from 'vue'
import { createI18n } from 'vue-i18n'
import { createVuetify } from 'vuetify'
import { VBtn } from 'vuetify/components'
import { vuetifyPalettes, vuetifyThemes } from '~~/config/theme/palettes'
import deAT from '~~/i18n/locales/de-AT.json'
import frFR from '~~/i18n/locales/fr-FR.json'
import type { CommercialEvent, ProductDto } from '~~/shared/api-client'
import type { Edition } from '~~/shared/utils/editions'
import ProductPriceSection from './ProductPriceSection.vue'
import { parseHexColor, rgbaColor } from '~/composables/useChartColors'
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
      hero: { outOfStockPriceTitle: frFR.product.hero.outOfStockPriceTitle },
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
        condition: frFR.product.price.condition,
        shipping: frFR.product.price.shipping,
        foreignMerchant: frFR.product.price.foreignMerchant,
        checkedAt: frFR.product.price.checkedAt,
        bestPriceUnderOtherBarcode:
          frFR.product.price.bestPriceUnderOtherBarcode,
        availability: frFR.product.price.availability,
        report: frFR.product.price.report,
      },
    },
  },
}

type ZoomedChartOption = {
  xAxis: { axisLabel: { hideOverlap?: boolean } }
  grid: { bottom: number }
  series: { type: string }[]
  dataZoom: [
    unknown,
    {
      bottom: number
      height: number
      left: number
      right: number
      labelFormatter: (value: number) => string
    },
  ]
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
  }

  const commercialEvents: CommercialEvent[] = [
    {
      label: 'Spring sales',
      startDate: new Date(Date.UTC(2024, 4, 5)),
      endDate: new Date(Date.UTC(2024, 4, 12)),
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
    extraProps: Record<string, unknown> = {},
    vuetify?: ReturnType<typeof createVuetify>,
    locale: Edition = 'fr-FR'
  ) => {
    const i18n = createI18n<object, string>({
      legacy: false,
      locale,
      messages: { ...i18nMessages, 'fr-BE': frFR, 'de-AT': deAT },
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
        plugins: vuetify ? [[i18n], [vuetify]] : [[i18n]],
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
    expect(eventSeries?.data?.[0]?.value?.[3]).toBe('Spring sales')
    expect(lineSeries?.type).toBe('line')
    expect(lineSeries?.showSymbol).toBe(false)
    expect(lineSeries?.smooth).toBe(true)

    await wrapper.unmount()
  })

  describe('places the commercial events on the axis of the prices (GOU-5291)', () => {
    type EventValue = [
      start: number,
      end: number,
      row: number,
      label: string,
      color: string,
      id: string,
      firstDay: number,
      lastDay: number,
    ]
    type BandOption = {
      series: {
        type: string
        data: { value: EventValue }[]
        tooltip?: { formatter: (params: { value: EventValue }) => string }
      }[]
    }

    const first = Date.UTC(2026, 8, 29, 10)
    const last = Date.UTC(2026, 11, 15, 8)
    // Out of order: the period is not read from the position of the points.
    const newHistory = {
      entries: [
        { timestamp: last, price: 899 },
        { timestamp: first, price: 999 },
        { timestamp: Date.UTC(2026, 10, 2), price: 949 },
      ],
    }

    const event = (label: string, startDate: string, endDate: string) => ({
      label,
      // The page receives the JSON of the Nuxt route, not `Date` objects.
      startDate: startDate as unknown as Date,
      endDate: endDate as unknown as Date,
    })

    const mountBand = async (commercialEvents: CommercialEvent[]) => {
      const wrapper = await mountComponent({ newHistory }, { commercialEvents })
      const { newChartOption: option } = wrapper.vm as unknown as {
        newChartOption: BandOption
      }
      const series = option.series.find(({ type }) => type === 'custom')

      return { wrapper, option, series }
    }

    // Drawn by the real ECharts: the options alone do not show that a band
    // drifts when the library narrows the grid to fit the price labels.
    it('draws a band in front of its dates on the price axis, also while zooming', async () => {
      const { wrapper, option } = await mountBand([
        event('Early', '2026-09-23T22:00:00Z', '2026-09-30T22:00:00Z'),
        event('Late', '2026-11-08T23:00:00Z', '2026-11-19T23:00:00Z'),
      ])
      const chart = init(null, null, {
        renderer: 'svg',
        ssr: true,
        width: 800,
        height: 400,
      })
      chart.setOption({ ...option, animation: false } as EChartsOption)

      const toPixel = (timestamp: number) =>
        Number(chart.convertToPixel({ xAxisIndex: 0 }, timestamp))
      const drawnBands = () => {
        chart.renderToSVGString()
        return chart
          .getZr()
          .storage.getDisplayList(true)
          .map(element => (element as { shape?: Record<string, number> }).shape)
          .filter(shape => shape?.r === 4)
          .map(shape => [shape!.x!, shape!.x! + shape!.width!])
      }
      const expectBands = (expected: [number, number][]) => {
        const bands = drawnBands()
        expect(bands).toHaveLength(expected.length)
        expected.forEach(([start, end], index) => {
          expect(bands[index]![0]).toBeCloseTo(toPixel(start), 0)
          expect(bands[index]![1]).toBeCloseTo(toPixel(end), 0)
        })
      }

      const lateEnd = Date.UTC(2026, 10, 20, 23)
      expectBands([
        [first, Date.UTC(2026, 9, 1, 22)],
        [Date.UTC(2026, 10, 8, 23), lateEnd],
      ])

      // The late event starts before the zoom window: its end stays drawn.
      const zoomStart = Date.UTC(2026, 10, 15)
      chart.dispatchAction({
        type: 'dataZoom',
        startValue: zoomStart,
        endValue: last,
      })
      expectBands([[zoomStart, lateEnd]])

      chart.dispose()
      await wrapper.unmount()
    })

    // GOU-5324: a window between two records showed no line and a price axis without amounts.
    it('draws the price line across a zoom window without any record', async () => {
      const { wrapper, option } = await mountBand([])
      const { dataZoom } = option as unknown as {
        dataZoom: { filterMode: string; preventDefaultMouseMove?: boolean }[]
      }
      expect(dataZoom.map(({ filterMode }) => filterMode)).toEqual([
        'none',
        'none',
      ])
      // The page still scrolls from a finger on the chart.
      expect(dataZoom[0]!.preventDefaultMouseMove).toBe(false)

      const chart = init(null, null, {
        renderer: 'svg',
        ssr: true,
        width: 800,
        height: 400,
      })
      chart.setOption({ ...option, animation: false } as EChartsOption)
      const priceAxisLabels = () =>
        chart.renderToSVGString().match(/>[\d\s\u202f]+\s?€</g)
      const fullPeriodLabels = priceAxisLabels()
      expect(fullPeriodLabels!.length).toBeGreaterThan(2)

      const [start, end] = [Date.UTC(2026, 10, 10), Date.UTC(2026, 10, 20)]
      chart.dispatchAction({
        type: 'dataZoom',
        startValue: start,
        endValue: end,
      })
      expect(priceAxisLabels()).toEqual(fullPeriodLabels)

      const line = chart
        .getZr()
        .storage.getDisplayList(true)
        .find(({ type }) => type === 'ec-polyline') as unknown as {
        shape: { points: ArrayLike<number> }
      }
      const xs = Array.from(line.shape.points).filter(
        (_, index) => index % 2 === 0
      )
      const toPixel = (timestamp: number) =>
        Number(chart.convertToPixel({ xAxisIndex: 0 }, timestamp))
      expect(Math.min(...xs)).toBeLessThan(toPixel(start))
      expect(Math.max(...xs)).toBeGreaterThan(toPixel(end))

      chart.dispose()
      await wrapper.unmount()
    })

    // GOU-5353: read in the tooltip of the real ECharts, which wrote
    // "2026-12-20 00:14:21" above the price.
    it('heads the price tooltip with the day in French', async () => {
      const container = document.createElement('div')
      Object.defineProperties(container, {
        clientWidth: { value: 800 },
        clientHeight: { value: 400 },
      })
      document.body.append(container)
      const timestamps = [
        Date.UTC(2026, 9, 15),
        // 1 December in Paris, still 30 November in UTC.
        Date.UTC(2026, 10, 30, 23, 14, 21),
        Date.UTC(2026, 11, 20, 0, 14, 21),
      ]
      const wrapper = await mountComponent({
        newHistory: {
          entries: timestamps.map(timestamp => ({ timestamp, price: 925.5 })),
        },
      })
      const { newChartOption: option } = wrapper.vm as unknown as {
        newChartOption: EChartsOption
      }
      const chart = init(container, null, { renderer: 'svg' })
      chart.setOption({ ...option, animation: false })

      const tooltips = timestamps.map((_, dataIndex) => {
        chart.dispatchAction({ type: 'showTip', seriesIndex: 0, dataIndex })
        return container.textContent!.replace(/\s/g, ' ')
      })
      const expected = ['15 oct.', '1er déc.', '20 déc.']
      tooltips.forEach((tooltip, index) => {
        expect(tooltip).toContain(`${expected[index]}925,50 €`)
      })

      chart.dispose()
      container.remove()
      await wrapper.unmount()
    })

    it('leaves out the events outside the history', async () => {
      const { wrapper, series } = await mountBand([
        event('Before', '2025-11-27T23:00:00Z', '2025-11-27T23:00:00Z'),
        event('Inside', '2026-11-10T23:00:00Z', '2026-11-10T23:00:00Z'),
        event('After', '2026-12-24T23:00:00Z', '2026-12-24T23:00:00Z'),
      ])

      expect(series!.data.map(({ value }) => value[3])).toEqual(['Inside'])
      // One row only: the events left out take no room.
      expect(series!.data[0]!.value[2]).toBe(0)

      await wrapper.unmount()
    })

    it('cuts an event at the bounds of the history and still writes its real dates', async () => {
      const { wrapper, series } = await mountBand([
        event('Early', '2026-09-23T22:00:00Z', '2026-09-30T22:00:00Z'),
        event('Late', '2026-12-09T23:00:00Z', '2026-12-19T23:00:00Z'),
      ])
      const [early, late] = series!.data.map(({ value }) => value)

      expect(early!.slice(0, 2)).toEqual([first, Date.UTC(2026, 9, 1, 22)])
      expect(late!.slice(0, 2)).toEqual([Date.UTC(2026, 11, 9, 23), last])
      expect(series!.tooltip!.formatter({ value: early! })).toContain(
        '24 sept. au 1er oct.'
      )
      expect(series!.tooltip!.formatter({ value: late! })).toContain(
        '10 déc. au 20 déc.'
      )

      await wrapper.unmount()
    })

    it.each([
      ['Europe/Paris', '2026-11-26T23:00:00.000Z'],
      ['UTC', '2026-11-27T00:00:00.000Z'],
    ])(
      'draws the whole Paris day of a one-day event dated by a server in %s',
      async (_, day) => {
        const { wrapper, series } = await mountBand([
          event('Black Friday', day, day),
        ])
        const { value } = series!.data[0]!

        expect(value.slice(0, 2)).toEqual([
          Date.UTC(2026, 10, 26, 23),
          Date.UTC(2026, 10, 27, 23),
        ])
        expect(series!.tooltip!.formatter({ value })).toBe(
          '<strong>Black Friday</strong><br/>27 nov.'
        )

        await wrapper.unmount()
      }
    )

    it('draws no band when no event falls in the history', async () => {
      const { wrapper, series } = await mountBand([
        event('Before', '2025-11-27T23:00:00Z', '2025-11-27T23:00:00Z'),
      ])

      expect(series).toBeUndefined()

      await wrapper.unmount()
    })
  })

  // GOU-5149: the default grey of ECharts is unreadable on the dark theme.
  it.each([
    ['with', commercialEvents],
    ['without', []],
  ])(
    'draws the chart texts and grid in the theme colours %s an event band, and follows a theme change',
    async (_, events) => {
      const vuetify = createVuetify({
        theme: { defaultTheme: 'nudger-v1', themes: vuetifyThemes },
      })
      const wrapper = await mountComponent(
        {},
        { commercialEvents: events },
        vuetify
      )

      for (const theme of ['nudger-v1', 'dark-v1', 'nudger-v1'] as const) {
        vuetify.theme.change(theme)
        await nextTick()
        const palette = vuetifyPalettes[theme]
        const label = rgbaColor(parseHexColor(palette['chart-label']!))
        const grid = rgbaColor(parseHexColor(palette['chart-neutral']!), 0.35)
        const charts = wrapper.findAll('.echart-stub')
        expect(charts).toHaveLength(2)
        for (const chart of charts) {
          const option = JSON.parse(chart.attributes('data-option') ?? '{}')
          const { xAxis, yAxis } = option
          expect(xAxis.axisLabel.color, theme).toBe(label)
          expect(yAxis.axisLabel.color, theme).toBe(label)
          expect(yAxis.splitLine.lineStyle.color, theme).toBe(grid)
          expect(option.dataZoom[1].textStyle.color, theme).toBe(label)
          const overview = parseHexColor(palette['chart-price-overview']!)
          expect(option.dataZoom[1].selectedDataBackground, theme).toEqual({
            lineStyle: { color: rgbaColor(overview) },
            areaStyle: { color: rgbaColor(overview, 0.35) },
          })
        }
      }

      await wrapper.unmount()
    }
  )

  // GOU-5207: without a fixed `bottom`, ECharts lays the slider over the dates.
  it.each([
    ['with', commercialEvents, true],
    ['without', [], false],
  ])(
    'keeps the zoom slider off the axis dates and its handle dates whole, %s an event band',
    async (_, events, hasEventBand) => {
      const wrapper = await mountComponent({}, { commercialEvents: events })
      // Not `data-option`: JSON drops `labelFormatter`.
      const { newChartOption, occasionChartOption } =
        wrapper.vm as unknown as Record<string, ZoomedChartOption>

      // The second-hand chart never has an event band.
      expect(newChartOption!.series.some(({ type }) => type === 'custom')).toBe(
        hasEventBand
      )

      for (const option of [newChartOption!, occasionChartOption!]) {
        const [, slider] = option.dataZoom
        expect(option.xAxis.axisLabel.hideOverlap).toBe(true)
        const moveBarHeight = 7
        const axisDatesHeight = 8 + 12 // ECharts label margin and font size
        expect(
          option.grid.bottom - axisDatesHeight,
          'the slider and its move bar start below the axis dates'
        ).toBeGreaterThan(slider.bottom + slider.height)
        expect(
          slider.bottom,
          'the move bar pushes the slider down, still inside the canvas'
        ).toBeGreaterThan(moveBarHeight)

        expect(slider.left).toBeGreaterThanOrEqual(60)
        expect(slider.right).toBeGreaterThanOrEqual(60)
        expect(slider.labelFormatter(Date.UTC(2026, 4, 28, 12))).toBe('28 mai')
        expect(slider.labelFormatter(Date.UTC(2026, 8, 1, 12))).toBe(
          '1er sept.'
        )
      }

      await wrapper.unmount()
    }
  )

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
      .findAll('[data-testid="price-empty-card-hint"]')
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
      .findAll('[data-testid="price-empty-card-hint"]')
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

  it('lists a refurbished offer with its state (GOU-4579)', async () => {
    const wrapper = await mountComponent({
      offersByCondition: {
        ...baseOffers.offersByCondition,
        REFURBISHED: [
          {
            datasourceName: 'Merchant R',
            price: 599,
            currency: 'EUR',
            condition: 'REFURBISHED',
            url: 'https://merchant-r.example',
          },
        ],
      } as never,
    })

    const rows = wrapper
      .findAll('.product-price__offers-table tbody tr')
      .map(row => row.text())
    expect(rows).toHaveLength(4)
    expect(rows[0]).toContain('Merchant R')
    expect(rows[0]).toContain('Reconditionné')
    expect(rows[1]).toContain('Occasion')
    expect(rows[2]).toContain('Neuf')
  })

  it('names the refurbished state of the best offer beside the history (GOU-4579)', async () => {
    const state = '.product-price__history-cta-condition'
    const used = await mountComponent()
    expect(used.find('.product-price__history-cta').exists()).toBe(true)
    expect(used.find(state).exists()).toBe(false)
    await used.unmount()

    const refurbished = await mountComponent({
      bestOccasionOffer: {
        ...baseOffers.bestOccasionOffer,
        condition: 'REFURBISHED',
      } as never,
    })
    expect(refurbished.get(state).text()).toBe('Reconditionné')
    await refurbished.unmount()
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

  // GOU-3970: the chart colours come from the active theme (nudger-v1 or dark-v1), not from the code.
  it('reads the chart colours from the active theme and follows a theme change', async () => {
    const vuetify = createVuetify({
      theme: { defaultTheme: 'nudger-v1', themes: vuetifyThemes },
    })
    const wrapper = await mountComponent({}, {}, vuetify)
    const lineSeries = () => {
      const option = JSON.parse(
        wrapper.find('.echart-stub').attributes('data-option') ?? '{}'
      )
      return option.series.find(
        (series: { type?: string }) => series.type === 'line'
      )
    }
    const channels = (hex: string) =>
      [1, 3, 5]
        .map(start => Number.parseInt(hex.slice(start, start + 2), 16))
        .join(', ')

    for (const theme of ['nudger-v1', 'dark-v1'] as const) {
      vuetify.theme.change(theme)
      await nextTick()
      const line = channels(vuetifyPalettes[theme]['chart-price-line']!)
      expect(lineSeries().lineStyle.color, theme).toBe(`rgb(${line})`)
      expect(lineSeries().areaStyle.color, theme).toBe(`rgba(${line}, 0.12)`)
    }

    await wrapper.unmount()
  })

  it('writes the time, the availability and a report link on each offer (GOU-5032)', async () => {
    const offer = (name: string, fields: Record<string, unknown>) => ({
      datasourceName: name,
      price: 100,
      currency: 'EUR' as const,
      condition: 'NEW' as const,
      url: `https://${name}.example`,
      ...fields,
    })
    // 23:05 UTC: already the next day in Paris.
    const timeStamp = Date.UTC(2026, 11, 23, 23, 5)
    const unknown = offer('unknown', { timeStamp, shippingTimeDays: 3 })
    const wrapper = await mountComponent(
      {
        bestNewOffer: unknown,
        offersByCondition: {
          NEW: [
            unknown,
            offer('empty', { timeStamp, quantityInStock: 0, price: 110 }),
            offer('stocked', { quantityInStock: 4, price: 120 }),
          ],
        },
      },
      { product: { gtin: '6978965500146' } }
    )

    const rows = wrapper.findAll('.product-price__offers-table tbody tr')
    const mentions = rows.map(row =>
      row.findAll('.product-offer-mentions span').map(span => span.text())
    )
    expect(mentions).toEqual([
      [
        'Disponibilité à vérifier chez le marchand',
        'Prix relevé le 24 déc. à 00:05',
      ],
      ['Offre en rupture de stock', 'Prix relevé le 24 déc. à 00:05'],
      [],
    ])
    expect(rows[2]!.find('.product-offer-mentions').exists()).toBe(false)

    const report = rows[1]!.get('[data-test="offer-report"]')
    expect(report.attributes('rel')).toBe('nofollow')
    // `href` is not read here: the test-utils router stub does not resolve the target of a `v-btn`.
    // The report button is the first button of the row.
    const target = rows[1]!.getComponent(VBtn)
    const url = new URL(target.props('to') as string, 'https://nudger.fr')
    expect(url.pathname).toBe('/contact')
    expect(url.searchParams.get('subject')).toBe(
      'Erreur sur une offre : 6978965500146 chez empty'
    )
    expect(url.searchParams.get('message')).toContain('6978965500146')

    // Best offer of the history block: the delay has no column there.
    expect(
      wrapper
        .get('.product-price__history-cta-mentions')
        .findAll('.product-offer-mentions span')
        .map(span => span.text())
    ).toEqual([
      'Disponibilité à vérifier chez le marchand',
      'Livrée sous 3 jours',
      'Prix relevé le 24 déc. à 00:05',
    ])
    await wrapper.unmount()
  })

  it('says once that the best price is under another barcode, without its trend (GOU-5504)', async () => {
    const offer = (price: number, twinGtin?: string) => ({
      datasourceName: 'fnac.com',
      price,
      currency: 'EUR' as const,
      condition: 'NEW' as const,
      url: `https://fnac.example/${price}`,
      quantityInStock: 2,
      twinGtin,
    })
    const mount = (twinGtin?: string) =>
      mountComponent({
        bestNewOffer: offer(90, twinGtin),
        offersByCondition: { NEW: [offer(90, twinGtin), offer(100)] },
        newTrend: {
          trend: 'PRICE_DECREASE',
          variation: -10,
          lastPriceDatasourceName: 'fnac.com',
        },
      })
    const mention = frFR.product.price.bestPriceUnderOtherBarcode

    const joined = await mount('4000000000002')
    expect(joined.text().split(mention)).toHaveLength(2)
    expect(joined.get('.product-price__history-cta-mentions').text()).toContain(
      mention
    )
    expect(joined.find('.product-price__trend').exists()).toBe(false)
    await joined.unmount()

    const own = await mount()
    expect(own.text()).not.toContain(mention)
    expect(own.find('.product-price__trend').exists()).toBe(true)
    await own.unmount()
  })

  it('names a merchant of another country in place of its delivery (GOU-5237)', async () => {
    const offer = (name: string, homeMarket?: 'FR') => ({
      datasourceName: name,
      price: 100,
      currency: 'EUR' as const,
      condition: 'NEW' as const,
      url: `https://${name}.example`,
      shippingCost: 0,
      shippingTimeDays: 3,
      homeMarket,
    })
    const wrapper = await mountComponent({
      offersByCondition: { NEW: [offer('local'), offer('foreign', 'FR')] },
    })

    const rows = wrapper.findAll('.product-price__offers-table tbody tr')
    const row = (name: string) => rows.find(r => r.text().includes(name))!
    expect(row('local').find('.product-price__foreign-merchant').exists()).toBe(
      false
    )
    expect(row('local').get('.product-price__shipping').text()).toContain(
      'Livraison offerte'
    )

    const mention = row('foreign').get('.product-price__foreign-merchant')
    expect(mention.text()).toBe('Marchand situé dans un autre pays')
    expect(mention.get('button').attributes('aria-label')).toBe(
      frFR.product.price.foreignMerchant.hint
    )
    expect(row('foreign').text()).not.toMatch(/Livraison|Livrée/)
    // Once per row: the mentions under the merchant do not repeat it (GOU-5348).
    expect(
      row('foreign')
        .text()
        .match(/Marchand situé dans un autre pays/g)
    ).toHaveLength(1)
    await wrapper.unmount()
  })

  describe('says what the prices include (GOU-5304)', () => {
    const noticeOf = async (
      locale: Edition,
      overrides?: Partial<NonNullable<ProductDto['offers']>>
    ) => {
      const wrapper = await mountComponent(overrides, {}, undefined, locale)
      const notices = wrapper
        .findAll('#offers-list .price-tax-notice')
        .map(notice => notice.text())
      await wrapper.unmount()
      return notices
    }
    const singleOffer = {
      bestOccasionOffer: undefined,
      offersByCondition: { NEW: baseOffers.offersByCondition!.NEW!.slice(1) },
    }
    const noOffer = {
      bestNewOffer: undefined,
      bestOccasionOffer: undefined,
      offersByCondition: {},
    }

    it('once under the offers on de-AT, even with a single one', async () => {
      const sentence = 'Preise inkl. USt., ohne Versandkosten.'

      expect(await noticeOf('de-AT')).toEqual([sentence])
      expect(await noticeOf('de-AT', singleOffer)).toEqual([sentence])
      expect(await noticeOf('de-AT', noOffer)).toEqual([])
    })

    it.each(['fr-FR', 'fr-BE'] as const)('not on %s', async edition => {
      expect(await noticeOf(edition)).toEqual([])
      expect(await noticeOf(edition, singleOffer)).toEqual([])
    })
  })
})
