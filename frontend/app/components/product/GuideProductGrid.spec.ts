import { mountSuspended } from '@nuxt/test-utils/runtime'
import { clearNuxtData, useNuxtApp, useRuntimeConfig } from '#imports'
import { flushPromises } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import GuideProductGrid from './GuideProductGrid.vue'
import { deserializeCategoryHashState } from '~/utils/_category-filter-state'

const trackEventMock = vi.hoisted(() => vi.fn())
const fetchCategoryByIdMock = vi.hoisted(() => vi.fn())
vi.mock('~/composables/categories/useCategories', () => ({
  useCategories: () => ({ fetchCategoryById: fetchCategoryByIdMock }),
}))
vi.mock('~/composables/useAnalytics', () => ({
  useAnalytics: () => ({ trackEvent: trackEventMock }),
}))

vi.mock('~/components/category/products/CategoryProductCardGrid.vue', () => ({
  default: { name: 'CategoryProductCardGridStub', template: '<div />' },
}))

describe('GuideProductGrid', () => {
  const fetchMock = vi.fn()
  // globalThis.$fetch is swapped on every SSR request: the component must use
  // the client of its own nuxtApp (GOU-1228).
  const globalFetchMock = vi.fn(() =>
    Promise.reject(new Error('globalThis.$fetch must not be used'))
  )
  const nuxtApp = useNuxtApp()
  const originalFetch = nuxtApp.$fetch
  // `listProductCardEnabled` is on by default (GOU-4362): the cases below cover the previous cards until their code
  // is removed, the flag block turns it on.
  const publicConfig = useRuntimeConfig().public as {
    listProductCardEnabled?: boolean
  }
  const originalListProductCard = publicConfig.listProductCardEnabled

  beforeEach(() => {
    publicConfig.listProductCardEnabled = false
    fetchMock.mockResolvedValue({ products: { data: [] } })
    nuxtApp.$fetch = fetchMock as unknown as typeof nuxtApp.$fetch
    vi.stubGlobal('$fetch', globalFetchMock)
  })

  afterEach(() => {
    publicConfig.listProductCardEnabled = originalListProductCard
    vi.unstubAllGlobals()
    nuxtApp.$fetch = originalFetch
    fetchMock.mockReset()
    globalFetchMock.mockClear()
    // The grid reuses a cached result of its key (getLazyHydrationCachedData).
    clearNuxtData()
  })

  it('searches products through the request client', async () => {
    await mountSuspended(GuideProductGrid, { props: { vertical: 'phones' } })
    await flushPromises()

    expect(fetchMock).toHaveBeenCalledWith(
      '/api/products/cards',
      expect.objectContaining({ method: 'POST' })
    )
    expect(globalFetchMock).not.toHaveBeenCalled()
  })

  it('always adds the offersCount filter when offers are required', async () => {
    const diagonal = {
      field: 'attributes.indexed.DIAGONALE_POUCES.numericValue',
      operator: 'range' as const,
      min: 55,
      max: 55,
    }
    await mountSuspended(GuideProductGrid, {
      props: { vertical: 'tv', filters: [diagonal], requireOffers: true },
    })
    await flushPromises()

    const body = fetchMock.mock.calls[0]![1].body
    expect(body.filters.filters).toEqual([
      diagonal,
      { field: 'offersCount', operator: 'range', min: 1 },
    ])
  })

  it('sends no filters by default (backward compatible)', async () => {
    await mountSuspended(GuideProductGrid, { props: { vertical: 'laptops' } })
    await flushPromises()

    expect(fetchMock.mock.calls[0]![1].body.filters).toBeUndefined()
  })

  it('renders nothing when empty and hideWhenEmpty is set', async () => {
    const wrapper = await mountSuspended(GuideProductGrid, {
      props: { vertical: 'tv', hideWhenEmpty: true },
    })
    await flushPromises()

    expect(wrapper.find('.guide-product-grid__empty').exists()).toBe(false)
  })

  // GOU-4313: a widget sits in a text, under the image of the page.
  it('renders no card as a priority image', async () => {
    fetchMock.mockResolvedValue({
      products: { data: [{ gtin: 1 }] },
    })
    const wrapper = await mountSuspended(GuideProductGrid, {
      props: { vertical: 'televisions' },
    })
    await flushPromises()

    const grid = wrapper.findComponent({
      name: 'CategoryProductCardGridStub',
    })
    expect(grid.vm.$attrs).toMatchObject({ 'priority-count': 0 })
  })

  // GOU-4321: about 3 KB a product in the payload of an article, unused by the cards.
  it('drops the offers by condition of the products it renders', async () => {
    fetchMock.mockResolvedValue({
      products: {
        data: [
          {
            gtin: 1,
            offers: {
              offersCount: 2,
              bestPrice: { price: 399, currency: 'EUR' },
              offersByCondition: { NEW: [{ price: 399 }, { price: 449 }] },
            },
          },
          { gtin: 2 },
        ],
      },
    })
    const wrapper = await mountSuspended(GuideProductGrid, {
      props: { vertical: 'televisions' },
    })
    await flushPromises()

    const grid = wrapper.findComponent({
      name: 'CategoryProductCardGridStub',
    })
    expect(grid.vm.$attrs.products).toEqual([
      {
        gtin: 1,
        offers: {
          offersCount: 2,
          bestPrice: { price: 399, currency: 'EUR' },
        },
      },
      { gtin: 2 },
    ])
  })

  describe('distinctModels', () => {
    const card = (
      gtin: number,
      brand: string | null,
      model: string | null
    ) => ({
      gtin,
      identity: { brand, model },
    })

    it('keeps one product per brand and model, in ranking order', async () => {
      fetchMock.mockResolvedValue({
        products: {
          data: [
            card(1, 'ONEPLUS', 'ONEPLUS NORD 6'),
            card(2, 'OnePlus', 'OnePlus Nord 6 '),
            card(3, 'ONEPLUS', 'ONEPLUS NORD 6'),
            card(4, 'CROSSCALL', 'STELLAR-M6'),
            card(5, null, null),
            card(6, 'CROSSCALL', 'CORE-X5'),
          ],
        },
      })
      const wrapper = await mountSuspended(GuideProductGrid, {
        // As MDC passes it: kebab-case attribute, string value.
        props: { vertical: 'smartphones', top: 3, 'distinct-models': 'true' },
      })
      await flushPromises()

      expect(fetchMock.mock.calls[0]![1].body.pageSize).toBe(15)
      const grid = wrapper.findComponent({
        name: 'CategoryProductCardGridStub',
      })
      const products = grid.vm.$attrs.products as Array<{ gtin: number }>
      expect(products.map(product => product.gtin)).toEqual([1, 4, 5])
    })

    it('reads only `top` products when not set', async () => {
      await mountSuspended(GuideProductGrid, {
        props: { vertical: 'smartphones', top: 3 },
      })
      await flushPromises()

      expect(fetchMock.mock.calls[0]![1].body.pageSize).toBe(3)
    })
  })

  describe('excludeGtins', () => {
    it('drops the excluded products and reads as many more', async () => {
      fetchMock.mockResolvedValue({
        products: {
          data: [
            { gtin: 1, identity: { brand: 'MOTOROLA', model: 'XT2523-3' } },
            { gtin: 2, identity: { brand: 'MOTOROLA', model: 'PB6L0055IT' } },
            { gtin: 3, identity: { brand: 'UNIHERTZ', model: 'TITAN 2' } },
            { gtin: 4, identity: { brand: 'UNIHERTZ', model: 'TITAN 2' } },
            { gtin: 5, identity: { brand: 'UNIHERTZ', model: 'JELLY 2E' } },
          ],
        },
      })
      const wrapper = await mountSuspended(GuideProductGrid, {
        // As MDC passes it: kebab-case attributes, string values.
        props: {
          vertical: 'smartphones',
          top: 3,
          'distinct-models': 'true',
          'exclude-gtins': ' 2 ,',
        },
      })
      await flushPromises()

      expect(fetchMock.mock.calls[0]![1].body.pageSize).toBe(16)
      const grid = wrapper.findComponent({
        name: 'CategoryProductCardGridStub',
      })
      const products = grid.vm.$attrs.products as Array<{ gtin: number }>
      expect(products.map(product => product.gtin)).toEqual([1, 3, 5])
    })

    it('keeps `top` products without distinctModels', async () => {
      fetchMock.mockResolvedValue({
        products: { data: [{ gtin: 1 }, { gtin: 2 }, { gtin: 3 }] },
      })
      const wrapper = await mountSuspended(GuideProductGrid, {
        props: { vertical: 'smartphones', top: 2, excludeGtins: [1] },
      })
      await flushPromises()

      expect(fetchMock.mock.calls[0]![1].body.pageSize).toBe(3)
      const grid = wrapper.findComponent({
        name: 'CategoryProductCardGridStub',
      })
      const products = grid.vm.$attrs.products as Array<{ gtin: number }>
      expect(products.map(product => product.gtin)).toEqual([2, 3])
    })
  })

  describe('subcategory', () => {
    const subCategoryCategory = {
      verticalHomeUrl: 'lave-vaisselle',
      subCategories: [
        {
          id: 'dishwasher_45',
          slug: 'lave-vaisselle-45-cm',
          activatedFilters: [
            {
              field: 'attributes.indexed.WIDTH.numericValue',
              operator: 'GREATER_THAN_OR_EQUAL',
              value: '43',
            },
          ],
        },
      ],
      subsets: [
        {
          id: 'capacity_standard',
          group: 'capacity',
          criterias: [
            {
              field: 'attributes.indexed.PLACE_SETTINGS.numericValue',
              operator: 'GREATER_THAN_OR_EQUAL',
              value: '10',
            },
            {
              field: 'attributes.indexed.PLACE_SETTINGS.numericValue',
              operator: 'LOWER_THAN',
              value: '14',
            },
          ],
        },
      ],
    }
    beforeEach(() => {
      fetchCategoryByIdMock.mockResolvedValue(subCategoryCategory)
    })

    it('applies activatedFilters, forces offers and sorts by impact score', async () => {
      const extra = { field: 'x', operator: 'term' as const, terms: ['a'] }
      const wrapper = await mountSuspended(GuideProductGrid, {
        props: {
          vertical: 'dishwasher-sub',
          subcategory: 'dishwasher_45',
          filters: [extra],
        },
      })
      await flushPromises()

      const searches = fetchMock.mock.calls.filter(
        c => c[0] === '/api/products/cards'
      )
      expect(searches).toHaveLength(1)
      const body = searches[0]![1].body
      expect(body.filters.filters).toEqual([
        expect.objectContaining({
          field: 'attributes.indexed.WIDTH.numericValue',
        }),
        extra,
        { field: 'offersCount', operator: 'range', min: 1 },
      ])
      expect(body.sort.sorts[0].order).toBe('desc')
      expect(wrapper.exists()).toBe(true)
    })

    it('resolves a vertical subset id to its criteria (GOU-3343)', async () => {
      fetchMock.mockResolvedValue({
        products: { data: [{ gtin: 1, identity: {} }] },
      })
      const wrapper = await mountSuspended(GuideProductGrid, {
        props: {
          vertical: 'dishwasher-subset',
          subcategory: 'capacity_standard',
        },
      })
      await flushPromises()

      const searches = fetchMock.mock.calls.filter(
        c => c[0] === '/api/products/cards'
      )
      expect(searches).toHaveLength(1)
      expect(searches[0]![1].body.filters.filters).toEqual([
        {
          field: 'attributes.indexed.PLACE_SETTINGS.numericValue',
          operator: 'range',
          min: 10,
          max: 14,
          maxExclusive: true,
        },
        { field: 'offersCount', operator: 'range', min: 1 },
      ])
      const href = wrapper
        .find('a[data-widget-target="see-all"]')
        .attributes('href')
      expect(href).toMatch(/^\/lave-vaisselle#state-/)
      expect(
        deserializeCategoryHashState(href!.split('#')[1])?.activeSubsets
      ).toEqual(['capacity_standard'])
    })

    it('renders nothing and warns for an unknown subcategory', async () => {
      const warn = vi.spyOn(console, 'warn').mockImplementation(() => {})
      const wrapper = await mountSuspended(GuideProductGrid, {
        props: { vertical: 'dishwasher-unk', subcategory: 'inconnue' },
      })
      await flushPromises()

      expect(wrapper.find('.guide-product-grid').exists()).toBe(false)
      expect(
        fetchMock.mock.calls.some(c => c[0] === '/api/products/cards')
      ).toBe(false)
      expect(warn).toHaveBeenCalled()
      warn.mockRestore()
    })

    it('renders the see-all link and tracks clicks', async () => {
      fetchMock.mockResolvedValue({
        products: { data: [{ gtin: 1, identity: {} }] },
      })
      const wrapper = await mountSuspended(GuideProductGrid, {
        props: { vertical: 'dishwasher-link', subcategory: 'dishwasher_45' },
      })
      await flushPromises()

      const link = wrapper.find('a[data-widget-target="see-all"]')
      expect(link.attributes('href')).toBe(
        '/lave-vaisselle/lave-vaisselle-45-cm'
      )
      await link.trigger('click')

      expect(trackEventMock).toHaveBeenCalledWith('product-widget-click', {
        props: {
          page: expect.any(String),
          vertical: 'dishwasher-link',
          subcategory: 'dishwasher_45',
          target: 'see-all',
        },
      })
    })
  })

  // GOU-4305: the grid sends `list-product-click` with the page type of the widget.
  it.each([
    [undefined, 'guide'],
    ['article', 'article'],
  ] as const)(
    'gives the grid its list tracking (%s)',
    async (pageType, expected) => {
      fetchMock.mockResolvedValue({ products: { data: [{ gtin: 1 }] } })
      const wrapper = await mountSuspended(GuideProductGrid, {
        props: { vertical: 'tv-click', listPageType: pageType },
      })
      await flushPromises()

      const grid = wrapper.findComponent({
        name: 'CategoryProductCardGridStub',
      })
      expect(grid.vm.$attrs['list-tracking']).toEqual({
        pageType: expected,
        vertical: 'tv-click',
      })
    }
  )

  // GOU-4359: behind `listProductCardEnabled` the grid renders the list cards; both events stay emitted.
  describe('list product card flag', () => {
    const config = useRuntimeConfig().public as {
      listProductCardEnabled?: boolean
    }
    const products = [1, 2].map(gtin => ({
      gtin,
      fullSlug: `/televiseurs/${gtin}-tv`,
      base: { bestName: `TV ${gtin}`, vertical: 'tv' },
    }))

    afterEach(() => {
      config.listProductCardEnabled = false
    })

    it('keeps the current cards when the flag is off', async () => {
      config.listProductCardEnabled = false
      fetchMock.mockResolvedValue({ products: { data: products } })
      const wrapper = await mountSuspended(GuideProductGrid, {
        props: { vertical: 'tv-flag-off' },
      })
      await flushPromises()

      expect(wrapper.find('.list-product-grid').exists()).toBe(false)
      expect(
        wrapper.findComponent({ name: 'CategoryProductCardGridStub' }).exists()
      ).toBe(true)
    })

    it.each([
      [undefined, 'h3'],
      ['Notre sélection', 'h4'],
    ] as const)(
      'puts the card names one level under the widget title (%s)',
      async (title, tag) => {
        config.listProductCardEnabled = true
        fetchMock.mockResolvedValue({ products: { data: products } })
        const wrapper = await mountSuspended(GuideProductGrid, {
          props: { vertical: `tv-flag-title-${tag}`, title },
        })
        await flushPromises()

        expect(
          wrapper.findAll(`.list-product-grid ${tag}.list-product-card__title`)
        ).toHaveLength(2)
      }
    )

    it.each([
      [undefined, 'guide'],
      ['article', 'article'],
    ] as const)(
      'renders the list cards and sends both events on click (%s)',
      async (listPageType, expected) => {
        config.listProductCardEnabled = true
        fetchMock.mockResolvedValue({ products: { data: products } })
        const wrapper = await mountSuspended(GuideProductGrid, {
          props: { vertical: 'tv-flag-on', listPageType },
        })
        await flushPromises()

        expect(
          wrapper
            .findComponent({ name: 'CategoryProductCardGridStub' })
            .exists()
        ).toBe(false)
        expect(
          wrapper.findAll('.list-product-grid [role="listitem"]')
        ).toHaveLength(2)

        trackEventMock.mockClear()
        await wrapper
          .find('[data-list-position="2"] [data-list-product-link]')
          .trigger('click')

        // One click, one event of each name: no double emission through bubbling.
        const sent = trackEventMock.mock.calls.map(([name]) => name)
        expect(
          sent.filter(name => name === 'product-widget-click')
        ).toHaveLength(1)
        expect(sent.filter(name => name === 'list-product-click')).toHaveLength(
          1
        )
        expect(trackEventMock).toHaveBeenCalledWith('product-widget-click', {
          props: {
            page: expect.any(String),
            vertical: 'tv-flag-on',
            subcategory: '',
            target: 'product',
          },
        })
        expect(trackEventMock).toHaveBeenCalledWith('list-product-click', {
          props: { pageType: expected, position: 2, vertical: 'tv-flag-on' },
        })
      }
    )
  })

  describe('seeAllCategory', () => {
    it('links "Voir tout" to the category page without subcategory', async () => {
      fetchCategoryByIdMock.mockResolvedValue({ verticalHomeUrl: '/fours/' })
      fetchMock.mockResolvedValue({
        products: { data: [{ gtin: 1, identity: {} }] },
      })
      const wrapper = await mountSuspended(GuideProductGrid, {
        props: { vertical: 'oven-see-all', seeAllCategory: true },
      })
      await flushPromises()

      expect(fetchCategoryByIdMock).toHaveBeenCalledWith('oven-see-all')
      expect(
        wrapper.find('a[data-widget-target="see-all"]').attributes('href')
      ).toBe('/fours')
    })

    it('renders no see-all link when the category fails to load', async () => {
      fetchCategoryByIdMock.mockRejectedValue(new Error('down'))
      const errorSpy = vi.spyOn(console, 'error').mockImplementation(() => {})
      fetchMock.mockResolvedValue({
        products: { data: [{ gtin: 1, identity: {} }] },
      })
      const wrapper = await mountSuspended(GuideProductGrid, {
        props: { vertical: 'oven-see-all-down', seeAllCategory: true },
      })
      await flushPromises()

      expect(wrapper.find('a[data-widget-target="see-all"]').exists()).toBe(
        false
      )
      errorSpy.mockRestore()
    })
  })

  describe('title', () => {
    it('renders the title only when provided', async () => {
      fetchMock.mockResolvedValue({
        products: { data: [{ gtin: 1, identity: {} }] },
      })
      const withTitle = await mountSuspended(GuideProductGrid, {
        props: { vertical: 'title-a', title: 'Les mieux notés' },
      })
      await flushPromises()
      expect(withTitle.find('[data-test="widget-title"]').text()).toBe(
        'Les mieux notés'
      )

      const without = await mountSuspended(GuideProductGrid, {
        props: { vertical: 'title-b' },
      })
      await flushPromises()
      expect(without.find('[data-test="widget-title"]').exists()).toBe(false)
    })
  })
})
