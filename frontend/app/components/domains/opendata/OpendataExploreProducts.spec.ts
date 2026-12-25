import { mountSuspended, registerEndpoint } from '@nuxt/test-utils/runtime'
import { beforeEach, describe, expect, it, vi } from 'vitest'

import OpendataExploreProducts from './OpendataExploreProducts.vue'

const trackOpenDataOutboundClick = vi.fn()

vi.mock('~/composables/useAnalytics', () => ({
  useAnalytics: () => ({ trackOpenDataOutboundClick }),
}))

vi.mock('vue-i18n', async importOriginal => ({
  ...(await importOriginal<typeof import('vue-i18n')>()),
  useI18n: () => ({
    t: (key: string) => key,
  }),
}))

vi.mock('~/composables/categories/useVerticalsLinks', () => ({
  useVerticalsLinks: async () => ({
    value: [
      { id: 'tv', href: '/televiseurs' },
      { id: 'washing-machine', href: '/waschmaschinen' },
    ],
  }),
}))

registerEndpoint('/api/opendata/explore', () => [
  {
    id: 'tv',
    products: [
      { gtin: '1234567890123', name: 'TV One', href: '/televiseurs/tv-one' },
    ],
  },
  // Products in error or absent: the category keeps its link.
  { id: 'washing-machine', products: [] },
  { id: 'oven', products: [] },
])

describe('OpendataExploreProducts', () => {
  beforeEach(() => trackOpenDataOutboundClick.mockClear())

  it('renders the category links and the plain GTIN of the products', async () => {
    const wrapper = await mountSuspended(OpendataExploreProducts, {
      props: { page: 'opendata' },
    })

    expect(wrapper.find('a[href="/televiseurs"]').exists()).toBe(true)
    expect(wrapper.find('a[href="/waschmaschinen"]').exists()).toBe(true)
    // Vertical not open in this edition: the label stays, without a link.
    expect(wrapper.find('[data-category="oven"] h3').text()).toBe(
      'opendata.explore.categories.oven'
    )
    expect(wrapper.find('[data-category="oven"] a').exists()).toBe(false)
    expect(wrapper.text()).toContain('1234567890123')
    expect(wrapper.find('[data-category="oven"] ul').exists()).toBe(false)
  })

  it('tracks category and product clicks without the GTIN', async () => {
    const wrapper = await mountSuspended(OpendataExploreProducts, {
      props: { page: 'gtin' },
    })

    await wrapper.find('a[href="/televiseurs/tv-one"]').trigger('click')
    expect(trackOpenDataOutboundClick).toHaveBeenCalledWith({
      block: 'explore-products',
      target: 'product',
      page: 'gtin',
      category: 'tv',
    })

    await wrapper.find('a[href="/televiseurs"]').trigger('click')
    expect(trackOpenDataOutboundClick).toHaveBeenLastCalledWith({
      block: 'explore-products',
      target: 'category',
      page: 'gtin',
      category: 'tv',
    })
  })
})
