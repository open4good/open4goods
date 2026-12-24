import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it } from 'vitest'
import type { ProductCardDto } from '~~/shared/api-client'
import NudgeToolStepRecommendations from './NudgeToolStepRecommendations.vue'

const mountStep = (props: {
  loading: boolean
  keepProducts?: boolean
  products?: ProductCardDto[]
}) =>
  mountSuspended(NudgeToolStepRecommendations, {
    props: { products: [{ gtin: 1 } as unknown as ProductCardDto], ...props },
    global: {
      stubs: {
        CategoryProductCardGrid: { template: '<div class="grid-stub" />' },
        VSkeletonLoader: { template: '<div class="skeleton-stub" />' },
      },
    },
  })

describe('NudgeToolStepRecommendations', () => {
  it('shows a skeleton during a search by default', async () => {
    const wrapper = await mountStep({ loading: true })
    expect(wrapper.find('.skeleton-stub').exists()).toBe(true)
    expect(wrapper.find('.grid-stub').exists()).toBe(false)
  })

  // On the home page the skeleton, not as high as the products, moved the page (GOU-5062).
  it('keeps the former products, out of reach, with keepProducts', async () => {
    const wrapper = await mountStep({ loading: true, keepProducts: true })
    expect(wrapper.find('.skeleton-stub').exists()).toBe(false)
    expect(wrapper.find('[inert] .grid-stub').exists()).toBe(true)

    await wrapper.setProps({ loading: false })
    expect(wrapper.find('.grid-stub').exists()).toBe(true)
    expect(wrapper.find('[inert]').exists()).toBe(false)
  })

  it('shows the skeleton when there is no former product to keep', async () => {
    const wrapper = await mountStep({
      loading: true,
      keepProducts: true,
      products: [],
    })
    expect(wrapper.find('.skeleton-stub').exists()).toBe(true)
  })
})
