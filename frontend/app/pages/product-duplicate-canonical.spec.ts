import { mountSuspended, mockNuxtImport } from '@nuxt/test-utils/runtime'
import { describe, it, expect, vi, beforeEach } from 'vitest'
import { defineComponent, h, ref } from 'vue'

const messages: Record<string, unknown> = {
  'product.navigation.overview': 'Overview',
  'product.navigation.impact': 'Impact',
  'product.navigation.ai': 'AI Review',
  'product.navigation.price': 'Price',
  'product.navigation.alternatives': 'Alternatives',
  'product.navigation.attributes': 'Attributes',
  'product.navigation.docs': 'Documentation',
  'product.uncategorized.noScore': 'Non encore évalué',
  'product.impact.alternatives.title': 'Alternatives',
  'product.nudge.fabLabel': 'Open nudge',
  'product.nudge.fabAriaLabel': 'Open nudge aria',
}

const translate = (key: string) => {
  return typeof messages[key] === 'string' ? messages[key] : key
}

const productMockData = {
  gtin: '8427973010706',
  slug: 'rouleau-pour-couvre-livre-depliant-1-50x0-50',
  fullSlug: '8427973010706-rouleau-pour-couvre-livre-depliant-1-50x0-50',
  names: {
    pageTitle: 'Rouleau couvre livre',
  },
  identity: {
    brand: 'Editions',
    model: '1 2 3',
  },
  offers: {
    offersByCondition: {},
    bestPrice: { price: 10, currency: 'EUR' },
  },
  scores: {
    scores: {},
  },
}

const routeMock = {
  params: {
    slug: ['8427973010706-rouleau-pour-couvre-livre-depliant-1-50x0-50'],
  },
  path: '/8427973010706-rouleau-pour-couvre-livre-depliant-1-50x0-50',
}

const useAsyncDataMock = vi.hoisted(() => vi.fn())
const useHeadMock = vi.hoisted(() => vi.fn())
const useSeoMetaMock = vi.hoisted(() => vi.fn())
const displayMock = vi.hoisted(() => ({ mdAndDown: { value: false } }))

vi.mock('vuetify', async importOriginal => ({
  ...(await importOriginal<typeof import('vuetify')>()),
  useDisplay: () => displayMock,
}))

// Mocks
mockNuxtImport('useI18n', () => () => ({
  t: (key: string) => translate(key),
  n: (value: number) => String(value),
  locale: { value: 'fr-FR' },
}))

mockNuxtImport('useRoute', () => () => routeMock)

mockNuxtImport('useRequestURL', () => () => new URL('https://nudger.test/'))
mockNuxtImport('useRuntimeConfig', original => () => {
  const config = original()
  return { ...config, public: { ...config.public, hcaptchaSiteKey: 'key' } }
})
mockNuxtImport('useSeoMeta', () => useSeoMetaMock)
mockNuxtImport('useHead', () => useHeadMock)
mockNuxtImport('navigateTo', () => vi.fn())
mockNuxtImport('useAsyncData', () => useAsyncDataMock)

// Mock resolving category to NULL
const selectCategoryBySlugMock = vi.hoisted(() => vi.fn())
vi.mock('~/composables/categories/useCategories', () => ({
  useCategories: () => ({
    selectCategoryBySlug: selectCategoryBySlugMock,
  }),
}))

const simpleStub = (name: string, tag: string = 'div') =>
  defineComponent({
    name,
    setup(_props, { slots, attrs }) {
      return () => h(tag, attrs, slots.default?.())
    },
  })

const VAlertStub = simpleStub('VAlertStub')
const VTooltipStub = defineComponent({
  name: 'VTooltipStub',
  setup(_props, { slots, attrs }) {
    return () =>
      h('div', { class: 'v-tooltip-stub', ...attrs }, [
        slots.activator?.({ props: {} }),
        slots.default?.(),
      ])
  },
})

const mountProductPage = async () => {
  const component = (await import('./[...slug].vue')).default
  return mountSuspended(component, {
    global: {
      stubs: {
        TopBanner: simpleStub('TopBanner-stub'),
        ProductSectionBar: simpleStub('ProductSectionBar-stub'),
        ProductHero: simpleStub('ProductHero-stub'),
        ProductImpactSection: simpleStub('ProductImpactSection-stub'),
        ProductPriceSection: simpleStub('ProductPriceSection-stub'),
        ProductAlternatives: simpleStub('ProductAlternatives-stub'),
        ProductAttributesSection: simpleStub('ProductAttributesSection-stub'),
        ProductDocumentationSection: simpleStub(
          'ProductDocumentationSection-stub'
        ),
        ProductAdminSection: simpleStub('ProductAdminSection-stub'),
        NudgeToolWizard: simpleStub('NudgeToolWizard-stub'),
        VAlert: VAlertStub,
        VSkeletonLoader: simpleStub('VSkeletonLoader-stub'),
        VTooltip: VTooltipStub,
        VDialog: simpleStub('VDialog-stub'),
        VFab: simpleStub('VFab-stub', 'button'),
      },
    },
  })
}

type HeadEntry = { link?: { rel: string; href: string }[] }

const canonicalHrefs = () =>
  useHeadMock.mock.calls
    .map(([entry]) => (typeof entry === 'function' ? entry() : entry))
    .flatMap((entry: HeadEntry) => entry?.link ?? [])
    .filter(link => link.rel === 'canonical')
    .map(link => link.href)

const ogUrl = () => {
  const meta = useSeoMetaMock.mock.calls[0]?.[0] as
    { ogUrl?: () => string } | undefined
  return meta?.ogUrl?.()
}

