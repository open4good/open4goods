import { mountSuspended, mockNuxtImport } from '@nuxt/test-utils/runtime'
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { ref } from 'vue'
import BrandShareChart from './BrandShareChart.vue'

// GOU-3370: the buckets must come from the SSR payload. With `server: false`
// the server rendered the empty state and the client hydrated the loading
// state, a hydration mismatch on the buying guides.
const { asyncDataSpy, ensureEChartsMock } = vi.hoisted(() => ({
  asyncDataSpy: vi.fn(),
  ensureEChartsMock: vi.fn(),
}))

vi.mock('~/utils/echarts-loader', () => ({
  ensureECharts: ensureEChartsMock,
}))

const aggregation = {
  name: 'attributes.referentielAttributes.BRAND',
  buckets: [
    { key: 'BOSCH', count: 120 },
    { key: 'SIEMENS', count: 80 },
  ],
}

mockNuxtImport('useAsyncData', () => async (...args: unknown[]) => {
  asyncDataSpy(...args)
  return { data: ref(aggregation), pending: ref(false) }
})

describe('BrandShareChart (GOU-3370)', () => {
  beforeEach(() => {
    asyncDataSpy.mockClear()
    ensureEChartsMock.mockReset()
    ensureEChartsMock.mockResolvedValue(null)
  })

  it('fetches the brand buckets during SSR', async () => {
    await mountSuspended(BrandShareChart, {
      props: { vertical: 'dishwashers' },
    })

    const options = asyncDataSpy.mock.calls[0]?.[2] as
      { server?: boolean } | undefined
    expect(options?.server).not.toBe(false)
  })

  it('renders the canvas, neither the empty state nor the skeleton, with payload data', async () => {
    const wrapper = await mountSuspended(BrandShareChart, {
      props: { vertical: 'dishwashers' },
    })

    expect(wrapper.find('.dataviz-chart__canvas').exists()).toBe(true)
    expect(wrapper.find('.dataviz-chart__empty').exists()).toBe(false)
    expect(wrapper.find('.v-skeleton-loader').exists()).toBe(false)
  })
})
