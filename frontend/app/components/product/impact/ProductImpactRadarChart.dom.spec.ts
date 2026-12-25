import { mount } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { nextTick } from 'vue'
import { init, type EChartsOption } from 'echarts'
import { createI18n } from 'vue-i18n'
import { createVuetify } from 'vuetify'
import { vuetifyPalettes, vuetifyThemes } from '~~/config/theme/palettes'
import ProductImpactRadarChart from './ProductImpactRadarChart.vue'

interface RadarChartInstance {
  option: {
    radar: {
      indicator: Array<{ name: string; max: number }>
      splitArea: { areaStyle: { color: string[] } }
    }
  } | null
}

const createTestVuetify = () =>
  createVuetify({
    theme: { defaultTheme: 'nudger-v1', themes: vuetifyThemes },
  })

// '#RRGGBB' → 'rgba(r, g, b, alpha)', as the chart writes it.
const rgba = (hex: string, alpha: number) =>
  `rgba(${[1, 3, 5].map(start => Number.parseInt(hex.slice(start, start + 2), 16)).join(', ')}, ${alpha})`

// Mock echarts since we don't need to render the actual canvas for logic testing
vi.mock('vue-echarts', () => ({
  default: {
    name: 'VueECharts',
    render: () => null,
    props: ['option', 'autoresize'],
  },
}))

// Mock the ensureECharts loader to avoid side-effects
vi.mock('~/utils/echarts-loader', () => ({
  ensureECharts: vi.fn(),
}))

// Mock useElementSize to allow rendering
const size = vi.hoisted(() => ({ width: { value: 500 } }))
vi.mock('@vueuse/core', () => ({
  useElementSize: () => ({ width: size.width, height: { value: 400 } }),
}))

/** Texts drawn by the real ECharts for this option, with their box in the canvas. */
const drawnTexts = (option: EChartsOption, width: number) => {
  const chart = init(null, null, {
    renderer: 'svg',
    ssr: true,
    width,
    height: 380,
  })
  chart.setOption({ ...option, animation: false })
  const texts = chart
    .getZr()
    .storage.getDisplayList(true)
    .filter(element => element.type === 'tspan')
    .map(element => {
      const box = element.getBoundingRect().clone()
      const transform = element.getComputedTransform()
      if (transform) box.applyTransform(transform)
      return {
        text: String((element.style as { text?: string }).text),
        color: (element.style as { fill?: string }).fill,
        left: box.x,
        right: box.x + box.width,
        top: box.y,
        bottom: box.y + box.height,
      }
    })
  chart.dispose()
  return texts
}

