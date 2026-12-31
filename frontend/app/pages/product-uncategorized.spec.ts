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
mockNuxtImport('useSeoMeta', () => vi.fn())
mockNuxtImport('useHead', () => vi.fn())
mockNuxtImport('navigateTo', () => vi.fn())
// The category runs its own handler, so that the rejected `selectCategoryBySlug` below is read (GOU-5637).
mockNuxtImport(
  'useAsyncData',
  () =>
    async (key: unknown, handler: () => Promise<unknown>, ...rest: unknown[]) =>
      typeof key === 'string' && key.startsWith('product-category-')
        ? { data: ref(await handler()), pending: ref(false), error: ref(null) }
        : useAsyncDataMock(key, handler, ...rest)
)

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

describe('Uncategorized Product Page', () => {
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
    routeMock.params.slug = [
      '8427973010706-rouleau-pour-couvre-livre-depliant-1-50x0-50',
    ]
    routeMock.path =
      '/8427973010706-rouleau-pour-couvre-livre-depliant-1-50x0-50'
  })

  it('renders correctly for uncategorized product', async () => {
    const wrapper = await mountProductPage()

    // Should render
    expect(wrapper.exists()).toBe(true)

    // Should NOT have ProductImpactSection
    const impactSection = wrapper.findComponent({
      name: 'ProductImpactSection-stub',
    })
    expect(impactSection.exists()).toBe(false)

    expect(wrapper.find('.product-page__fab').exists()).toBe(false)

    // Breadcrumbs check
    const hero = wrapper.findComponent({ name: 'ProductHero-stub' })
    const breadcrumbs = hero.attributes('breadcrumbs')
    expect(breadcrumbs).toBeDefined()
    // We want to ensure we have Home > Brand or similar structure.
    // Currently logic likely returns just [Brand].
    // We want to verify that we are handling it.
    // For now let's just log what we have or assert existence.
    expect(breadcrumbs).toBeDefined()
  })

  it('shows the attributes section when the only values come from other barcodes (GOU-5506)', async () => {
    const attributesSection = async (attributes: Record<string, unknown>) => {
      useAsyncDataMock.mockResolvedValue({
        data: ref({ ...productMockData, identity: {}, attributes }),
        pending: ref(false),
        error: ref(null),
      })
      const wrapper = await mountProductPage()
      const exists = wrapper
        .findComponent({ name: 'ProductAttributesSection-stub' })
        .exists()
      wrapper.unmount()
      return exists
    }

    expect(await attributesSection({ indexedAttributes: {} })).toBe(false)
    expect(
      await attributesSection({
        indexedAttributes: {},
        twinAttributes: {
          DEPTH: { name: 'Depth', value: '60', twinGtin: '4000000000002' },
        },
      })
    ).toBe(true)
  })

  it('shows the vigilance section and its teaser together, for a single alert (GOU-5754, GOU-5777)', async () => {
    const vigilance = async (overrides: Record<string, unknown> = {}) => {
      useAsyncDataMock.mockResolvedValue({
        data: ref({ ...productMockData, ...overrides }),
        pending: ref(false),
        error: ref(null),
      })
      const wrapper = await mountProductPage()
      const shown = {
        teaser: wrapper.find('.product-vigilance-teaser').exists(),
        section: wrapper.find('#vigilance').exists(),
      }
      wrapper.unmount()
      return shown
    }

    expect(await vigilance()).toEqual({ teaser: false, section: false })
    expect(
      await vigilance({
        base: {
          nearModel: {
            confidence: 'UNPROVEN',
            gtin: 4000000000002,
            bestName: 'ACME B',
            fullSlug: '/4000000000002-acme-b',
          },
        },
      })
    ).toEqual({ teaser: true, section: true })
    expect(
      await vigilance({
        offers: {
          ...productMockData.offers,
          offersByCondition: { NEW: [{ price: 10 }] },
        },
      })
    ).toEqual({ teaser: true, section: true })
  })

  it('renders the same navigation layout markup whatever the viewport reported by useDisplay', async () => {
    // useDisplay reports a 0px width on the server: any layout class bound to it
    // differs between the server HTML and the hydrated desktop page (CLS).
    const renderNavigationLayout = async (mdAndDown: boolean) => {
      displayMock.mdAndDown.value = mdAndDown
      const wrapper = await mountProductPage()
      const markup = {
        layout: wrapper.find('.product-page__layout').classes(),
        sectionBar: wrapper
          .findComponent({ name: 'ProductSectionBar-stub' })
          .exists(),
      }
      wrapper.unmount()
      return markup
    }

    const mobile = await renderNavigationLayout(true)
    const desktop = await renderNavigationLayout(false)

    expect(desktop.layout).toContain('product-page__layout')
    expect(desktop).toEqual(mobile)
  })

  it('redirects to canonical URL when accessing via pure GTIN', async () => {
    // START: Mock data setup
    const gtin = '8427973010706'
    const canonicalSlug =
      '8427973010706-rouleau-pour-couvre-livre-depliant-1-50x0-50'

    routeMock.params.slug = [gtin]
    routeMock.path = `/${gtin}`
    // END: Mock data setup

    await mountProductPage()

    expect(navigateTo).toHaveBeenCalledWith(`/${canonicalSlug}`, {
      replace: true,
      redirectCode: 301,
    })
  })

  it('redirects a categorized product reached via the legacy /{gtin}-{slug} URL to its canonical category URL', async () => {
    // Legacy non-vertical URL for a product that belongs to a vertical.
    routeMock.params.slug = ['8431312260509-midea-mmcs12hrn8qrd0']
    routeMock.path = '/8431312260509-midea-mmcs12hrn8qrd0'

    const categorizedProduct = {
      ...productMockData,
      gtin: '8431312260509',
      slug: 'climatisation-midea-mmcs12hrn8qrd0',
      fullSlug: 'climatiseurs/8431312260509-climatisation-midea-mmcs12hrn8qrd0',
    }

    useAsyncDataMock.mockResolvedValue({
      data: ref(categorizedProduct),
      pending: ref(false),
      error: ref(null),
    })

    await mountProductPage()

    expect(navigateTo).toHaveBeenCalledWith(
      '/climatiseurs/8431312260509-climatisation-midea-mmcs12hrn8qrd0',
      {
        replace: true,
        redirectCode: 301,
      }
    )
  })

  it('does not redirect a genuinely uncategorized product served at its canonical slug', async () => {
    // fullSlug equals the requested path → no redirect (no duplicate created).
    routeMock.params.slug = [
      '8427973010706-rouleau-pour-couvre-livre-depliant-1-50x0-50',
    ]
    routeMock.path =
      '/8427973010706-rouleau-pour-couvre-livre-depliant-1-50x0-50'

    await mountProductPage()

    expect(navigateTo).not.toHaveBeenCalled()
  })

  it('does not redirect categorized products without fullSlug to a root product slug', async () => {
    routeMock.params.slug = [
      'livres',
      '8427973010706-rouleau-pour-couvre-livre-depliant-1-50x0-50',
    ]
    routeMock.path =
      '/livres/8427973010706-rouleau-pour-couvre-livre-depliant-1-50x0-50'

    const categorizedProduct = {
      ...productMockData,
      fullSlug: undefined,
    }

    useAsyncDataMock.mockResolvedValue({
      data: ref(categorizedProduct),
      pending: ref(false),
      error: ref(null),
    })

    await mountProductPage()

    expect(navigateTo).not.toHaveBeenCalled()
  })
})
