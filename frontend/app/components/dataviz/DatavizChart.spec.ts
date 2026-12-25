import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import { createVuetify } from 'vuetify'
import { vuetifyPalettes, vuetifyThemes } from '~~/config/theme/palettes'
import { parseHexColor, rgbaColor } from '~/composables/useChartColors'
import DatavizChart from './DatavizChart.vue'

// GOU-3370: data hydrated from the SSR payload is present at mount, with no
// null -> value transition for the watcher: the chart must still be drawn.
const { ensureEChartsMock, initMock, setOptionMock } = vi.hoisted(() => ({
  ensureEChartsMock: vi.fn(),
  initMock: vi.fn(),
  setOptionMock: vi.fn(),
}))

vi.mock('~/utils/echarts-loader', () => ({
  ensureECharts: ensureEChartsMock,
}))

const preset = { id: 'brand-share', chartType: 'donut', title: 'Parts' }
const chartData = {
  chartType: 'donut',
  title: 'Parts',
  labels: ['BOSCH', 'SIEMENS'],
  values: [120, 80],
}

describe('DatavizChart (GOU-3370)', () => {
  beforeEach(() => {
    initMock.mockReset()
    setOptionMock.mockReset()
    initMock.mockReturnValue({
      setOption: setOptionMock,
      dispose: vi.fn(),
      resize: vi.fn(),
    })
    ensureEChartsMock.mockReset()
    ensureEChartsMock.mockResolvedValue({
      core: { use: vi.fn(), init: initMock },
      modules: [],
    })
  })

  it('draws the chart at mount when data is already present', async () => {
    const wrapper = await mountSuspended(DatavizChart, {
      props: { preset, chartData, loading: false },
    })
    await flushPromises()

    const canvas = wrapper.find('.dataviz-chart__canvas')
    expect(canvas.exists()).toBe(true)
    expect(initMock).toHaveBeenCalledTimes(1)
    expect(initMock).toHaveBeenCalledWith(canvas.element)
    expect(setOptionMock.mock.calls[0]?.[0].series[0].data).toEqual([
      { name: 'BOSCH', value: 120 },
      { name: 'SIEMENS', value: 80 },
    ])
  })

  // GOU-5149: the default grey of ECharts is unreadable on the dark theme.
  it.each(['donut', 'bar', 'scatter'])(
    'draws the texts of a %s in the label colour of the theme, and again after a change',
    async chartType => {
      const vuetify = createVuetify({
        theme: { defaultTheme: 'nudger-v1', themes: vuetifyThemes },
      })
      const wrapper = await mountSuspended(DatavizChart, {
        props: {
          preset,
          chartData: { ...chartData, chartType },
          loading: false,
        },
        global: { plugins: [[vuetify]] },
      })
      await flushPromises()

      for (const theme of ['nudger-v1', 'dark-v1', 'nudger-v1'] as const) {
        vuetify.theme.change(theme)
        await flushPromises()
        const palette = vuetifyPalettes[theme]
        const label = rgbaColor(parseHexColor(palette['chart-label']!))
        const grid = rgbaColor(parseHexColor(palette['chart-neutral']!), 0.35)
        const option = setOptionMock.mock.lastCall?.[0]
        if (chartType === 'donut') {
          expect(option.series[0].label.color, theme).toBe(label)
        } else {
          expect(option.xAxis.axisLabel.color, theme).toBe(label)
          expect(option.yAxis.axisLabel.color, theme).toBe(label)
          expect(option.yAxis.splitLine.lineStyle.color, theme).toBe(grid)
        }
      }
      expect(setOptionMock).toHaveBeenCalledTimes(3)
      wrapper.unmount()
    }
  )

  it('renders the empty state without drawing when there is no data', async () => {
    const wrapper = await mountSuspended(DatavizChart, {
      props: { preset, chartData: null, loading: false },
    })
    await flushPromises()

    expect(wrapper.find('.dataviz-chart__empty').exists()).toBe(true)
    // Vuetify strips the `text-` prefix: the theme key `text-neutral-soft` renders as this class (GOU-4144).
    expect(wrapper.find('.dataviz-chart__empty .v-icon').classes()).toContain(
      'text-text-neutral-soft'
    )
    expect(initMock).not.toHaveBeenCalled()
  })
})
