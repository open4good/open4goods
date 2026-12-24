import { mountSuspended } from '@nuxt/test-utils/runtime'
import { flushPromises } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, ref } from 'vue'
import { useNuxtApp } from '#imports'
import type { ProductDto } from '~~/shared/api-client'
import { useHeroAlternative } from './useHeroAlternative'

const product = {
  gtin: 100,
  scores: { scores: { ECOSCORE: { value: 10 } } },
  offers: { bestNewOffer: { price: 500 } },
} as unknown as ProductDto

const card = (gtin: number, score: number) => ({
  gtin,
  fullSlug: `/phones/${gtin}`,
  scores: { scores: { ECOSCORE: { value: score } } },
  offers: { bestNewOffer: { price: 400 } },
})

describe('useHeroAlternative', () => {
  const fetchMock = vi.fn()
  let nuxtApp: ReturnType<typeof useNuxtApp>
  let originalFetch: typeof nuxtApp.$fetch

  beforeEach(() => {
    nuxtApp = useNuxtApp()
    originalFetch = nuxtApp.$fetch
    nuxtApp.$fetch = fetchMock as unknown as typeof nuxtApp.$fetch
  })

  afterEach(() => {
    nuxtApp.$fetch = originalFetch
    fetchMock.mockReset()
  })

  // GOU-5009: front-api ignores a `sort` without `sorts`, and answers 500 to 'DESC'.
  it('asks for the best rated candidates first', async () => {
    fetchMock.mockResolvedValue({
      products: { data: [card(1, 17), card(2, 12)] },
    })

    const wrapper = await mountSuspended(
      defineComponent({
        setup() {
          // No capacity nor blocking attribute rule for this category.
          const { alternative } = useHeroAlternative(
            ref(product),
            ref('hero-sort')
          )
          return () => h('p', String(alternative.value?.product.gtin))
        },
      })
    )
    await flushPromises()

    expect(fetchMock).toHaveBeenCalledTimes(1)
    expect(fetchMock.mock.calls[0]?.[0]).toBe('/api/products/cards')
    expect(fetchMock.mock.calls[0]?.[1]?.body).toMatchObject({
      verticalId: 'hero-sort',
      sort: { sorts: [{ field: 'scores.ECOSCORE.value', order: 'desc' }] },
    })
    expect(wrapper.text()).toBe('1')
  })
})
