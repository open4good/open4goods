import { mountSuspended, mockNuxtImport } from '@nuxt/test-utils/runtime'
import { describe, it, expect, vi, beforeEach } from 'vitest'
import SearchSuggestField from './SearchSuggestField.vue'
import { nextTick, ref } from 'vue'
import type {
  CategorySuggestionItem,
  ProductSuggestionItem,
  SuggestionItem,
} from '~/types/search-suggest'

interface ComponentVM {
  categories: CategorySuggestionItem[]
  products: ProductSuggestionItem[]
  internalSearch: string
  menu: boolean
  isFieldFocused: boolean
  handleSelection: (item: SuggestionItem) => Promise<void>
  loadSuggestions: (query: string) => Promise<void>
  handleScannerDecode: (rawValue: string | null) => void
}

// Mock dependencies
const fetchMock = vi.fn()

vi.mock('vue-i18n', async importOriginal => ({
  ...(await importOriginal<typeof import('vue-i18n')>()),
  useI18n: () => ({
    t: (key: string): string => key,
    n: (value: number, options?: Intl.NumberFormatOptions): string => {
      if (options?.style === 'currency' && options.currency) {
        return `${value} ${options.currency}`
      }
      return String(value)
    },
    locale: { value: 'en-US' },
  }),
}))

const smAndDownMock = ref(false)

vi.mock('vuetify', async importOriginal => {
  const actual = await importOriginal<typeof import('vuetify')>()

  return {
    ...actual,
    useDisplay: () => ({ ...actual.useDisplay(), smAndDown: smAndDownMock }),
  }
})

const pushMock = vi.fn()
const replaceMock = vi.fn()
mockNuxtImport('useRouter', original => {
  return () => ({
    ...original(),
    push: pushMock,
    replace: replaceMock,
    currentRoute: { value: { path: '/' } },
  })
})

