import { mountSuspended } from '@nuxt/test-utils/runtime'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import EprelDetailsTable from './EprelDetailsTable.vue'

const mountWithEndDate = (onMarketEndDate: string) =>
  mountSuspended(EprelDetailsTable, {
    props: {
      eprelData: { eprelDatas: { onMarketEndDate: new Date(onMarketEndDate) } },
    } as never,
  })

describe('EprelDetailsTable', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] })
    vi.setSystemTime(new Date('2025-02-15T12:00:00Z'))
  })

  afterEach(() => {
    vi.useRealTimers()
  })

  it('shows the years and months since the end of sale', async () => {
    const { $i18n } = useNuxtApp()
    const wrapper = await mountWithEndDate('2022-11-10T00:00:00Z')

    expect(wrapper.find('.v-chip').text()).toBe(
      [
        $i18n.t('common.count.years', { count: 2 }, 2),
        $i18n.t('common.count.months', { count: 3 }, 3),
      ].join(' ')
    )
  })

  it('shows no duration while the product is still sold', async () => {
    const wrapper = await mountWithEndDate('2025-06-01T00:00:00Z')

    expect(wrapper.find('.v-chip').exists()).toBe(false)
  })
})
