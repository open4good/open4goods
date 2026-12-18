import { mountSuspended } from '@nuxt/test-utils/runtime'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import type { ProductCardDto } from '~~/shared/api-client'
import ListProductGrid from './ListProductGrid.vue'

const trackEventMock = vi.hoisted(() => vi.fn())
vi.mock('~/composables/useAnalytics', () => ({
  useAnalytics: () => ({
    trackEvent: trackEventMock,
    extractTokenFromLink: () => null,
    isClientContribLink: () => false,
    trackAffiliateClick: vi.fn(),
    trackProductRedirect: vi.fn(),
  }),
}))

const offer = (price: number, datasourceName: string) => ({
  price,
  currency: 'EUR' as const,
  datasourceName,
  url: `https://${datasourceName}.example/tv`,
})

const product = (overrides: Partial<ProductCardDto> = {}): ProductCardDto => ({
  gtin: 1,
  fullSlug: '/televiseurs/1-tv',
  base: { bestName: 'Téléviseur OLED 55 pouces', vertical: 'tv' },
  ...overrides,
})

describe('ListProductGrid (GOU-4357)', () => {
  beforeEach(() => {
    trackEventMock.mockReset()
  })

  it('sends list-product-click with the rank of the clicked card only', async () => {
    const products = [1, 2, 3].map(gtin =>
      product({
        gtin,
        fullSlug: `/televiseurs/${gtin}-tv`,
        offers: { bestNewOffer: offer(899, 'Fnac') },
      })
    )
    const wrapper = await mountSuspended(ListProductGrid, {
      props: {
        products,
        listTracking: { pageType: 'subcategory', vertical: 'tv', offset: 24 },
      },
    })

    expect(wrapper.findAll('[role="listitem"]')).toHaveLength(3)
    await wrapper
      .find('[data-list-position="2"] .product-price-rows__content')
      .trigger('click')
    await wrapper
      .find('[data-list-position="2"] [data-list-product-link]')
      .trigger('click')

    expect(trackEventMock.mock.calls).toEqual([
      [
        'list-product-click',
        { props: { pageType: 'subcategory', position: 26, vertical: 'tv' } },
      ],
    ])
  })
})
