import { mountSuspended } from '@nuxt/test-utils/runtime'
import { flushPromises } from '@vue/test-utils'
import { afterAll, beforeAll, describe, expect, it, vi } from 'vitest'
import historyFixture from '~~/tests/ci/fixtures/product-dishwasher-impact-score-history.json'
import ProductImpactSection from './ProductImpactSection.vue'

type Catalogue = {
  product: { impact: { subtitle: string; subtitleWithoutModel: string } }
}

// fr-BE.json holds only the texts of its market: this one is the French text (scripts/translation/parity.py).
const CATALOGUES = Object.entries(
  import.meta.glob<Catalogue>(
    ['../../../i18n/locales/*.json', '!../../../i18n/locales/fr-BE.json'],
    { eager: true, import: 'default' }
  )
).map(([path, catalogue]) => ({
  name: path.split('/').pop()!,
  catalogue,
}))

describe('ProductImpactSection', () => {
  const mountComponent = async (props: Record<string, unknown> = {}) => {
    // We don't need to create a new i18n instance here as it's already provided by the Nuxt environment
    // However, for testing specific missing keys, we can rely on mocking or ensuring the key exists if we were loading real locale files.
    // In this unit test context with mockNuxtImport or shallowMount/mountSuspended, we might be getting the global instance.

    // If we want to ADD messages to the existing global i18n or mock one, we should do it carefully.
    // simpler approach: just mock t/n/d if we don't care about actual translation logic, OR allow the global one.
    // The warning "Component ... has already been registered" suggests we are re-registering plugins.

    // Let's try mounting WITHOUT explicitly passing the i18n plugin again, relying on Nuxt test utils to handle it,
    // OR if we strictly need custom messages, we should probably mock useI18n instead.

    return mountSuspended(ProductImpactSection, {
      props: {
        scores: [],
        productName: 'Test Product',
        productBrand: 'Brand A',
        ...props,
      },
      global: {
        // plugins: [[i18n]], // Removing this to avoid "Component ... has already been registered"
        stubs: {
          ProductImpactEcoScoreCard: true,
          ImpactRadar: true,
          ProductAlternatives: true,
          ImpactScore: true,
          EprelDetailsTable: true,
        },
        mocks: {
          t: (key: string) =>
            key === 'product.impact.subtitle' ? 'Impact Subtitle' : key,
        },
      },
    })
  }

  it('renders correctly', async () => {
    const wrapper = await mountComponent()
    expect(wrapper.exists()).toBe(true)
  })

  // GOU-5827: under version 2 the scale moves almost every day, the history has nothing true to say.
  it.each([
    { methodologyVersion: 2, shown: false },
    { methodologyVersion: null, shown: false },
    { methodologyVersion: 3, shown: true },
  ])(
    'asks for the history of the score from version 3 only: %o',
    async ({ methodologyVersion, shown }) => {
      const fetchMock = vi.fn(async () => historyFixture.body)
      vi.stubGlobal('$fetch', fetchMock)
      try {
        const wrapper = await mountComponent({
          gtin: `582700${methodologyVersion ?? 0}`,
          impactStatus: { status: 'RATED', methodologyVersion },
        })
        await flushPromises()
        const calls = fetchMock.mock.calls.filter(([url]: unknown[]) =>
          String(url).endsWith('/impact-score-history')
        )
        expect(calls).toHaveLength(shown ? 1 : 0)
        expect(wrapper.find('[data-testid="impact-history"]').exists()).toBe(
          shown
        )
      } finally {
        vi.unstubAllGlobals()
      }
    }
  )

  // GOU-5195: the text expected {designation}, the page passed another name, and
  // the sentence lost the product. Rendered with the real catalogues.
  describe.each(CATALOGUES)('subtitle with $name', ({ catalogue }) => {
    const { subtitle, subtitleWithoutModel } = catalogue.product?.impact ?? {}
    let original: Record<string, unknown>

    const setMessages = (messages: Record<string, unknown>) => {
      const { $i18n } = useNuxtApp()
      $i18n.setLocaleMessage($i18n.locale.value, messages)
    }

    beforeAll(() => {
      const { $i18n } = useNuxtApp()
      original = $i18n.getLocaleMessage($i18n.locale.value)
      setMessages(catalogue)
    })

    afterAll(() => setMessages(original))

    it('fills every variable of the text with the product', async () => {
      // A variable that the component does not pass stays in `expected`.
      const expected = subtitle!.replaceAll('{designation}', 'Haier H65M92FUX')
      const wrapper = await mountComponent({
        productBrand: 'Haier',
        productModel: 'H65M92FUX',
      })

      expect(expected).toContain('Haier H65M92FUX')
      expect(wrapper.text()).toContain(expected)
    })

    it.each([
      { productBrand: '', productModel: '' },
      { productBrand: 'Haier', productModel: ' ' },
    ])('stays a whole sentence without model: %o', async props => {
      const wrapper = await mountComponent(props)

      expect(subtitleWithoutModel).toMatch(/^[^{}]+\.$/)
      expect(wrapper.text()).toContain(subtitleWithoutModel)
    })
  })
})
