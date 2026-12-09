import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { flushPromises } from '@vue/test-utils'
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
