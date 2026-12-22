import { mountSuspended } from '@nuxt/test-utils/runtime'
import { clearNuxtData, useNuxtApp } from '#imports'
import { flushPromises } from '@vue/test-utils'
import {
  afterEach,
  beforeAll,
  beforeEach,
  describe,
  expect,
  it,
  vi,
} from 'vitest'
import TopRatedInset from './TopRatedInset.vue'

const trackEventMock = vi.hoisted(() => vi.fn())
const trackProductRedirectMock = vi.hoisted(() => vi.fn())
const trackAffiliateClickMock = vi.hoisted(() => vi.fn())
const fetchCategoryByIdMock = vi.hoisted(() => vi.fn())
vi.mock('~/composables/categories/useCategories', () => ({
  useCategories: () => ({ fetchCategoryById: fetchCategoryByIdMock }),
}))
vi.mock('~/composables/useAnalytics', () => ({
  useAnalytics: () => ({
    trackEvent: trackEventMock,
    trackProductRedirect: trackProductRedirectMock,
    trackAffiliateClick: trackAffiliateClickMock,
    extractTokenFromLink: (link?: string | null) =>
      link?.split('/').filter(Boolean).pop() ?? null,
    isClientContribLink: (link?: string | null) =>
      Boolean(link?.startsWith('/contrib/')),
  }),
}))

// A product rated in V2, with one new offer behind an affiliate link.
const rated = (gtin: number) => ({
  gtin,
  fullSlug: `/televiseurs/${gtin}-tv`,
  base: { bestName: `TV ${gtin}`, vertical: 'tv' },
  scores: {
    scores: { ECOSCORE: { value: 16 } },
    impactScore: { status: 'RATED', currentMethodologyVersion: 2 },
  },
  offers: {
    offersCount: 1,
    bestNewOffer: {
      price: 499,
      currency: 'EUR',
      condition: 'NEW',
      datasourceName: 'Carrefour',
      affiliationToken: `tok-${gtin}`,
    },
  },
})

describe('TopRatedInset', () => {
  const fetchMock = vi.fn()
  // The app starts in a hook of the test environment: not available before it.
  let nuxtApp: ReturnType<typeof useNuxtApp>
  let originalFetch: typeof nuxtApp.$fetch

  beforeAll(() => {
    nuxtApp = useNuxtApp()
    originalFetch = nuxtApp.$fetch
  })

  beforeEach(() => {
    // 1 December in Paris, still 30 November in UTC.
    vi.useFakeTimers({ toFake: ['Date'] })
    vi.setSystemTime(new Date('2026-11-30T23:30:00Z'))
    fetchCategoryByIdMock.mockResolvedValue({
      verticalHomeTitle: 'Téléviseurs',
      verticalHomeUrl: 'televiseurs',
    })
    nuxtApp.$fetch = fetchMock as unknown as typeof nuxtApp.$fetch
  })

  afterEach(() => {
    vi.useRealTimers()
    nuxtApp.$fetch = originalFetch
    fetchMock.mockReset()
    fetchCategoryByIdMock.mockReset()
    trackEventMock.mockClear()
    trackProductRedirectMock.mockClear()
    trackAffiliateClickMock.mockClear()
    clearNuxtData()
  })

  const mountInset = async (vertical: string) => {
    const wrapper = await mountSuspended(TopRatedInset, {
      props: { vertical, pageType: 'article' },
    })
    await flushPromises()
    return wrapper
  }

  it('renders variant B: titled aside, 2 cards, full ranking link and disclosure', async () => {
    fetchMock.mockResolvedValue({
      products: {
        data: [rated(1), rated(2), rated(3)],
        page: { totalElements: 2179 },
      },
    })
    const wrapper = await mountInset('tv-b')

    const aside = wrapper.find('aside[data-test="top-rated-inset"]')
    expect(aside.exists()).toBe(true)
    const heading = aside.find('h2')
    expect(heading.text()).toBe(
      'Téléviseurs : le haut du classement Impact Score'
    )
    expect(aside.attributes('aria-labelledby')).toBe(heading.attributes('id'))
    expect(aside.findAll('[data-list-position]')).toHaveLength(2)
    // French groups thousands with a narrow no-break space (U+202F).
    expect(aside.find('.top-rated-inset__lead').text()).toBe(
      'Au 1er décembre 2026, les 2 meilleures notes Impact Score sur 20 parmi les 2\u202f179 produits avec au moins une offre.'
    )
    const seeAll = aside.find('[data-widget-target="see-all"]')
    expect(seeAll.text()).toBe('Voir le classement complet')
    expect(seeAll.attributes('href')).toBe('/televiseurs')
    expect(aside.find('.top-rated-inset__disclosure').text()).toContain(
      'sans effet sur le classement'
    )
    expect(aside.find('.top-rated-inset__policy').text()).toBe(
      'Classement et référencement'
    )
    const body = fetchMock.mock.calls[0]![1].body
    expect(body.verticalId).toBe('tv-b')
    expect(body.filters.filters).toContainEqual({
      field: 'offersCount',
      operator: 'range',
      min: 1,
    })
  })

  it('writes the singular lead when one product remains', async () => {
    fetchMock.mockResolvedValue({
      products: { data: [rated(1)], page: { totalElements: 12 } },
    })
    const wrapper = await mountInset('tv-one')

    expect(wrapper.find('.top-rated-inset__lead').text()).toBe(
      'Au 1er décembre 2026, la meilleure note Impact Score sur 20 parmi les 12 produits avec au moins une offre.'
    )
  })

  it('is absent from the HTML without product', async () => {
    fetchMock.mockResolvedValue({
      products: { data: [], page: { totalElements: 0 } },
    })
    const wrapper = await mountInset('tv-empty')

    expect(wrapper.find('[data-test="top-rated-inset"]').exists()).toBe(false)
    expect(wrapper.find('h2').exists()).toBe(false)
    expect(wrapper.text()).toBe('')
  })

  it('sends its placement with the card and merchant click events', async () => {
    fetchMock.mockResolvedValue({
      products: { data: [rated(1), rated(2)], page: { totalElements: 50 } },
    })
    const wrapper = await mountInset('tv-clicks')

    await wrapper
      .find('[data-list-position="2"] [data-list-product-link]')
      .trigger('click')
    expect(trackEventMock).toHaveBeenCalledWith(
      'product-widget-click',
      expect.objectContaining({
        props: expect.objectContaining({ placement: 'top-rated-inset' }),
      })
    )
    expect(trackEventMock).toHaveBeenCalledWith('list-product-click', {
      props: {
        pageType: 'article',
        position: 2,
        vertical: 'tv-clicks',
        placement: 'top-rated-inset',
      },
    })

    await wrapper
      .find('[data-list-position="1"] a.product-price-rows__content')
      .trigger('click')
    expect(trackProductRedirectMock).toHaveBeenCalledWith({
      token: 'tok-1',
      placement: 'top-rated-inset',
      source: 'Carrefour',
      url: '/contrib/tok-1',
    })
    expect(trackAffiliateClickMock).toHaveBeenCalledWith(
      expect.objectContaining({
        token: 'tok-1',
        placement: 'top-rated-inset',
        productId: 1,
      })
    )
  })
})