describe('SearchSuggestField', () => {
  beforeEach(() => {
    // Not at the top of the file: the app replaces `$fetch` when it starts.
    vi.stubGlobal('$fetch', fetchMock)
    fetchMock.mockReset()
    pushMock.mockReset()
    smAndDownMock.value = false
  })

  it('fetches and displays suggestions when typing, and does NOT update input on selection', async () => {
    const wrapper = await mountSuspended(SearchSuggestField, {
      props: {
        modelValue: '',
        label: 'Search',
        placeholder: 'Search...',
        ariaLabel: 'Search',
      },
    })

    fetchMock.mockResolvedValue({
      categoryMatches: [
        {
          verticalId: 'test-vertical',
          verticalHomeTitle: 'Test Category',
          verticalHomeUrl: '/category/test',
          imageSmall: '/cat.jpg',
        },
      ],
      productMatches: [],
    })

    const input = wrapper.find('input')
    await input.setValue('apple')
    await nextTick()

    // Wait for debounce (300ms)
    await new Promise(resolve => setTimeout(resolve, 350))
    await nextTick()

    expect(fetchMock).toHaveBeenCalledWith(
      '/api/products/suggest',
      expect.objectContaining({
        params: { query: 'apple' },
      })
    )

    const vm = wrapper.vm as unknown as ComponentVM
    // Simulate API return processing (since we stubbed $fetch, we rely on the component successfully handling the promise)
    // Wait for component to update state
    await nextTick()

    // Check if category loaded
    expect(vm.categories.length).toBe(1)

    // Simulate selection of the category
    await vm.handleSelection(vm.categories[0]!)

    // Verify Redirect
    expect(pushMock).toHaveBeenCalledWith('/category/test')

    // Verify Input did NOT change
    expect(vm.internalSearch).toBe('apple')
    expect(input.element.value).toBe('apple')
  })

  it('redirects to product page on product selection', async () => {
    const wrapper = await mountSuspended(SearchSuggestField, {
      props: {
        modelValue: 'bread',
        label: 'Search',
        placeholder: 'Search...',
        ariaLabel: 'Search',
      },
    })

    fetchMock.mockResolvedValue({
      categoryMatches: [],
      productMatches: [
        {
          title: 'Apple Pie',
          gtin: '123456',
          image: '/apple.jpg',
          brand: 'Bakery',
          model: 'Pie',
          displayName: 'Apple Pie',
          ecoscoreValue: 80,
        },
      ],
    })

    // Trigger search
    const vm = wrapper.vm as unknown as ComponentVM
    // Calling internal function directly for speed, but standard debounce flow in first test covers integrity
    await vm.loadSuggestions('bread')
    await nextTick()

    expect(vm.products.length).toBe(1)

    // Simulate product selection
    await vm.handleSelection(vm.products[0]!)

    expect(pushMock).toHaveBeenCalledWith('/123456')
    expect(vm.internalSearch).toBe('bread') // Input remains
  })

  it('renders formatted best price when provided', async () => {
    const wrapper = await mountSuspended(SearchSuggestField, {
      props: {
        modelValue: 'tv',
        label: 'Search',
        placeholder: 'Search...',
        ariaLabel: 'Search',
      },
    })

    fetchMock.mockResolvedValue({
      categoryMatches: [],
      productMatches: [
        {
          title: 'Smart TV',
          gtin: '987654',
          image: '/tv.jpg',
          brand: 'BrandX',
          model: 'ModelY',
          displayName: 'Smart TV',
          ecoscoreValue: 75,
          bestPrice: 499.99,
          bestPriceCurrency: 'EUR',
        },
      ],
    })

    const vm = wrapper.vm as unknown as ComponentVM
    await vm.loadSuggestions('tv')
    await nextTick()

    expect(vm.products[0]?.bestPrice).toBe(499.99)
    expect(vm.products[0]?.bestPriceCurrency).toBe('EUR')

    const formatSuggestionPrice = (
      wrapper.vm as unknown as {
        formatSuggestionPrice: (item: ProductSuggestionItem) => string | null
      }
    ).formatSuggestionPrice

    expect(formatSuggestionPrice(vm.products[0]!)).toBe('499.99 EUR')
  })

  // GOU-4978: only the home banner sets the prop; without it (menus, search page, 404…) a code opens `/<code>` at any
  // width. The width is read when the code comes in, not at the render.
  it.each([
    { scanSearchMobile: true, smallScreen: true, searches: true },
    { scanSearchMobile: true, smallScreen: false, searches: false },
    { scanSearchMobile: undefined, smallScreen: true, searches: false },
    { scanSearchMobile: undefined, smallScreen: false, searches: false },
  ])(
    'runs the search or opens the product of a scanned code ($scanSearchMobile, small screen: $smallScreen)',
    async ({ scanSearchMobile, smallScreen, searches }) => {
      const wrapper = await mountSuspended(SearchSuggestField, {
        props: {
          modelValue: '',
          label: 'Search',
          placeholder: 'Search...',
          scanSearchMobile,
        },
      })
      smAndDownMock.value = smallScreen

      ;(wrapper.vm as unknown as ComponentVM).handleScannerDecode(
        ' 4006381333931 '
      )

      expect(wrapper.emitted('update:modelValue')).toEqual([['4006381333931']])
      expect(wrapper.emitted('submit') ?? []).toHaveLength(searches ? 1 : 0)
      expect(pushMock.mock.calls).toEqual(searches ? [] : [['/4006381333931']])
      wrapper.unmount()
    }
  )

  describe('DA v1 note', () => {
    const openSuggestions = async () => {
      const wrapper = await mountSuspended(SearchSuggestField, {
        props: {
          modelValue: 'tv',
          label: 'Search',
          placeholder: 'Search...',
          ariaLabel: 'Search',
        },
        global: {
          stubs: {
            VMenu: {
              template:
                '<div><slot name="activator" :props="{}" /><slot /></div>',
            },
          },
        },
      })
      fetchMock.mockResolvedValue({
        categoryMatches: [],
        productMatches: [
          { gtin: '1', displayName: 'Smart TV', ecoscoreValue: 12.5 },
        ],
      })
      const vm = wrapper.vm as unknown as ComponentVM
      await vm.loadSuggestions('tv')
      await nextTick()
      return wrapper.find('.search-suggest-field__impact').element ?? null
    }

    it('renders a neutral list pastille', async () => {
      const impact = await openSuggestions()

      // No position level in the suggestions: the score alone.
      expect(impact?.classList).toContain('impact-score-note--list')
      expect(impact?.getAttribute('data-level')).toBe('neutral')
    })
  })
})
