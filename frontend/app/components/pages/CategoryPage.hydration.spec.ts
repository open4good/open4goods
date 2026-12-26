import { mountSuspended, mockNuxtImport } from '@nuxt/test-utils/runtime'
import {
  describe,
  it,
  expect,
  vi,
  beforeAll,
  beforeEach,
  afterEach,
} from 'vitest'
import { ref, nextTick } from 'vue'
import { flushPromises } from '@vue/test-utils'
import { useNuxtApp, useRuntimeConfig } from '#app'
import CategoryPage from './CategoryPage.vue'

// GOU-2269: the SSR list must not be refetched (nor replaced by skeletons) at hydration.
const csrfFetchMock = vi.hoisted(() => vi.fn())

const category = {
  id: 'climatiseurs',
  verticalHomeTitle: 'Climatiseurs',
  subCategories: [],
  subsets: [],
}
const ssrProducts = {
  products: { data: [], total: 0 },
  aggregations: [],
}
const filterOptions = { global: [], impact: [], technical: [] }

vi.mock('~/composables/categories/useCategories', () => ({
  useCategories: () => ({
    currentCategory: ref(category),
    error: ref(null),
    selectCategoryBySlug: vi.fn(),
  }),
}))
vi.mock('~/composables/categories/useVerticalsLinks', () => ({
  useVerticalsLinks: async () => ref([]),
}))
// A hub without editorial file (GOU-2716) renders no block.
const asyncData = (key: string) => {
  if (key.startsWith('category-products')) return ssrProducts
  if (key.startsWith('category-hub')) return null
  return category
}
mockNuxtImport('useAsyncData', () => async (key: string) => ({
  data: ref(asyncData(key)),
  error: ref(null),
}))
mockNuxtImport('useLazyAsyncData', () => (key: string) => ({
  data: ref(key.includes('filter-options') ? filterOptions : filterOptions),
  execute: vi.fn().mockResolvedValue(undefined),
  status: ref('success'),
}))

const searchCalls = () =>
  csrfFetchMock.mock.calls.filter(([url]) => url === '/api/products/cards')

