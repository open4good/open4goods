import { mountSuspended } from '@nuxt/test-utils/runtime'
import { describe, expect, it, vi } from 'vitest'
import type { ProductCardDto } from '~~/shared/api-client'
import ListProductCard from './ListProductCard.vue'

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

const offerRows = (wrapper: Awaited<ReturnType<typeof mountSuspended>>) =>
  wrapper.findAll('.product-price-rows__row')

describe('ListProductCard (GOU-4357)', () => {
  it('shows one offer line, the new one first, and the name as card link', async () => {
    const wrapper = await mountSuspended(ListProductCard, {
      props: {
        product: product({
          offers: {
            bestNewOffer: offer(899, 'Fnac'),
            bestOccasionOffer: offer(650, 'Rakuten'),
          },
        }),
      },
    })

    expect(offerRows(wrapper)).toHaveLength(1)
    expect(offerRows(wrapper)[0]!.classes()).toContain(
      'product-price-rows__row--new'
    )
    expect(wrapper.find('.product-price-rows__merchant').text()).toBe('Fnac')
    expect(wrapper.find('.list-product-card__title').text()).toBe(
      'Téléviseur OLED 55 pouces'
    )
    expect(wrapper.find('.impact-score-note--list').exists()).toBe(true)
    expect(
      wrapper.find('[data-list-product-link]').attributes('aria-label')
    ).toBe('Téléviseur OLED 55 pouces')
    expect(wrapper.find('.list-product-card__see-product').exists()).toBe(false)
  })

  it('shows the occasion line when there is no new offer', async () => {
    const wrapper = await mountSuspended(ListProductCard, {
      props: {
        product: product({
          offers: { bestOccasionOffer: offer(650, 'Rakuten') },
        }),
      },
    })

    expect(offerRows(wrapper)).toHaveLength(1)
    expect(offerRows(wrapper)[0]!.classes()).toContain(
      'product-price-rows__row--occasion'
    )
  })

  it('links to the product page without any offer', async () => {
    const wrapper = await mountSuspended(ListProductCard, {
      props: {
        product: product({
          offers: { bestPrice: { ...offer(899, 'Fnac'), quantityInStock: 0 } },
        }),
        nofollowLinks: true,
      },
    })

    expect(offerRows(wrapper)).toHaveLength(0)
    const link = wrapper.find('.list-product-card__see-product')
    expect(link.text()).toBe('Voir la fiche')
    expect(link.attributes('href')).toBe('/televiseurs/1-tv')
    expect(link.attributes('rel')).toBe('nofollow')
    // Duplicate of the card link: neither focusable nor announced.
    expect(link.attributes('tabindex')).toBe('-1')
    expect(link.attributes('aria-hidden')).toBe('true')
  })

  it('links to the product page when the new offer has no usable price', async () => {
    const wrapper = await mountSuspended(ListProductCard, {
      props: {
        product: product({
          offers: {
            bestNewOffer: {
              currency: 'EUR',
              datasourceName: 'Fnac',
              shortPrice: ' ',
            },
          },
        }),
      },
    })

    expect(offerRows(wrapper)).toHaveLength(0)
    expect(wrapper.find('.list-product-card__see-product').exists()).toBe(true)
  })

  it('renders no link without a product URL', async () => {
    const wrapper = await mountSuspended(ListProductCard, {
      props: { product: product({ fullSlug: undefined }) },
    })

    expect(wrapper.find('a').exists()).toBe(false)
    expect(wrapper.find('.list-product-card__title').exists()).toBe(true)
  })

  it('reserves a 96 x 96 image box', async () => {
    const wrapper = await mountSuspended(ListProductCard, {
      props: {
        product: product({
          resources: { coverImagePath: '/images/1-tv.webp' },
        }),
      },
    })

    const image = wrapper.find('.list-product-card__image img')
    expect(image.attributes('width')).toBe('96')
    expect(image.attributes('height')).toBe('96')
  })

  it('shows the colours of its line, each leading to its page (GOU-5763)', async () => {
    const colors = [
      {
        gtin: '1',
        color: 'BLACK',
        label: 'Noir',
        fullSlug: '/smartphones/1-s25-noir',
      },
      {
        gtin: '2',
        color: 'BLUE',
        label: 'Bleu',
        fullSlug: '/smartphones/2-s25-bleu',
      },
    ]
    const mountLine = (shown: typeof colors) =>
      mountSuspended(ListProductCard, {
        props: {
          product: product({
            names: { cardName: 'Samsung Galaxy S25 128 Go' },
            offers: { line: { offersCount: 60, colors: shown } },
          }),
        },
      })

    const links = (await mountLine(colors)).findAll('.product-line-colors a')
    expect(links.map(link => link.attributes('href'))).toEqual(
      colors.map(color => color.fullSlug)
    )
    expect(links[1]!.attributes('aria-label')).toBe(
      'Samsung Galaxy S25 128 Go, Bleu'
    )
    expect(links[1]!.attributes()).toHaveProperty('data-list-product-link')

    // One colour is not a choice; a page without a line has none.
    for (const wrapper of [
      await mountLine(colors.slice(0, 1)),
      await mountSuspended(ListProductCard, { props: { product: product() } }),
    ]) {
      expect(wrapper.find('.product-line-colors').exists()).toBe(false)
    }
  })
})
