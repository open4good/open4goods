import { mount } from '@vue/test-utils'
import { init, type EChartsOption } from 'echarts'
import { describe, expect, it, vi } from 'vitest'
import { nextTick } from 'vue'
import { createI18n } from 'vue-i18n'
import { createVuetify } from 'vuetify'
import { vuetifyPalettes, vuetifyThemes } from '~~/config/theme/palettes'
import { parseHexColor, rgbaColor } from '~/composables/useChartColors'
import ProductImpactSubscoreChart from './ProductImpactSubscoreChart.vue'

vi.mock('vue-echarts', () => ({
  default: { name: 'VueECharts', props: ['option'], render: () => null },
}))
vi.mock('~/utils/echarts-loader', () => ({ ensureECharts: vi.fn() }))

describe('ProductImpactSubscoreChart', () => {
  // GOU-5149: the default grey of ECharts is unreadable on the dark theme.
  it('draws the axes in the colours of the theme and follows a theme change', async () => {
    const vuetify = createVuetify({
      theme: { defaultTheme: 'nudger-v1', themes: vuetifyThemes },
    })
    const wrapper = mount(ProductImpactSubscoreChart, {
      props: {
        label: 'Garantie',
        distribution: [
          { label: '1', value: 4 },
          { label: '2', value: 8 },
        ],
      },
      global: {
        plugins: [
          createI18n({ legacy: false, locale: 'fr-FR', missingWarn: false }),
          vuetify,
        ],
      },
    })

    for (const theme of ['nudger-v1', 'dark-v1', 'nudger-v1'] as const) {
      vuetify.theme.change(theme)
      await nextTick()
      const palette = vuetifyPalettes[theme]
      const label = rgbaColor(parseHexColor(palette['chart-label']!))
      const grid = rgbaColor(parseHexColor(palette['chart-neutral']!), 0.35)
      const { chartOption } = wrapper.vm as unknown as { chartOption: unknown }
      expect(chartOption, theme).toMatchObject({
        xAxis: { axisLabel: { color: label } },
        yAxis: {
          axisLabel: { color: label },
          splitLine: { lineStyle: { color: grid } },
        },
      })
    }
  })

  // GOU-5207: on one line, the labels of close buckets overlap.
  it.each([
    ['side by side', 2],
    ['the same', 1],
  ])(
    'writes the average and the product on two lines when their buckets are %s',
    (_, currentValue) => {
      const wrapper = mount(ProductImpactSubscoreChart, {
        props: {
          label: 'Garantie',
          distribution: [
            { label: '1', value: 4 },
            { label: '2', value: 8 },
          ],
          averageValue: 1,
          currentValue,
        },
        global: {
          plugins: [
            createI18n({ legacy: false, locale: 'fr-FR', missingWarn: false }),
            createVuetify({
              theme: { defaultTheme: 'nudger-v1', themes: vuetifyThemes },
            }),
          ],
        },
      })
      const { chartOption } = wrapper.vm as unknown as {
        chartOption: {
          grid: { top: number }
          series: {
            name: string
            label?: { distance: number; fontSize: number }
          }[]
        }
      }
      const labelOf = (name: string) =>
        chartOption.series.find(series => series.name === name)!.label!
      const average = labelOf('average')
      const product = labelOf('product')

      expect(product.distance).toBeGreaterThan(
        average.distance + average.fontSize
      )
      expect(product.distance + product.fontSize).toBeLessThan(
        chartOption.grid.top
      )
    }
  )

  // GOU-5285: drawn by ECharts itself, the axes and the tooltip read "2,152" and "2.0" on the French site.
  it.each([
    ['fr-FR', '2,0', '1 500', '2 152'],
    ['en-GB', '2.0', '1,500', '2,152'],
  ])(
    'writes the numbers of the axes and of the tooltip in %s',
    (locale, bucket, tick, count) => {
      const wrapper = mount(ProductImpactSubscoreChart, {
        props: {
          label: 'Garantie',
          distribution: [
            { label: '1.0', value: 40 },
            { label: '2.0', value: 2152 },
            { label: 'A', value: 12 },
          ],
          currentValue: 2,
        },
        global: {
          plugins: [
            // The app types its own locales only: English comes later (GOU-4363).
            createI18n({
              legacy: false,
              locale: locale as 'fr-FR',
              missingWarn: false,
            }),
            createVuetify({
              theme: { defaultTheme: 'nudger-v1', themes: vuetifyThemes },
            }),
          ],
        },
      })
      const { chartOption } = wrapper.vm as unknown as {
        chartOption: EChartsOption & {
          xAxis: { data: string[] }
          series: { name: string; data: number[] }[]
        }
      }
      const plain = (text: string | null | undefined) =>
        (text ?? '').replace(/[\u00a0\u202f]/g, ' ')

      const element = document.createElement('div')
      const chart = init(element, null, {
        renderer: 'svg',
        width: 600,
        height: 220,
      })
      try {
        chart.setOption({ ...chartOption, animation: false })
        const texts = Array.from(element.querySelectorAll('text'), node =>
          plain(node.textContent)
        )
        expect(texts).toEqual(expect.arrayContaining([bucket, tick, 'A']))

        chart.dispatchAction({ type: 'showTip', seriesIndex: 0, dataIndex: 1 })
        const tooltip = plain(element.textContent)
        expect(tooltip).toContain(`${bucket}Garantie${count}`)
      } finally {
        chart.dispose()
      }

      // Only the display changes: the raw key still places the product.
      expect(chartOption.xAxis.data).toEqual(['1.0', '2.0', 'A'])
      const product = chartOption.series.find(({ name }) => name === 'product')
      expect(product!.data.map(value => value > 0)).toEqual([
        false,
        true,
        false,
      ])
    }
  )

  // GOU-5296: next to two markers of 90 %, the distribution had about 1 px left.
  it.each([
    ['in two buckets', 3, 2],
    ['in the same bucket', 2, 2],
    ['with the product only', 2, null],
    ['with the average only', null, 2],
    ['without a marker', null, null],
  ])(
    'draws wide, centred bars and no label for the maximum, %s',
    (_, currentValue, averageValue) => {
      const wrapper = mount(ProductImpactSubscoreChart, {
        props: {
          label: 'Garantie',
          distribution: [
            { label: '1.0', value: 40 },
            { label: '2.0', value: 1787 },
            { label: '3.0', value: 134 },
          ],
          currentValue,
          averageValue,
        },
        global: {
          plugins: [
            createI18n({ legacy: false, locale: 'fr-FR', missingWarn: false }),
            createVuetify({
              theme: { defaultTheme: 'nudger-v1', themes: vuetifyThemes },
            }),
          ],
        },
      })
      const { chartOption } = wrapper.vm as unknown as {
        chartOption: EChartsOption & { series: { name: string }[] }
      }
      const markers = [averageValue, currentValue].filter(v => v != null)
      expect(chartOption.series).toHaveLength(1 + markers.length)

      const element = document.createElement('div')
      const chart = init(element, null, {
        renderer: 'svg',
        width: 600,
        height: 220,
      })
      try {
        chart.setOption({ ...chartOption, animation: false })

        // Layout computed by ECharts itself: its model is not in the public types.
        const { getModel } = chart as unknown as {
          getModel: () => {
            getSeriesByIndex: (index: number) => {
              getData: () => {
                getItemLayout: (index: number) => { x: number; width: number }
              }
            }
          }
        }
        const model = getModel.call(chart)
        const bucketWidth =
          chart.convertToPixel({ xAxisIndex: 0 }, 1) -
          chart.convertToPixel({ xAxisIndex: 0 }, 0)
        chartOption.series.forEach((series, seriesIndex) => {
          const data = model.getSeriesByIndex(seriesIndex).getData()
          for (const bucket of [0, 1, 2]) {
            const { x, width } = data.getItemLayout(bucket)
            const centre = chart.convertToPixel({ xAxisIndex: 0 }, bucket)
            expect(width, series.name).toBeGreaterThan(bucketWidth * 0.8)
            expect(Math.abs(x + width / 2 - centre), series.name).toBeLessThan(
              1
            )
          }
        })

        const texts = Array.from(element.querySelectorAll('text'), node =>
          (node.textContent ?? '').replace(/[\u00a0\u202f]/g, ' ')
        )
        expect(texts).toContain('2 000')
        expect(texts).not.toContain('2 145')
      } finally {
        chart.dispose()
      }
    }
  )

  // Data of a washing machine of class E. GOU-5302: the letters replaced the numbers before the markers looked for their bucket.
  it.each([
    [
      'letters',
      { A: 100, B: 85, C: 70, D: 55, E: 40, F: 25, G: 10 },
      ['G', 'F', 'E', 'D', 'C', 'B', 'A'],
    ],
    [
      'numbers',
      null,
      ['10.0', '25.0', '40.0', '55.0', '70.0', '85.0', '100.0'],
    ],
  ])(
    'places the product and a decimal average on an axis of %s',
    (_, numericMapping, labels) => {
      const wrapper = mount(ProductImpactSubscoreChart, {
        props: {
          label: 'Classe énergétique',
          distribution: [
            { label: 'ES-UNKNOWN', value: 9 },
            { label: '10.0', value: 1 },
            { label: '25.0', value: 17 },
            { label: '40.0', value: 101 },
            { label: '55.0', value: 298 },
            { label: '70.0', value: 103 },
            { label: '85.0', value: 152 },
            { label: '100.0', value: 1249 },
          ],
          numericMapping,
          currentValue: 40,
          averageValue: 85.18334087822544,
        },
        global: {
          plugins: [
            createI18n({ legacy: false, locale: 'fr-FR', missingWarn: false }),
            createVuetify({
              theme: { defaultTheme: 'nudger-v1', themes: vuetifyThemes },
            }),
          ],
        },
      })
      const { chartOption } = wrapper.vm as unknown as {
        chartOption: {
          xAxis: { data: string[] }
          series: { name: string; data: number[] }[]
        }
      }
      const markedLabels = (name: string) =>
        chartOption.xAxis.data.filter(
          (_label, index) =>
            chartOption.series.find(series => series.name === name)!.data[
              index
            ]! > 0
        )

      expect(chartOption.xAxis.data).toEqual(labels)
      expect(markedLabels('product')).toEqual([labels[2]])
      expect(markedLabels('average')).toEqual([labels[5]])
    }
  )
})
