import { mount } from '@vue/test-utils'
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
})