const mountWith = async (duplicateGroup: unknown) => {
  useAsyncDataMock.mockResolvedValue({
    data: ref({
      ...productMockData,
      base: { gtin: 8427973010706, indexable: false, duplicateGroup },
    }),
    pending: ref(false),
    error: ref(null),
  })
  return mountProductPage()
}

// GOU-2733: a duplicate page points its canonical to the master page of its
// group; without base.duplicateGroup (flag off) the page is unchanged.
describe('Product page canonical of duplicate pages', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    selectCategoryBySlugMock.mockReset()
    selectCategoryBySlugMock.mockRejectedValue(new Error('Category not found'))
    useAsyncDataMock.mockReset()
    useAsyncDataMock.mockResolvedValue({
      data: ref(productMockData),
      pending: ref(false),
      error: ref(null),
    })
  })

  it('keeps its own canonical without duplicate group', async () => {
    await mountWith(undefined)

    expect(canonicalHrefs()).toEqual([
      'https://nudger.test/8427973010706-rouleau-pour-couvre-livre-depliant-1-50x0-50',
    ])
    expect(ogUrl()).toBe(
      'https://nudger.test/8427973010706-rouleau-pour-couvre-livre-depliant-1-50x0-50'
    )
  })

  it('points the canonical of a non master page to its master page', async () => {
    await mountWith({
      master: false,
      masterGtin: '8427973010700',
      masterFullSlug: '/8427973010700-rouleau-couvre-livre',
      alternativeGtins: ['8427973010700'],
    })

    expect(canonicalHrefs()).toEqual([
      'https://nudger.test/8427973010700-rouleau-couvre-livre',
    ])
    expect(ogUrl()).toBe(
      'https://nudger.test/8427973010700-rouleau-couvre-livre'
    )
  })

  it('lists the other GTINs on the master page and keeps its canonical', async () => {
    const wrapper = await mountWith({
      master: true,
      masterGtin: '8427973010706',
      masterFullSlug:
        '/8427973010706-rouleau-pour-couvre-livre-depliant-1-50x0-50',
      alternativeGtins: ['8427973010700', '3700000000001'],
    })

    expect(canonicalHrefs()).toEqual([
      'https://nudger.test/8427973010706-rouleau-pour-couvre-livre-depliant-1-50x0-50',
    ])
    expect(
      wrapper.find('[data-testid="product-alternative-gtins"]').exists()
    ).toBe(true)
  })
})

type ScriptEntry = { script?: { key: string; innerHTML: string }[] }

const jsonLdNodes = (): Record<string, unknown>[] => {
  const script = useHeadMock.mock.calls
    .map(([entry]) => (typeof entry === 'function' ? entry() : entry))
    .flatMap((entry: ScriptEntry) => entry?.script ?? [])
    .filter(item => item.key === 'product-jsonld')
    .at(-1)
  return script ? JSON.parse(script.innerHTML)['@graph'] : []
}

// GOU-5765: the page of a smartphone line serves the ProductGroup that
// front-api sends in base.productGroup, and the same JSON-LD without it.
describe('Product page ProductGroup of a smartphone line', () => {
  const offers = {
    offersByCondition: {
      NEW: [
        {
          url: '/offer/1',
          price: 799,
          currency: 'EUR',
          condition: 'NEW',
          datasourceName: 'Shop',
        },
      ],
    },
    bestPrice: { price: 799, currency: 'EUR' },
  }
  const mountLine = async (productGroup: unknown) => {
    useAsyncDataMock.mockResolvedValue({
      data: ref({
        ...productMockData,
        offers,
        base: { gtin: 8427973010706, indexable: true, productGroup },
      }),
      pending: ref(false),
      error: ref(null),
    })
    return mountProductPage()
  }

  beforeEach(() => {
    vi.clearAllMocks()
    selectCategoryBySlugMock.mockReset()
    selectCategoryBySlugMock.mockRejectedValue(new Error('Category not found'))
    useAsyncDataMock.mockReset()
  })

  it('renders the ProductGroup with the variant heads of the line', async () => {
    await mountLine({
      id: '0dbab23384c209b2bbf20af98a95d23c',
      name: 'Galaxy S25',
      storage: 128,
      variants: [
        {
          gtin: '8427973010706',
          fullSlug:
            '/8427973010706-rouleau-pour-couvre-livre-depliant-1-50x0-50',
          current: true,
        },
        { gtin: '8806095852409', fullSlug: '/8806095852409-galaxy-s25' },
        { gtin: '8806095852416', fullSlug: '/8806095852416-galaxy-s25' },
      ],
    })

    const nodes = jsonLdNodes()
    const group = nodes.find(node => node['@type'] === 'ProductGroup')
    const product = nodes.find(node => node['@type'] === 'Product')

    expect(group).toMatchObject({
      productGroupID: '0dbab23384c209b2bbf20af98a95d23c',
      variesBy: ['https://schema.org/color'],
      hasVariant: [
        { '@id': product!['@id'] },
        {
          '@type': 'Product',
          url: 'https://nudger.fr/8806095852409-galaxy-s25',
        },
        {
          '@type': 'Product',
          url: 'https://nudger.fr/8806095852416-galaxy-s25',
        },
      ],
    })
    expect(product).toMatchObject({
      inProductGroupWithID: '0dbab23384c209b2bbf20af98a95d23c',
      isVariantOf: { '@id': group!['@id'] },
    })
  })

  it('renders no ProductGroup without base.productGroup', async () => {
    await mountLine(undefined)

    const nodes = jsonLdNodes()
    expect(nodes.some(node => node['@type'] === 'Product')).toBe(true)
    expect(nodes.some(node => node['@type'] === 'ProductGroup')).toBe(false)
  })
})