describe('CategoryPage hydration (GOU-2269)', () => {
  beforeEach(() => {
    csrfFetchMock.mockReset()
    csrfFetchMock.mockResolvedValue(ssrProducts)
    window.location.hash = ''
    ;(useNuxtApp() as unknown as { $fetch: unknown }).$fetch = csrfFetchMock
  })

  it('sends at most one silent search at mount and never shows skeletons', async () => {
    const wrapper = await mountSuspended(CategoryPage, {
      props: { slug: 'climatiseurs' },
      global: {
        stubs: {
          VNavigationDrawer: { template: '<div><slot /></div>' },
          VBottomSheet: true,
          VDialog: true,
        },
      },
    })
    await new Promise(resolve => setTimeout(resolve, 600))
    await nextTick()

    expect(searchCalls().length).toBe(1)
    expect(wrapper.find('.v-skeleton-loader').exists()).toBe(false)
  })

  // GOU-2805: the setup must not write the cookie (a Set-Cookie at SSR makes the page uncacheable).
  it('writes no filters cookie at setup when none was sent', async () => {
    document.cookie = 'category-page-filters-collapsed=; Max-Age=0; path=/'
    localStorage.removeItem('category-page-filters-collapsed')

    await mountSuspended(CategoryPage, {
      props: { slug: 'climatiseurs' },
      global: {
        stubs: {
          VNavigationDrawer: { template: '<div><slot /></div>' },
          VBottomSheet: true,
          VDialog: true,
        },
      },
    })
    await nextTick()

    expect(document.cookie).not.toContain('category-page-filters-collapsed')
  })

  // GOU-2825: the client writes the raw value (no JSON), read back by the server.
  it('writes the raw filters cookie on user action', async () => {
    document.cookie = 'category-page-filters-collapsed=; Max-Age=0; path=/'
    localStorage.removeItem('category-page-filters-collapsed')

    const wrapper = await mountSuspended(CategoryPage, {
      props: { slug: 'climatiseurs' },
      global: {
        stubs: {
          VNavigationDrawer: { template: '<div><slot /></div>' },
          VBottomSheet: true,
          VDialog: true,
        },
      },
    })
    const vm = wrapper.vm as unknown as { filtersCollapsed: boolean }

    vm.filtersCollapsed = true
    await nextTick()
    expect(document.cookie).toContain('category-page-filters-collapsed=true')

    vm.filtersCollapsed = false
    await nextTick()
    expect(document.cookie).toContain('category-page-filters-collapsed=false')
  })

  // GOU-2818: with the questions flag off, the block and its spacer must not render at all.
  describe('questions block', () => {
    const mountWithStubs = () =>
      mountSuspended(CategoryPage, {
        props: { slug: 'climatiseurs' },
        global: {
          stubs: {
            VNavigationDrawer: { template: '<div><slot /></div>' },
            VBottomSheet: true,
            VDialog: true,
          },
        },
      })

    afterEach(() => {
      useRuntimeConfig().public.questionsEnabled = false
    })

    it('renders no container when the flag is off', async () => {
      useRuntimeConfig().public.questionsEnabled = false

      const wrapper = await mountWithStubs()

      expect(wrapper.find('[data-test="category-question-ask"]').exists()).toBe(
        false
      )
    })

    it('renders the container and its button when the flag is on', async () => {
      useRuntimeConfig().public.questionsEnabled = true

      const wrapper = await mountWithStubs()

      expect(
        wrapper
          .find('[data-test="category-question-ask"]')
          .find('[data-test="question-ask-button"]')
          .exists()
      ).toBe(true)
    })
  })

  // GOU-4305: the card click is sent to Plausible with its page type and rank.
  describe('list-product-click', () => {
    const plausibleTrack = vi.fn()
    // The app starts in a hook of the test environment: not available before it.
    let app: { $plausible: unknown }
    let config: { plausible?: object }
    let original: readonly [unknown, object | undefined]

    beforeAll(() => {
      app = useNuxtApp() as unknown as typeof app
      config = useRuntimeConfig().public as typeof config
      original = [app.$plausible, config.plausible]
    })

    beforeEach(() => {
      app.$plausible = { trackEvent: plausibleTrack }
      config.plausible = { ...original[1], enabled: true }
      ssrProducts.products.data = [1, 2, 3].map(gtin => ({
        gtin,
        fullSlug: `/climatiseurs/${gtin}`,
      })) as never
    })

    afterEach(() => {
      app.$plausible = original[0]
      config.plausible = original[1]
      ssrProducts.products.data = []
      category.subCategories = []
      plausibleTrack.mockReset()
    })

    it.each([
      [null, 'category'],
      ['mobiles', 'subcategory'],
    ])('sends the rank of the card (sub-category %s)', async (sub, type) => {
      if (sub) {
        category.subCategories = [{ id: 'mobile', slug: sub }] as never
      }
      const wrapper = await mountSuspended(CategoryPage, {
        props: { slug: 'climatiseurs', subCategorySlug: sub },
        global: {
          stubs: {
            VNavigationDrawer: { template: '<div><slot /></div>' },
            VBottomSheet: true,
            VDialog: true,
          },
        },
      })

      await wrapper
        .find('[data-list-position="2"] [data-list-product-link]')
        .trigger('click')

      expect(plausibleTrack).toHaveBeenCalledWith('list-product-click', {
        props: { pageType: type, position: 2, vertical: 'climatiseurs' },
      })
    })
  })

  // GOU-4357, GOU-4544: the list cards render on category and sub-category pages.
  describe('list product cards', () => {
    const mountPage = async (sub: string | null = null) => {
      const wrapper = await mountSuspended(CategoryPage, {
        props: { slug: 'climatiseurs', subCategorySlug: sub },
        global: {
          stubs: {
            VNavigationDrawer: { template: '<div><slot /></div>' },
            VBottomSheet: true,
            VDialog: true,
          },
        },
      })
      await flushPromises()
      return wrapper
    }

    beforeEach(() => {
      ssrProducts.products.data = [1, 2, 3].map(gtin => ({
        gtin,
        fullSlug: `/climatiseurs/${gtin}`,
      })) as never
    })

    afterEach(() => {
      ssrProducts.products.data = []
      category.subCategories = []
    })

    it.each([null, 'mobiles'])(
      'renders the list cards (sub-category %s)',
      async sub => {
        if (sub) {
          category.subCategories = [{ id: 'mobile', slug: sub }] as never
        }

        const wrapper = await mountPage(sub)

        expect(
          wrapper.findAll('.list-product-grid [role="listitem"]')
        ).toHaveLength(3)
        expect(wrapper.findAll('.list-product-card')).toHaveLength(3)
      }
    )

    it('keeps the table view on desktop', async () => {
      const width = window.innerWidth
      window.innerWidth = 1440
      window.dispatchEvent(new Event('resize'))
      const wrapper = await mountPage()
      try {
        ;(wrapper.vm as unknown as { viewMode: string }).viewMode = 'table'
        // The view change refetches the products after a 250 ms debounce.
        await new Promise(resolve => setTimeout(resolve, 300))
        await flushPromises()

        expect(wrapper.find('.category-product-table').exists()).toBe(true)
        expect(wrapper.find('.list-product-grid').exists()).toBe(false)
      } finally {
        wrapper.unmount()
        window.innerWidth = width
        window.dispatchEvent(new Event('resize'))
      }
    })
  })
})