describe('ProductImpactRadarChart', () => {
  afterEach(() => {
    size.width.value = 500
  })

  const i18n = createI18n<object, string>({
    legacy: false,
    locale: 'fr-FR',
    messages: {
      'fr-FR': {
        product: {
          impact: {
            radarAria: 'Radar chart for {product}',
          },
        },
      },
    },
  })

  const axes = [
    { id: 'energy', name: 'Energy', attributeValue: 'kWh' }, // Large values
    { id: 'score', name: 'Score', attributeValue: '/10' }, // Small values
  ]

  const series = [
    {
      label: 'Product A',
      values: [100, 8] as Array<number | null>,
      lineColor: 'red',
      areaColor: 'red',
      symbolColor: 'red',
    },
    {
      label: 'Product B',
      values: [50, 4] as Array<number | null>,
      lineColor: 'blue',
      areaColor: 'blue',
      symbolColor: 'blue',
    },
  ]

  it('calculates max value independently for each axis', () => {
    const wrapper = mount(ProductImpactRadarChart, {
      props: {
        axes,
        series,
        productName: 'Test Product',
      },
      global: {
        plugins: [i18n, createTestVuetify()],
      },
    })

    // Access the component instance to get the computed option
    const vm = wrapper.vm as unknown as RadarChartInstance
    const option = vm.option

    expect(option).not.toBeNull()
    if (!option) return

    const indicators = option.radar.indicator
    expect(indicators).toHaveLength(2)

    // Check Energy axis (max should be based on 100)
    // 100 * 1.1 = 110
    expect(indicators[0]!.name).toBe('1')
    expect(indicators[0]!.max).toBeCloseTo(110)

    // Check Score axis (max should be based on 8)
    // 8 * 1.1 = 8.8
    expect(indicators[1]!.name).toBe('2')
    expect(indicators[1]!.max).toBeCloseTo(8.8)
  })

  it('handles null values correctly', () => {
    const seriesWithNull = [
      {
        label: 'Product C',
        values: [null, 5] as Array<number | null>,
        lineColor: 'green',
        areaColor: 'green',
        symbolColor: 'green',
      },
    ]

    const wrapper = mount(ProductImpactRadarChart, {
      props: {
        axes,
        series: seriesWithNull,
        productName: 'Test Product',
      },
      global: {
        plugins: [i18n, createTestVuetify()],
      },
    })

    const vm = wrapper.vm as unknown as RadarChartInstance
    const option = vm.option

    expect(option).not.toBeNull()
    if (!option) return

    const indicators = option.radar.indicator
    // First axis has only null, default max is 5
    // Actually, logic is: valuesForAxis -> empty -> maxObserved = 5 -> paddedMax = 5.5
    expect(indicators[0]!.max).toBe(5.5)

    // Second axis has 5 -> 5.5
    expect(indicators[1]!.max).toBe(5.5)
  })

  // GOU-4918: with one series and one data item per product, ECharts gives `series0` as `seriesName`.
  describe('tooltip', () => {
    const best = 'Le mieux : <img src=x onerror=alert(1)> & Co'
    const tooltipOf = (
      name: string,
      attributeValue = '2 <ans>',
      value = 45.97701149425288
    ) => {
      const wrapper = mount(ProductImpactRadarChart, {
        props: {
          axes: [
            { id: 'warranty', name: 'Garantie', attributeValue },
            { id: 'weight', name: 'Poids <b>', attributeValue: null },
          ],
          series: [
            {
              ...series[0]!,
              key: 'current',
              label: 'Ce produit : MIELE - G 5000',
              values: [value, 80],
              rawValues: [value, 20],
            },
            {
              ...series[1]!,
              key: 'best',
              label: best,
              values: [null, 90.5],
              rawValues: [null, 9.5],
            },
          ],
          productName: 'Test Product',
        },
        global: { plugins: [i18n, createTestVuetify()] },
      })
      const { option } = wrapper.vm as unknown as {
        option: {
          series: Array<{ data: Array<{ name: string; value: unknown }> }>
          tooltip: { formatter: (params: unknown) => string }
        }
      }
      const item = option.series[0]!.data.find(entry => entry.name === name)!
      const element = document.createElement('div')
      element.innerHTML = option.tooltip.formatter({
        name,
        seriesName: 'series0',
        value: item.value,
      })
      return element
    }

    it('names the product of the page, its values and its attributes', () => {
      const tooltip = tooltipOf('Ce produit : MIELE - G 5000')

      expect(tooltip.innerHTML.split('<br>')).toEqual([
        '<strong>Ce produit : MIELE - G 5000</strong>',
        'Garantie: 45,98 (2 &lt;ans&gt;)',
        // Inverse scale: the raw value, not the plotted 80.
        'Poids &lt;b&gt;: 20',
      ])
    })

    // GOU-4920: « 8,4 (8.4) » repeated the value, with a decimal point.
    it.each([
      ['8.4', 8.4, 'Garantie: 8,4'],
      ['2', 2, 'Garantie: 2'],
      ['8.456', 55, 'Garantie: 55 (8,46)'],
      ['A', 100, 'Garantie: 100 (A)'],
    ])(
      'shows the attribute %s of the value %s only when it adds something',
      (attributeValue, value, expected) => {
        const name = 'Ce produit : MIELE - G 5000'
        const tooltip = tooltipOf(name, attributeValue, value)

        expect(tooltip.innerHTML.split('<br>')[1]).toBe(expected)
      }
    )

    it('gives the best product its own values, without the attributes of the page, and escapes its label', () => {
      const tooltip = tooltipOf(best)

      expect(tooltip.querySelector('img')).toBeNull()
      expect(tooltip.querySelector('strong')?.textContent).toBe(best)
      expect(tooltip.textContent).toBe(`${best}Garantie: –Poids <b>: 9,5`)
    })
  })

  // GOU-3970: the grid colours come from the active theme, not from the code.
  it('reads the grid colours from the active theme and follows a theme change', async () => {
    const vuetify = createTestVuetify()
    const wrapper = mount(ProductImpactRadarChart, {
      props: { axes, series, productName: 'Test Product' },
      global: { plugins: [i18n, vuetify] },
    })
    const gridColors = () =>
      (wrapper.vm as unknown as RadarChartInstance).option!.radar.splitArea
        .areaStyle.color

    for (const theme of ['nudger-v1', 'dark-v1'] as const) {
      vuetify.theme.change(theme)
      await nextTick()
      const grid = vuetifyPalettes[theme]['chart-radar-grid']!
      expect(gridColors(), theme).toEqual([rgba(grid, 0.12), rgba(grid, 0.05)])
    }
    expect(vuetifyPalettes['nudger-v1']['chart-radar-grid']).not.toBe(
      vuetifyPalettes['dark-v1']['chart-radar-grid']
    )
  })

  // GOU-5149: every text and line really drawn by ECharts, the legend label of a hidden product included.
  it('draws the texts and the grid in the colours of the theme, and follows a theme change', async () => {
    const vuetify = createTestVuetify()
    const wrapper = mount(ProductImpactRadarChart, {
      props: {
        axes,
        series: [series[0]!, { ...series[1]!, key: 'worst' }],
        productName: 'Test Product',
      },
      global: { plugins: [i18n, vuetify] },
    })
    for (const theme of ['nudger-v1', 'dark-v1', 'nudger-v1'] as const) {
      vuetify.theme.change(theme)
      await nextTick()
      const { option } = wrapper.vm as unknown as { option: EChartsOption }
      const palette = vuetifyPalettes[theme]
      const label = rgba(palette['chart-label']!, 1).replace(
        /^rgba(.*), 1\)$/,
        'rgb$1)'
      )
      const texts = drawnTexts(option, 500)
      expect(texts.map(({ text }) => text)).toEqual(
        expect.arrayContaining(['1', '2', 'Product A', 'Product B'])
      )
      texts.forEach(({ text, color }) =>
        expect(color, `${theme} ${text}`).toBe(label)
      )
      const grid = rgba(palette['chart-neutral']!, 0.35)
      expect(option.radar, theme).toMatchObject({
        axisLine: { lineStyle: { color: grid } },
        splitLine: { lineStyle: { color: grid } },
      })
    }
  })

  // GOU-4911, GOU-4914: the axis names and the legend were cut. The canvas is 271 px wide on a page of 390 px,
  // 233 px at 1024 px and 352 px at 1440 px.
  describe('at every container width', () => {
    const names = [
      "Consommation d'eau",
      'Efficacité énergétique',
      'Consommation électrique (mode veille)',
      'Garantie',
      'Niveau sonore',
      'Indice de réparabilité',
      "Poids de l'objet",
      'Consommation électrique (arrêt)',
      'Classe énergétique',
    ]
    const labels = [
      'Ce produit : ELECTROLUX - E62LB200S 911572124',
      'Le mieux : ZHONGSHAN QIAOLEKANG APPLICANE TECHNOLOGY CO., LTD. - QLK-T18',
      'Le pire : WHIRLPOOL - WFC 3B16',
    ]
    const mountAt = (width: number) => {
      size.width.value = width
      const wrapper = mount(ProductImpactRadarChart, {
        props: {
          axes: names.map(name => ({ id: name, name, attributeValue: null })),
          series: labels.map(label => ({
            ...series[0]!,
            label,
            values: names.map((_, index) => 20 + index * 5),
          })),
          productName: 'Test Product',
        },
        global: { plugins: [i18n, createTestVuetify()] },
      })
      const { option } = wrapper.vm as unknown as { option: EChartsOption }
      return { wrapper, option }
    }

    it.each([213, 233, 271, 352, 720])(
      'draws every text whole and apart from the others at %i px',
      width => {
        const { wrapper, option } = mountAt(width)
        const texts = drawnTexts(option, width)
        const drawn = texts.map(({ text }) => text.trim()).join(' ')

        names.forEach((_, index) =>
          expect(texts.map(({ text }) => text)).toContain(String(index + 1))
        )
        labels.forEach(label => expect(drawn).toContain(label))
        texts.forEach((a, index) => {
          expect(a.left, a.text).toBeGreaterThanOrEqual(0)
          expect(a.right, a.text).toBeLessThanOrEqual(width)
          expect(a.top, a.text).toBeGreaterThanOrEqual(0)
          expect(a.bottom, a.text).toBeLessThanOrEqual(380)
          texts.slice(index + 1).forEach(b => {
            // Two lines less than 2 px apart count as an overlap.
            const overlap =
              Math.min(a.right, b.right) - Math.max(a.left, b.left) > 0 &&
              Math.min(a.bottom, b.bottom) - Math.max(a.top, b.top) > -2
            expect(overlap, `${a.text} / ${b.text}`).toBe(false)
          })
        })
        // The numbers refer to the list under the chart, in the same order.
        expect(
          wrapper.findAll('[data-testid="radar-axes"] li').map(li => li.text())
        ).toEqual(names)
      }
    )
  })
})
