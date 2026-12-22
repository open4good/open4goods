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
    metaTitle: 'Philips 40PFS6009/12 : TV 40" – avis, prix et impact',
    metaDescription: 'La meta description servie de la fiche.',
    ogTitle:
      'PHILIPS - 40PFS6009 : Ecoscore de ECOSCORE:2.0078387557102997--> rel:(0.0 > 2.458… < 5.0)',
    ogDescription: 'productMetaOpenGraphDescription',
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
const useSeoMetaMock = vi.hoisted(() => vi.fn())
mockNuxtImport('useSeoMeta', () => useSeoMetaMock)
mockNuxtImport('useHead', () => vi.fn())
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

describe('Product page Open Graph meta (GOU-4818)', () => {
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

  it('serves og:title and og:description equal to the title and the meta description, ignoring stored og texts', async () => {
    await mountProductPage()

    const productCall = useSeoMetaMock.mock.calls
      .map(([input]) => input as unknown as Record<string, () => string>)
      .find(input => (input.ogType as unknown) === 'product')
    expect(productCall).toBeDefined()

    const title = productCall!.title!()
    const description = productCall!.description!()
    expect(title).toBe('Philips 40PFS6009/12 : TV 40" – avis, prix et impact')
    expect(description).toBe('La meta description servie de la fiche.')
    expect(productCall!.ogTitle!()).toBe(title)
    expect(productCall!.ogDescription!()).toBe(description)
    expect(productCall!.ogTitle!()).not.toContain('ECOSCORE:')
    expect(productCall!.ogDescription!()).not.toContain(
      'productMetaOpenGraphDescription'
    )
  })
})
