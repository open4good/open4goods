import { mountSuspended, mockNuxtImport } from '@nuxt/test-utils/runtime'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createI18n } from 'vue-i18n'
import { defineComponent, h, reactive, ref } from 'vue'
import { flushPromises } from '@vue/test-utils'
import { useNuxtApp, useRuntimeConfig } from '#app'
import { buildCompareHash, parseCompareHash } from '~/utils/_compare-url'
import enUS from '~~/i18n/locales/en-US.json'
import frFR from '~~/i18n/locales/fr-FR.json'
import {
  AFFILIATE_LINK_REFERRER_POLICY,
  AFFILIATE_LINK_REL,
} from '~/utils/_product-pricing'

type CompareProductEntryLike = {
  gtin: string
  verticalId: string | null
  product: Record<string, unknown>
  title: string
  brand: string | null
  model: string | null
  coverImage: string | null
  impactScore: number | null
  country: { name: string; flag?: string } | null
}

const loadProductsMock =
  vi.fn<(gtins: string[]) => Promise<CompareProductEntryLike[]>>()
const loadVerticalMock =
  vi.fn<
    (verticalId: string | null) => Promise<Record<string, unknown> | null>
  >()
const hasMixedVerticalsMock =
  vi.fn<(entries: CompareProductEntryLike[]) => boolean>()

vi.mock('~/services/compare/CompareService', () => ({
  createCompareService: () => ({
    loadProducts: loadProductsMock,
    loadVertical: loadVerticalMock,
    hasMixedVerticals: hasMixedVerticalsMock,
  }),
}))

const compareStore = {
  clear: vi.fn(),
  addProduct: vi.fn(),
  removeById: vi.fn(),
}

vi.mock('~/stores/useProductCompareStore', () => ({
  useProductCompareStore: () => compareStore,
}))

vi.mock('~/utils/_compare-url', () => ({
  parseCompareHash: vi.fn(() => ['1234567890123']),
  buildCompareHash: vi.fn(() => '#1234567890123'),
}))

const { formatBestPrice } = vi.hoisted(() => ({
  formatBestPrice: vi.fn<() => string | null>(() => null),
}))
vi.mock('~/utils/_product-pricing', async importOriginal => ({
  ...(await importOriginal<typeof import('~/utils/_product-pricing')>()),
  formatBestPrice,
  formatOffersCount: () => null,
}))

const { trackAffiliateClick, trackProductRedirect } = vi.hoisted(() => ({
  trackAffiliateClick: vi.fn(),
  trackProductRedirect: vi.fn(),
}))
vi.mock('~/composables/useAnalytics', async importOriginal => {
  const original =
    await importOriginal<typeof import('~/composables/useAnalytics')>()
  return {
    ...original,
    useAnalytics: () => ({
      ...original.useAnalytics(),
      trackAffiliateClick,
      trackProductRedirect,
    }),
  }
})

const localeRef = ref('fr-FR')

const messages: Record<string, string> = {
  'compare.title': 'Comparateur de produits',
  'compare.subtitle':
    'Analysez les fiches techniques, les prix et les indicateurs écologiques des produits sélectionnés.',
  'compare.hero.title': 'Comparateur de {verticalTitle}',
  'compare.hero.subtitle':
    'Analysez les fiches techniques, les prix et les indicateurs écologiques des {verticalTitle} sélectionnés.',
  'compare.hero.backToCategory': 'Retour aux {verticalTitle}',
  'compare.hero.backAria': 'Retourner à la catégorie {verticalTitle}',
  'compare.hero.backFallback': 'Retour à la catégorie',
  'compare.hero.backAriaFallback': 'Revenir à la catégorie précédente',
  'compare.a11y.featureColumn': 'Critères',
  'compare.a11y.viewProduct': 'Voir {name}',
  'compare.a11y.bestValue': 'Meilleure valeur',
  'compare.textual.empty': '—',
  'compare.pricing.newPrice': 'Prix neuf',
  'compare.pricing.occasionPrice': 'Prix occasion',
  'compare.pricing.offersCount': 'Nombre d’offres',
  'compare.ecological.ecoscore': 'Écoscore',
  'compare.ecological.brandSustainability': 'Durabilité marque',
  'compare.ecological.dataQuality': 'Qualité des données',
  'components.impactScore.v2.differentCriteria':
    'Ces notes ne reposent pas sur les mêmes critères',
  'components.impactScore.v2.criteria': '{count} critères sur {total}',
  'components.impactScore.v2.notRated': 'Non noté',
  'components.impactScore.v2.notRatedCoverage': 'Pas assez de données',
  'compare.sections.pricing': 'Tarifs',
  'compare.sections.ecological': 'Impact écologique',
  'compare.sections.technical': 'Fiche technique',
  'compare.sections.technicalGroupFallback': 'Autres',
  'compare.sections.explicitTitle':
    'Comparaison de {count} produits sélectionnés',
  'compare.alerts.verticalMismatch': 'Alerte',
  'compare.actions.remove': 'Retirer {name}',
  'compare.actions.removeShort': 'Retirer',
  'compare.states.loading': 'Chargement',
  'compare.empty.title': 'Ajoutez des produits',
  'compare.empty.description': 'Utilisez le bouton comparer.',
  'compare.errors.loadFailed': 'Échec de chargement',
  'compare.errors.invalidNotEnoughProducts':
    'La comparaison nécessite au moins deux produits différents.',
  'compare.errors.incomplete':
    '{count} produit est indisponible. Retirez-le ou modifiez votre sélection.',
  'compare.provenance.sourceLabel': 'Source',
  'compare.provenance.updatedLabel': 'Dernière mise à jour',
  'compare.provenance.unknown': 'Source non disponible',
  'compare.header.landmarks': 'Repères',
  'compare.header.bestScore': 'Meilleure note : {name} ({score}/20)',
  'compare.header.bestScoreTie':
    'Meilleure note à égalité : {name} ({score}/20)',
  'compare.header.lowestPrice': 'Prix neuf le plus bas : {name} ({price})',
  'compare.header.lowestPriceTie':
    'Prix neuf le plus bas à égalité : {name} ({price})',
  'compare.header.bestScoreAndPrice':
    'Meilleure note ({score}/20) et prix neuf le plus bas ({price}) : {name}',
  'compare.header.noNewOffer': "Pas d'offre neuve",
  'compare.header.usedFrom': 'Occasion dès {price}',
  'compare.header.refurbishedFrom': 'Reconditionné dès {price}',
  'compare.header.viewOffer': "Voir l'offre chez {merchant} : {name}",
  'compare.header.viewUsedOffer': '{offer} chez {merchant} : {name}',
  'compare.header.viewOfferNoMerchant': "Voir l'offre : {name}",
  'compare.header.viewUsedOfferNoMerchant': '{offer} : {name}',
  'compare.header.criteriaShort': '{count} / {total}',
  'topRatedInset.disclosure':
    'Liens affiliés : Nudger peut percevoir une commission si vous achetez, sans surcoût pour vous et sans effet sur le classement.',
  'category.products.compare.itemsCount': '{count} produits',
  'components.impactScore.tooltip': '{value} sur {max}',
  'components.impactScoreNote.levels.good': 'Moitié haute',
  'components.impactScoreNote.ariaLevel':
    'ImpactScore {score} sur 20. {level} dans les {category} {rated}.',
  'components.impactScoreNote.ariaNeutral': 'ImpactScore {score} sur 20.',
  'components.impactScoreNote.categories.washing-machine.name': 'lave-linge',
  'components.impactScoreNote.categories.washing-machine.rated': 'notés',
}

const translate = (key: string, params: Record<string, unknown> = {}) => {
  const template = messages[key] ?? key
  return template.replace(/\{(\w+)\}/g, (_, match) =>
    String(params[match] ?? '')
  )
}

mockNuxtImport('useI18n', () => () => ({
  t: (key: string, params: Record<string, unknown> = {}) =>
    translate(key, params),
  n: (value: number | bigint, options?: Intl.NumberFormatOptions) => {
    const numericValue = typeof value === 'bigint' ? Number(value) : value
    return new Intl.NumberFormat(localeRef.value, options).format(numericValue)
  },
  locale: localeRef,
  te: (key: string) => messages[key] !== undefined,
  tm: (key: string) => messages[key] ?? key,
}))

mockNuxtImport('useId', () => () => 'compare-hero')

const route = reactive({
  path: '/compare',
  hash: '#compare=1234567890123',
  query: {},
})
const routerReplace = vi.fn()

mockNuxtImport('useRoute', () => () => route)
mockNuxtImport('useRouter', original => () => ({
  ...original(),
  replace: routerReplace,
  resolve: (to: unknown) => {
    if (typeof to === 'string') {
      return { href: to }
    }

    if (
      to &&
      typeof to === 'object' &&
      'path' in to &&
      typeof to.path === 'string'
    ) {
      return { href: to.path }
    }

    if (
      to &&
      typeof to === 'object' &&
      'href' in to &&
      typeof to.href === 'string'
    ) {
      return { href: to.href }
    }

    return { href: '' }
  },
}))

vi.mock('~/composables/usePluralizedTranslation', () => ({
  usePluralizedTranslation: () => ({
    translatePlural: (_key: string, count: number) => `${count} produits`,
  }),
}))

vi.mock('~~/shared/utils/localized-routes', async importOriginal => ({
  ...(await importOriginal<
    typeof import('~~/shared/utils/localized-routes')
  >()),
  resolveLocalizedRoutePath: () => '/compare',
}))

const simpleStub = (tag: string) =>
  defineComponent({
    name: `${tag}-stub`,
    setup(_props, { slots, attrs }) {
      return () => h(tag, attrs, slots.default?.())
    },
  })

const mountPage = async (attachTo?: HTMLElement) => {
  const component = (await import('./index.vue')).default

  return mountSuspended(component, {
    attachTo,
    global: {
      stubs: {
        VContainer: simpleStub('div'),
        VIcon: defineComponent({
          name: 'VIconStub',
          props: {
            icon: { type: String, default: '' },
            size: { type: [Number, String], default: 24 },
          },
          setup(props) {
            return () =>
              h(
                'span',
                { class: 'v-icon-stub', 'data-icon': props.icon },
                props.icon
              )
          },
        }),
        VAlert: simpleStub('div'),
        VProgressLinear: simpleStub('div'),
        VBtn: defineComponent({
          name: 'VBtnStub',
          props: { type: { type: String, default: 'button' } },
          setup(props, { slots, attrs }) {
            return () =>
              h('button', { ...attrs, type: props.type }, slots.default?.())
          },
        }),
        VTooltip: defineComponent({
          name: 'VTooltipStub',
          props: {
            text: { type: String, default: '' },
            location: { type: String, default: '' },
          },
          setup(_props, { slots }) {
            const activator = slots.activator?.({ props: {} })
            const content = slots.default?.()
            return () =>
              h('div', { class: 'v-tooltip-stub' }, [activator, content])
          },
        }),
        ClientOnly: simpleStub('div'),
        NuxtLink: defineComponent({
          name: 'NuxtLinkStub',
          props: {
            to: { type: [String, Object], default: '' },
            custom: { type: Boolean, default: false },
          },
          setup(props, { slots, attrs }) {
            const resolveHref = () => {
              if (typeof props.to === 'string') {
                return props.to
              }

              if (props.to && typeof props.to === 'object') {
                if ('path' in props.to && typeof props.to.path === 'string') {
                  return props.to.path
                }

                if ('href' in props.to && typeof props.to.href === 'string') {
                  return props.to.href
                }
              }

              return ''
            }

            if (props.custom) {
              return () =>
                slots.default?.({
                  href: resolveHref(),
                  navigate: vi.fn(),
                  isActive: false,
                  isExactActive: false,
                })
            }

            return () =>
              h('a', { ...attrs, href: resolveHref() }, slots.default?.())
          },
        }),
        NuxtImg: defineComponent({
          name: 'NuxtImgStub',
          props: {
            alt: { type: String, default: '' },
            src: { type: String, default: '' },
          },
          setup(props) {
            return () => h('img', { alt: props.alt, src: props.src })
          },
        }),
      },
    },
  })
}

const createEntry = (
  overrides: Partial<CompareProductEntryLike> = {}
): CompareProductEntryLike => ({
  gtin: '1234567890123',
  verticalId: 'vertical-1',
  product: {
    identity: { brand: 'Brand', model: 'Model' },
    base: {},
    offers: {},
    scores: {},
    attributes: {},
  },
  title: 'Produit 1',
  brand: 'Brand',
  model: 'Model',
  coverImage: null,
  impactScore: 4,
  country: null,
  ...overrides,
})

// Each block names the render it tests, whatever the default of the flag.
const setHeaderV2 = (enabled: boolean) => {
  useRuntimeConfig().public.compareHeaderV2Enabled = enabled
}

describe('Compare page hero', () => {
  beforeEach(() => {
    setHeaderV2(false)
    loadProductsMock.mockReset()
    loadVerticalMock.mockReset()
    hasMixedVerticalsMock.mockReset()
    compareStore.clear.mockReset()
    compareStore.addProduct.mockReset()
    compareStore.removeById.mockReset()
    routerReplace.mockReset()
    route.hash = '#compare=1234567890123'
    localeRef.value = 'fr-FR'
    hasMixedVerticalsMock.mockReturnValue(false)
  })

  it('renders the hero with the vertical title in lowercase when available', async () => {
    loadProductsMock.mockResolvedValue([
      createEntry({ verticalId: 'vertical-1' }),
    ])
    loadVerticalMock.mockResolvedValue({
      verticalHomeTitle: 'Lave-vaisselle',
      verticalHomeUrl: 'electromenager/lave-vaisselle',
    })

    const wrapper = await mountPage()
    await flushPromises()
    await flushPromises()

    expect(wrapper.get('[data-testid="page-banner"] h1').text()).toBe(
      'Comparateur de lave-vaisselle'
    )
    expect(wrapper.get('.page-header__subtitle').text()).toBe(
      'Analysez les fiches techniques, les prix et les indicateurs écologiques des lave-vaisselle sélectionnés.'
    )
  })

  it('renders the back link to the vertical', async () => {
    loadProductsMock.mockResolvedValue([
      createEntry({ verticalId: 'vertical-1' }),
    ])
    loadVerticalMock.mockResolvedValue({
      verticalHomeTitle: 'Lave-vaisselle',
      verticalHomeUrl: 'electromenager/lave-vaisselle',
    })

    const wrapper = await mountPage()
    await flushPromises()
    await flushPromises()

    const backLink = wrapper.get('.compare-page__hero-back')
    expect(backLink.text()).toContain('Retour aux lave-vaisselle')
    expect(backLink.attributes('to')).toBe('/electromenager/lave-vaisselle')
  })

  it('falls back to generic hero copy when the vertical configuration is unavailable', async () => {
    loadProductsMock.mockResolvedValue([createEntry({ verticalId: null })])
    loadVerticalMock.mockResolvedValue(null)

    const wrapper = await mountPage()
    await flushPromises()

    expect(wrapper.get('[data-testid="page-banner"] h1').text()).toBe(
      'Comparateur de produits'
    )
    expect(wrapper.get('.page-header__subtitle').text()).toBe(
      'Analysez les fiches techniques, les prix et les indicateurs écologiques des produits sélectionnés.'
    )
    expect(wrapper.find('.compare-page__hero-back').exists()).toBe(false)
  })
})

describe('Ecological scores', () => {
  beforeEach(() => {
    setHeaderV2(false)
    loadProductsMock.mockReset()
    loadVerticalMock.mockReset()
    hasMixedVerticalsMock.mockReset()
    compareStore.clear.mockReset()
    compareStore.addProduct.mockReset()
    compareStore.removeById.mockReset()
    routerReplace.mockReset()
    route.hash = '#compare=1234567890123'
    localeRef.value = 'fr-FR'
    hasMixedVerticalsMock.mockReturnValue(false)
  })

  it('displays relative ecological scores with up to two decimals and highlights the best values', async () => {
    loadProductsMock.mockResolvedValue([
      createEntry({
        gtin: '0001',
        product: {
          identity: { brand: 'Brand A', model: 'Model A' },
          base: {},
          offers: {},
          scores: {
            ecoscore: { value: 4.5, relativ: { value: 3.456 } },
            scores: {
              BRAND_SUSTAINABILITY: { value: 1.5, relativ: { value: 2.1 } },
              // Only the text of the API: no numeric value to format.
              DATA_QUALITY: { absoluteValue: '3.4' },
            },
          },
          attributes: {},
        },
        title: 'Produit A',
        brand: 'Brand A',
        model: 'Model A',
      }),
      createEntry({
        gtin: '0002',
        product: {
          identity: { brand: 'Brand B', model: 'Model B' },
          base: {},
          offers: {},
          scores: {
            ecoscore: { value: 2.1, relativ: { value: 4.3 } },
            scores: {
              BRAND_SUSTAINABILITY: { value: 4.0, relativ: { value: 4.123 } },
              DATA_QUALITY: { relativ: { value: 3.5 } },
            },
          },
          attributes: {},
        },
        title: 'Produit B',
        brand: 'Brand B',
        model: 'Model B',
      }),
    ])

    loadVerticalMock.mockResolvedValue(null)

    const wrapper = await mountPage()
    await flushPromises()
    await flushPromises()

    const ecologicalSection = wrapper
      .findAll('.compare-section')
      .find(section =>
        section
          .findAll('.compare-section__title')
          .some(title => title.text() === 'Impact écologique')
      )

    expect(ecologicalSection).toBeDefined()

    const rows = ecologicalSection!.findAll('.compare-grid__row')
    const ecoscoreRow = rows.find(
      row => row.find('.compare-grid__feature-label')?.text() === 'Écoscore'
    )

    expect(ecoscoreRow).toBeTruthy()

    const ecoscoreCells = ecoscoreRow!.findAll('.compare-grid__value')
    expect(ecoscoreCells).toHaveLength(2)
    expect(ecoscoreCells[0]!.text()).toContain('4,5')
    expect(ecoscoreCells[1]!.text()).toContain('2,1')
    expect(ecoscoreCells[0]!.classes()).toContain(
      'compare-grid__value--highlight'
    )
    expect(ecoscoreCells[1]!.classes()).not.toContain(
      'compare-grid__value--highlight'
    )

    const brandRow = rows.find(
      row =>
        row.find('.compare-grid__feature-label')?.text() === 'Durabilité marque'
    )

    expect(brandRow).toBeTruthy()

    const brandCells = brandRow!.findAll('.compare-grid__value')
    expect(brandCells[0]!.text()).toContain('1,5')
    expect(brandCells[1]!.text()).toContain('4')
    expect(brandCells[1]!.classes()).toContain('compare-grid__value--highlight')

    const dataQualityRow = rows.find(
      row =>
        row.find('.compare-grid__feature-label')?.text() ===
        'Qualité des données'
    )

    const dataQualityCells = dataQualityRow!.findAll('.compare-grid__value')
    expect(dataQualityCells[0]!.text()).toContain('3,4')
    expect(dataQualityCells[1]!.text()).toContain('3,5')
  })
})

describe('Pricing rows', () => {
  beforeEach(() => {
    setHeaderV2(false)
    loadProductsMock.mockReset()
    loadVerticalMock.mockReset()
    hasMixedVerticalsMock.mockReset()
    route.hash = '#compare=1234567890123'
    localeRef.value = 'fr-FR'
    hasMixedVerticalsMock.mockReturnValue(false)
  })

  it('shows the offer prices in the French format of the product page, not shortPrice and the currency code (GOU-4598)', async () => {
    const entry = (gtin: string, offers: Record<string, unknown>) =>
      createEntry({
        gtin,
        product: {
          identity: { brand: 'Brand', model: gtin },
          base: {},
          offers,
          scores: {},
          attributes: {},
        },
        title: `Produit ${gtin}`,
      })
    loadProductsMock.mockResolvedValue([
      entry('0001', {
        bestNewOffer: { price: 1067.88, currency: 'EUR', shortPrice: '1067.9' },
        bestOccasionOffer: { price: 849, shortPrice: '849' },
        bestPrice: { price: 849, currency: 'EUR' },
      }),
      entry('0002', {
        bestNewOffer: { price: 2499, currency: 'EUR', shortPrice: '2499' },
      }),
    ])
    loadVerticalMock.mockResolvedValue(null)

    const wrapper = await mountPage()
    await flushPromises()
    await flushPromises()

    const pricingSection = wrapper
      .findAll('.compare-section')
      .find(section =>
        section
          .findAll('.compare-section__title')
          .some(title => title.text() === 'Tarifs')
      )
    const priceTexts = (label: string) =>
      pricingSection!
        .findAll('.compare-grid__row')
        .find(row => row.find('.compare-grid__feature-label').text() === label)!
        .findAll('.compare-grid__value-text')
        .map(cell => cell.text())
    const frEur = (value: number) =>
      new Intl.NumberFormat('fr-FR', {
        style: 'currency',
        currency: 'EUR',
      }).format(value)

    expect(priceTexts('Prix neuf')).toEqual([frEur(1067.88), frEur(2499)])
    // Occasion offer without its own currency: the best price currency; no
    // occasion offer: the empty cell.
    expect(priceTexts('Prix occasion')).toEqual([frEur(849), '—'])
    expect(wrapper.text()).not.toContain('EUR')
  })
})

describe('Comparison integrity states', () => {
  beforeEach(() => {
    setHeaderV2(false)
    loadProductsMock.mockReset()
    loadVerticalMock.mockReset()
    hasMixedVerticalsMock.mockReset()
    compareStore.clear.mockReset()
    compareStore.addProduct.mockReset()
    compareStore.removeById.mockReset()
    routerReplace.mockReset()
    route.hash = '#compare=1234567890123Vs9999999999999'
    localeRef.value = 'fr-FR'
    hasMixedVerticalsMock.mockReturnValue(false)
  })

  it('renders an explicit section heading and provenance metadata for compared products', async () => {
    loadProductsMock.mockResolvedValue([
      createEntry({
        gtin: '1234567890123',
        product: {
          identity: { brand: 'Brand', model: 'Model' },
          base: { lastChange: 1735689600000 },
          offers: {},
          scores: {},
          attributes: {},
          datasources: { datasourceCodes: { amazon: 10, icecat: 20 } },
        },
      }),
      createEntry({
        gtin: '9999999999999',
        title: 'Produit 2',
        model: 'Model 2',
      }),
    ])
    loadVerticalMock.mockResolvedValue(null)

    const wrapper = await mountPage()
    await flushPromises()

    expect(wrapper.text()).toContain('Comparaison de 2 produits sélectionnés')
    expect(wrapper.text()).toContain('Source')
    expect(wrapper.text()).toContain('amazon, icecat')
    expect(wrapper.text()).toContain('Dernière mise à jour')
  })

  it('shows a clear invalid state when deduplication leaves fewer than two products', async () => {
    loadProductsMock.mockResolvedValue([
      createEntry({
        gtin: '1234567890123',
        product: {
          gtin: 111,
          identity: { brand: 'A', model: 'A' },
          base: {},
          offers: {},
          scores: {},
          attributes: {},
        },
      }),
      createEntry({
        gtin: '9999999999999',
        product: {
          gtin: 111,
          identity: { brand: 'A', model: 'A' },
          base: {},
          offers: {},
          scores: {},
          attributes: {},
        },
      }),
    ])
    loadVerticalMock.mockResolvedValue(null)

    const wrapper = await mountPage()
    await flushPromises()

    expect(wrapper.text()).toContain(
      'La comparaison nécessite au moins deux produits différents.'
    )
    expect(wrapper.find('.compare-grid').exists()).toBe(false)
  })
})

describe('Impact Score V2 criteria', () => {
  beforeEach(() => {
    setHeaderV2(false)
    loadProductsMock.mockReset()
    loadVerticalMock.mockReset()
    hasMixedVerticalsMock.mockReset()
    routerReplace.mockReset()
    route.hash = '#compare=1234567890123,1234567890124'
    localeRef.value = 'fr-FR'
    hasMixedVerticalsMock.mockReturnValue(false)
    loadVerticalMock.mockResolvedValue(null)
  })

  const v2Entry = (
    gtin: string,
    impactScore: Record<string, unknown> | undefined,
    score: number | null = 12
  ) =>
    createEntry({
      gtin,
      title: gtin,
      impactScore: score,
      product: {
        identity: { brand: 'Brand', model: gtin },
        base: {},
        offers: {},
        attributes: {},
        scores: { impactScore },
      },
    })

  const status = (real: number, total: number, extra = {}) => ({
    status: 'RATED',
    currentMethodologyVersion: 2,
    realCriteriaCount: real,
    totalCriteriaCount: total,
    ...extra,
  })

  const run = async (entries: CompareProductEntryLike[]) => {
    loadProductsMock.mockResolvedValue(entries)
    const wrapper = await mountPage()
    await flushPromises()
    await flushPromises()
    return wrapper
  }

  it('shows the counter, without warning, when the criteria are the same', async () => {
    const wrapper = await run([
      v2Entry('1234567890123', status(3, 5)),
      v2Entry('1234567890124', status(3, 5)),
    ])
    expect(wrapper.findAll('.compare-grid__product-criteria')).toHaveLength(2)
    expect(wrapper.text()).toContain('3 critères sur 5')
    expect(wrapper.text()).not.toContain('pas sur les mêmes critères')
  })

  it('warns when the criteria differ', async () => {
    const wrapper = await run([
      v2Entry('1234567890123', status(3, 5)),
      v2Entry('1234567890124', status(4, 5)),
    ])
    expect(wrapper.text()).toContain(
      'Ces notes ne reposent pas sur les mêmes critères'
    )
  })

  it('never shows a score for a not rated product', async () => {
    const wrapper = await run([
      v2Entry('1234567890123', status(3, 5)),
      v2Entry(
        '1234567890124',
        status(1, 5, { status: 'NOT_RATED', notRatedReason: 'LOW_COVERAGE' }),
        null
      ),
    ])
    const notes = wrapper.findAll('.compare-grid__product .impact-score-note')
    expect(notes).toHaveLength(2)
    expect(notes[1]!.find('.impact-score-note__value--none').exists()).toBe(
      true
    )
    expect(wrapper.findAll('.compare-grid__product-criteria')).toHaveLength(1)
  })

  it('leaves V1 products unchanged', async () => {
    const wrapper = await run([
      v2Entry('1234567890123', status(3, 5, { currentMethodologyVersion: 1 })),
      v2Entry('1234567890124', undefined),
    ])
    expect(wrapper.find('.compare-grid__product-criteria').exists()).toBe(false)
    expect(wrapper.text()).not.toContain('pas sur les mêmes critères')
    expect(
      wrapper.findAll('.compare-grid__product .impact-score-note')
    ).toHaveLength(2)
  })

  describe('DA v1 note', () => {
    const ranked = (
      gtin: string,
      level: string,
      vertical = 'washing-machine'
    ) =>
      createEntry({
        gtin,
        title: gtin,
        impactScore: 13,
        product: {
          identity: { brand: 'Brand', model: gtin },
          base: { vertical },
          offers: {},
          attributes: {},
          scores: {
            scores: { ECOSCORE: { value: 13 } },
            impactScore: status(3, 5, { level }),
          },
        },
      })

    it('renders a card pastille per product, framed by its vertical', async () => {
      const wrapper = await run([
        ranked('1234567890123', 'good'),
        ranked('1234567890124', 'NOT_A_LEVEL'),
        ranked('1234567890125', 'good', 'unknown-vertical'),
      ])

      const notes = wrapper.findAll(
        '.compare-grid__product .impact-score-note--card'
      )
      expect(notes.map(note => note.attributes('data-level'))).toEqual([
        'good',
        'neutral',
        'neutral',
      ])
      expect(notes[0]!.attributes('aria-label')).toContain(
        'dans les lave-linge notés'
      )
    })
  })
})

describe('Products header v2 (compareHeaderV2Enabled, GOU-4977)', () => {
  const SKELETON = '[data-testid="compare-products-skeleton"]'
  const HEADER = '[data-testid="compare-products"]'
  const euro = (value: number) =>
    new Intl.NumberFormat('fr-FR', {
      style: 'currency',
      currency: 'EUR',
    }).format(value)

  beforeEach(() => {
    setHeaderV2(true)
    loadProductsMock.mockReset()
    loadVerticalMock.mockReset()
    hasMixedVerticalsMock.mockReset()
    routerReplace.mockReset()
    vi.mocked(parseCompareHash).mockReturnValue(['0001', '0002'])
    route.hash = '#0001Vs0002'
    localeRef.value = 'fr-FR'
    hasMixedVerticalsMock.mockReturnValue(false)
    loadVerticalMock.mockResolvedValue({
      verticalHomeTitle: 'Machines à laver',
      verticalHomeUrl: 'lave-linges',
    })
  })
  afterEach(() => {
    formatBestPrice.mockReturnValue(null)
    vi.mocked(parseCompareHash).mockReturnValue(['1234567890123'])
  })

  interface ProductOptions {
    score?: number | null
    offers?: Record<string, unknown>
    criteria?: number
    /** Criteria the score rests on, by id. */
    scores?: Record<string, { virtual?: boolean; value?: number }>
    /** Values of the technical details, by name. */
    attributes?: Record<string, string>
    fullSlug?: string
    lastChange?: number
  }

  const product = (
    model: string,
    {
      score = 12,
      offers = {},
      criteria = 5,
      scores = {},
      attributes = {},
      fullSlug,
      lastChange,
    }: ProductOptions = {}
  ) =>
    createEntry({
      gtin: model,
      title: `Produit ${model}`,
      brand: 'Marque',
      model,
      // Left by an older method on a not rated product: never read.
      impactScore: score ?? 19,
      product: {
        fullSlug,
        identity: { brand: 'Marque', model },
        base: { vertical: 'washing-machine', lastChange },
        offers,
        attributes: {
          classifiedAttributes: [
            {
              name: 'Dimensions',
              attributes: Object.entries(attributes).map(([name, value]) => ({
                name,
                value,
              })),
            },
          ],
        },
        scores: {
          ecoscore: score === null ? null : { value: score },
          scores: { ECOSCORE: { value: score ?? 19 }, ...scores },
          impactScore: {
            status: score === null ? 'NOT_RATED' : 'RATED',
            currentMethodologyVersion: 2,
            realCriteriaCount: criteria,
            totalCriteriaCount: 8,
          },
        },
      },
    })
  const newOffer = (price: number, extra: Record<string, unknown> = {}) => ({
    bestNewOffer: {
      price,
      currency: 'EUR',
      condition: 'NEW',
      datasourceName: 'marchand.example',
      url: '/contrib/token-neuf',
      ...extra,
    },
  })

  const run = async (
    entries: CompareProductEntryLike[],
    attachTo?: HTMLElement
  ) => {
    loadProductsMock.mockResolvedValue(entries)
    const wrapper = await mountPage(attachTo)
    await flushPromises()
    await flushPromises()
    return wrapper
  }
  type Wrapper = Awaited<ReturnType<typeof run>>
  const rowOf = (wrapper: Wrapper, label: string) =>
    wrapper
      .findAll('.compare-grid__row')
      .find(row => row.get('.compare-grid__feature-label').text() === label)!
  /** Values of the "Prix neuf" row of the table. */
  const newPriceCells = (wrapper: Wrapper) =>
    rowOf(wrapper, 'Prix neuf')
      .findAll('.compare-grid__value-text')
      .map(cell => cell.text())
  /** Columns put forward in a row of the table: frame, crown and text read go together. */
  const crownedIn = (wrapper: Wrapper, label: string) =>
    rowOf(wrapper, label)
      .findAll('.compare-grid__value')
      .flatMap((cell, index) => {
        const marks = [
          cell.classes('compare-grid__value--highlight'),
          cell.find('[data-icon="mdi-crown"]').exists(),
          cell.text().includes('Meilleure valeur'),
        ]
        expect(new Set(marks).size).toBe(1)
        return marks[0] ? [index] : []
      })
  const landmarksOf = async (entries: CompareProductEntryLike[]) =>
    (await run(entries))
      .findAll('[data-testid="compare-landmarks"] li')
      .map(item => item.text())

  it('keeps the current page while the flag is off', async () => {
    setHeaderV2(false)
    formatBestPrice.mockReturnValue('prix tous états')
    const wrapper = await run([
      product('A', { offers: newOffer(10), scores: { WATER: {} } }),
      product('B', { scores: { NOISE: {} } }),
    ])

    expect(wrapper.find(HEADER).exists()).toBe(false)
    expect(wrapper.find('.compare-page--v2').exists()).toBe(false)
    expect(wrapper.get('h1').text()).toBe('Comparateur de machines à laver')
    expect(wrapper.find('.page-header__subtitle').exists()).toBe(true)
    expect(wrapper.find('.compare-page__hero-back').exists()).toBe(true)
    expect(wrapper.findAll('.compare-grid__product')).toHaveLength(2)
    expect(wrapper.find('a[href^="/contrib/"]').exists()).toBe(false)
    // Lot 6b: product repeated in each cell, best price of any condition, criteria compared by their count.
    expect(
      wrapper.findAll('.compare-grid__value-mobile').length
    ).toBeGreaterThan(0)
    expect(newPriceCells(wrapper)[1]).toBe('prix tous états')
    expect(wrapper.text()).not.toContain('pas sur les mêmes critères')
  })

  it('renders the skeleton until everything is loaded, then the comparison, under the same banner', async () => {
    let resolveVertical: (value: Record<string, unknown>) => void = () => {}
    loadVerticalMock.mockReturnValue(
      new Promise(resolve => {
        resolveVertical = resolve
      })
    )
    const wrapper = await run([product('A'), product('B')])

    // The products are there, the category is not: nothing has moved yet.
    expect(wrapper.find(SKELETON).exists()).toBe(true)
    expect(wrapper.find(HEADER).exists()).toBe(false)
    expect(wrapper.find('.compare-page__empty').exists()).toBe(false)
    expect(wrapper.get('h1').text()).toBe('Comparateur de produits')
    expect(wrapper.get('.page-banner__meta').element.textContent).toContain(
      '\u00A0'
    )

    resolveVertical({ verticalHomeTitle: 'Machines à laver' })
    await flushPromises()

    expect(wrapper.find(SKELETON).exists()).toBe(false)
    expect(wrapper.findAll(`${HEADER} .compare-products__card`)).toHaveLength(2)
    expect(wrapper.find('.compare-grid__product').exists()).toBe(false)
    expect(wrapper.get('h1').text()).toBe('Comparateur de produits')
    expect(wrapper.get('.page-banner__meta').text()).toBe(
      'Machines à laver · 2 produits'
    )
    expect(wrapper.find('.page-header__subtitle').exists()).toBe(false)
  })

  it('ends on the empty state without a hash', async () => {
    vi.mocked(parseCompareHash).mockReturnValue([])
    const wrapper = await run([])

    expect(wrapper.find(SKELETON).exists()).toBe(false)
    expect(wrapper.find(HEADER).exists()).toBe(false)
    expect(wrapper.find('.compare-page__empty').exists()).toBe(true)
    expect(loadProductsMock).not.toHaveBeenCalled()
  })

  it('ends on the error when the products do not load', async () => {
    loadProductsMock.mockRejectedValue(new Error('down'))
    const error = vi.spyOn(console, 'error').mockImplementation(() => {})
    const wrapper = await mountPage()
    await flushPromises()

    expect(wrapper.find(SKELETON).exists()).toBe(false)
    expect(wrapper.text()).toContain('Échec de chargement')
    error.mockRestore()
  })

  it('links to the best new offer as every merchant link, and announces the affiliation', async () => {
    const wrapper = await run([
      product('A', {
        offers: newOffer(1067.88),
        fullSlug: '/lave-linges/1-produit-a',
      }),
      product('B'),
    ])
    const cards = wrapper.findAll('.compare-products__card')
    const link = cards[0]!.get('[data-testid="compare-offer-link"]')

    expect(link.attributes()).toMatchObject({
      href: '/contrib/token-neuf',
      target: '_blank',
      rel: AFFILIATE_LINK_REL,
      referrerpolicy: AFFILIATE_LINK_REFERRER_POLICY,
      'aria-label': "Voir l'offre chez marchand.example : Marque A",
    })
    expect(cards[0]!.text()).toContain(euro(1067.88))
    expect(cards[0]!.text()).toContain('marchand.example')
    expect(wrapper.text()).toContain('Liens affiliés')

    trackProductRedirect.mockClear()
    trackAffiliateClick.mockClear()
    await link.trigger('click')
    expect(trackProductRedirect).toHaveBeenCalledExactlyOnceWith({
      token: 'token-neuf',
      placement: 'compare-header',
      source: 'marchand.example',
      url: '/contrib/token-neuf',
    })
    expect(trackAffiliateClick).toHaveBeenCalledExactlyOnceWith(
      expect.objectContaining({
        placement: 'compare-header',
        gtin: 'A',
        categorySlug: 'lave-linges',
        price: 1067.88,
        condition: 'NEW',
      })
    )

    expect(cards[1]!.find('a[href^="/contrib/"]').exists()).toBe(false)
    expect(cards[1]!.text()).toContain("Pas d'offre neuve")
  })

  it('states the criteria count and the update date next to the score, nothing for what is missing', async () => {
    const lastChange = Date.UTC(2026, 11, 12, 13, 5)
    const date = new Intl.DateTimeFormat('fr-FR', {
      dateStyle: 'medium',
      timeStyle: 'short',
    }).format(lastChange)
    const wrapper = await run([
      product('A', { criteria: 7, lastChange }),
      product('B', { criteria: 6 }),
      product('C', { score: null, lastChange }),
      product('D', { score: null }),
    ])

    expect(
      wrapper
        .findAll('.impact-score-note + [data-testid="compare-score-details"]')
        .map(details => details.get('.compare-products__details-full').text())
    ).toEqual([
      `7 critères sur 8 · Dernière mise à jour ${date}`,
      '6 critères sur 8',
      `Dernière mise à jour ${date}`,
      '',
    ])
  })

  it('has a short text for phones, hidden from assistive technologies: count, day and month, year when it is another one', async () => {
    vi.useFakeTimers({
      now: new Date('2026-12-24T12:00:00Z'),
      toFake: ['Date'],
    })
    try {
      const wrapper = await run([
        product('A', {
          criteria: 7,
          lastChange: Date.UTC(2026, 11, 23, 12),
        }),
        product('B', { lastChange: Date.UTC(2025, 2, 2, 12) }),
      ])
      const short = wrapper.findAll('.compare-products__details-short')

      expect(short.map(text => text.text())).toEqual([
        '7 / 8 · 23 déc.',
        '5 / 8 · 2 mars 2025',
      ])
      expect(short[0]!.attributes('aria-hidden')).toBe('true')
    } finally {
      vi.useRealTimers()
    }
  })

  it('names a merchant link without "chez" when the merchant is unknown', async () => {
    const wrapper = await run([
      product('A', {
        offers: {
          ...newOffer(10, { datasourceName: undefined }),
          bestOccasionOffer: {
            price: 5,
            currency: 'EUR',
            condition: 'OCCASION',
            datasourceName: ' ',
            url: '/contrib/token-occasion',
          },
        },
      }),
      product('B'),
    ])

    expect(
      wrapper.get('[data-testid="compare-offer-link"]').attributes('aria-label')
    ).toBe("Voir l'offre : Marque A")
    expect(
      wrapper
        .get('[data-testid="compare-used-offer-link"]')
        .attributes('aria-label')
    ).toBe(`Occasion dès ${euro(5)} : Marque A`)
  })

  it('puts the values of a row side by side, each named for assistive technologies, without the product repeated (GOU-4981)', async () => {
    const wrapper = await run([
      product('A', { offers: newOffer(10), fullSlug: '/lave-linges/1-a' }),
      product('B', { offers: newOffer(20), fullSlug: '/lave-linges/2-b' }),
      product('C', { offers: newOffer(30), fullSlug: '/lave-linges/3-c' }),
    ])
    const row = wrapper.get('.compare-grid__row')

    expect(wrapper.find('.compare-grid__value-mobile').exists()).toBe(false)
    expect(wrapper.find('.compare-grid a').exists()).toBe(false)
    expect(
      row.findAll('.compare-grid__value > .sr-only').map(name => name.text())
    ).toEqual(['Marque A,', 'Marque B,', 'Marque C,'])
    expect(wrapper.get('.compare-page__content').attributes('style')).toContain(
      '--compare-columns: 3'
    )
  })

  it('never shows the price of a used offer in the new price row of the table (GOU-4981)', async () => {
    formatBestPrice.mockReturnValue(euro(342.99))
    const wrapper = await run([
      product('A', {
        offers: {
          bestOccasionOffer: {
            price: 342.99,
            currency: 'EUR',
            condition: 'OCCASION',
          },
          bestPrice: { price: 342.99, currency: 'EUR', condition: 'OCCASION' },
        },
      }),
      product('B', { offers: newOffer(657) }),
    ])

    expect(newPriceCells(wrapper)).toEqual(["Pas d'offre neuve", euro(657)])
  })

  describe('best value of a row (GOU-4981)', () => {
    const scored = (model: string, score: number, criteria = 5, data = 5) =>
      product(model, {
        score,
        criteria,
        offers: newOffer(score * 10),
        scores: {
          DATA_QUALITY: { value: data },
          BRAND_SUSTAINABILITY: { value: data },
        },
      })

    it('crowns the best score on the same criteria', async () => {
      const wrapper = await run([scored('A', 14), scored('B', 12)])
      expect(crownedIn(wrapper, 'Écoscore')).toEqual([0])
    })

    it('crowns no score on different criteria, the other rows still do', async () => {
      const wrapper = await run([scored('A', 14, 7, 7), scored('B', 12, 6, 6)])
      expect(crownedIn(wrapper, 'Écoscore')).toEqual([])
      expect(crownedIn(wrapper, 'Qualité des données')).toEqual([0])
      expect(crownedIn(wrapper, 'Prix neuf')).toEqual([1])
    })

    it('crowns no score across categories: impact, brand, data quality', async () => {
      hasMixedVerticalsMock.mockReturnValue(true)
      const wrapper = await run([scored('A', 14, 5, 7), scored('B', 12, 5, 10)])
      for (const label of [
        'Écoscore',
        'Durabilité marque',
        'Qualité des données',
      ]) {
        expect(crownedIn(wrapper, label)).toEqual([])
      }
      expect(crownedIn(wrapper, 'Prix neuf')).toEqual([1])
    })

    it.each([
      ['television first', ['TV', 'A', 'B'], [1]],
      ['washing machine first', ['A', 'TV', 'B'], [0]],
    ])(
      'crowns no attribute across categories, whatever the first product: %s',
      async (_case, order, cheapest) => {
        const washing = { WATER: '43', NOISE: '79' }
        const entries: Record<string, CompareProductEntryLike> = {
          TV: scored('TV', 80),
          A: scored('A', 14),
          B: scored('B', 15),
        }
        const indexed = {
          A: washing,
          B: { WATER: '50', NOISE: '72' },
          TV: {},
        }
        Object.entries(indexed).forEach(([model, values]) => {
          entries[model]!.product.attributes = {
            indexedAttributes: Object.fromEntries(
              Object.entries(values).map(([key, value]) => [key, { value }])
            ),
            classifiedAttributes: [
              {
                name: 'Détails',
                attributes: Object.entries(values).map(([name, value]) => ({
                  name: `Détail ${name}`,
                  value,
                })),
              },
            ],
          }
        })
        // Only the category of the washing machines says that lower is better.
        loadVerticalMock.mockResolvedValue(
          order[0] === 'TV'
            ? {}
            : {
                attributesConfig: {
                  configs: [
                    { key: 'WATER', name: 'WATER', userBetterIs: 'LOWER' },
                    { key: 'NOISE', name: 'NOISE', userBetterIs: 'LOWER' },
                  ],
                },
              }
        )
        hasMixedVerticalsMock.mockReturnValue(true)
        const wrapper = await run(order.map(model => entries[model]!))
        for (const label of [
          'WATER',
          'NOISE',
          'Détail WATER',
          'Détail NOISE',
        ]) {
          expect(crownedIn(wrapper, label)).toEqual([])
        }
        expect(crownedIn(wrapper, 'Prix neuf')).toEqual(cheapest)
      }
    )

    it('crowns the attributes of one category, in the direction it gives', async () => {
      loadVerticalMock.mockResolvedValue({
        attributesConfig: {
          configs: [{ key: 'Bruit', name: 'Bruit', userBetterIs: 'LOWER' }],
        },
      })
      const wrapper = await run([
        product('A', { attributes: { Bruit: '79', Poids: '60' } }),
        product('B', { attributes: { Bruit: '72', Poids: '70' } }),
      ])
      expect(crownedIn(wrapper, 'Bruit')).toEqual([1])
      expect(crownedIn(wrapper, 'Poids')).toEqual([1])
    })

    it('crowns no dimension, the other attributes still are (GOU-5056)', async () => {
      const values = [
        { HEIGHT: '85', WIDTH: '60', DEPTH: '41', WATER: '36' },
        { HEIGHT: '84', WIDTH: '59', DEPTH: '42', WATER: '37' },
        { HEIGHT: '85', WIDTH: '60', DEPTH: '44', WATER: '38' },
      ]
      // The API answers GREATER for an attribute without a declared direction.
      loadVerticalMock.mockResolvedValue({
        attributesConfig: {
          configs: [
            ...['HEIGHT', 'WIDTH', 'DEPTH'].map(key => ({
              key,
              name: `Indexé ${key}`,
              userBetterIs: 'GREATER',
            })),
            { key: 'WATER', name: 'Eau', userBetterIs: 'LOWER' },
          ],
        },
      })
      const wrapper = await run(
        values.map((attributes, index) => {
          const entry = product(`P${index}`, { attributes })
          Object.assign(entry.product.attributes as object, {
            indexedAttributes: Object.fromEntries(
              Object.entries(attributes).map(([key, value]) => [key, { value }])
            ),
          })
          return entry
        })
      )
      for (const key of ['HEIGHT', 'WIDTH', 'DEPTH']) {
        expect(crownedIn(wrapper, `Indexé ${key}`)).toEqual([])
        expect(crownedIn(wrapper, key)).toEqual([])
      }
      expect(crownedIn(wrapper, 'Eau')).toEqual([0])
      expect(crownedIn(wrapper, 'WATER')).toEqual([0])
    })

    it('needs two values', async () => {
      const wrapper = await run([
        product('A', { offers: newOffer(735.06) }),
        product('B'),
      ])
      expect(crownedIn(wrapper, 'Prix neuf')).toEqual([])
    })

    it('crowns nothing when all the values are equal, judged on the displayed value', async () => {
      const wrapper = await run([
        product('A', { score: 14.48, attributes: { Garantie: '2 ans' } }),
        product('B', { score: 14.52, attributes: { Garantie: '2 ans' } }),
      ])
      expect(crownedIn(wrapper, 'Écoscore')).toEqual([])
      expect(crownedIn(wrapper, 'Garantie')).toEqual([])
    })

    it('crowns the products tied on the displayed value, ahead of another one', async () => {
      const wrapper = await run([
        product('A', { score: 14.48, attributes: { Poids: '60 kg' } }),
        product('B', { score: 12, attributes: { Poids: '70 kg' } }),
        product('C', { score: 14.52, attributes: { Poids: '70 kg' } }),
      ])
      expect(crownedIn(wrapper, 'Écoscore')).toEqual([0, 2])
      expect(crownedIn(wrapper, 'Poids')).toEqual([1, 2])
    })

    it('leaves the crowns of the previous page while the flag is off', async () => {
      setHeaderV2(false)
      const wrapper = await run([
        scored('A', 14, 7),
        product('B', { score: 12, criteria: 6 }),
      ])
      expect(crownedIn(wrapper, 'Écoscore')).toEqual([0])
      expect(crownedIn(wrapper, 'Prix neuf')).toEqual([0])
    })
  })

  describe('labels and units across categories (GOU-5056)', () => {
    const CONFIGS: Record<string, Record<string, unknown>> = {
      'washing-machine': {
        attributesConfig: {
          configs: [
            { key: 'HEIGHT', name: 'Hauteur', unit: 'cm' },
            { key: 'NOISE_LEVEL', name: 'Niveau sonore', suffix: 'dB' },
          ],
        },
      },
      tv: {
        attributesConfig: {
          configs: [{ key: 'POWER_HDR', name: 'Consommation', suffix: 'W' }],
        },
      },
    }
    const inCategory = (
      model: string,
      verticalId: string,
      indexedAttributes: Record<string, { value: string; name?: string }>
    ) => {
      const entry = product(model)
      entry.verticalId = verticalId
      entry.product.attributes = { indexedAttributes }
      return entry
    }
    const washer = (model: string) =>
      inCategory(model, 'washing-machine', {
        HEIGHT: { value: '85' },
        NOISE_LEVEL: { value: '72' },
      })
    const tv = () =>
      inCategory('TV', 'tv', {
        POWER_HDR: { value: '55.7', name: 'Consommation (produit)' },
      })
    const valuesOf = (wrapper: Wrapper, label: string) =>
      rowOf(wrapper, label)
        .findAll('.compare-grid__value-text')
        .map(cell => cell.text())

    beforeEach(() => {
      hasMixedVerticalsMock.mockReturnValue(true)
      loadVerticalMock.mockImplementation(async id => CONFIGS[id ?? ''] ?? null)
    })

    it('agrees the unit with each value (GOU-5220)', async () => {
      hasMixedVerticalsMock.mockReturnValue(false)
      loadVerticalMock.mockResolvedValue({
        attributesConfig: {
          configs: [{ key: 'WARRANTY', name: 'Garantie', suffix: 'an(s)' }],
        },
      })
      const wrapper = await run([
        inCategory('A', 'tv', { WARRANTY: { value: '1' } }),
        inCategory('B', 'tv', { WARRANTY: { value: '2' } }),
      ])
      expect(valuesOf(wrapper, 'Garantie')).toEqual(['1\u00a0an', '2\u00a0ans'])
    })

    it.each([
      ['washing machine first', () => [washer('A'), tv()], 0],
      ['television first', () => [tv(), washer('A')], 1],
    ])('names every attribute: %s', async (_case, entries, washerColumn) => {
      const wrapper = await run(entries())
      expect(valuesOf(wrapper, 'Hauteur')[washerColumn]).toBe('85\u00a0cm')
      expect(valuesOf(wrapper, 'Niveau sonore')[washerColumn]).toBe(
        '72\u00a0dB'
      )
      expect(valuesOf(wrapper, 'Consommation')[1 - washerColumn]).toBe(
        '55,7\u00a0W'
      )
      expect(wrapper.text()).not.toMatch(/HEIGHT|NOISE_LEVEL|POWER_HDR/)
    })

    it('loads each category once, and keeps the skeleton until the last one', async () => {
      let resolveTv = (_config: Record<string, unknown>) => {}
      loadVerticalMock.mockImplementation(id =>
        id === 'tv'
          ? new Promise(resolve => {
              resolveTv = resolve
            })
          : Promise.resolve(CONFIGS[id ?? ''] ?? null)
      )
      const wrapper = await run([washer('A'), tv(), washer('B')])
      expect(loadVerticalMock.mock.calls).toEqual([['washing-machine'], ['tv']])
      expect(wrapper.find(SKELETON).exists()).toBe(true)
      expect(wrapper.find('.compare-grid__row').exists()).toBe(false)

      resolveTv(CONFIGS.tv!)
      await flushPromises()
      expect(wrapper.find(SKELETON).exists()).toBe(false)
      expect(rowOf(wrapper, 'Hauteur')).toBeDefined()
    })

    it('still compares when another category does not load, under the name the product gives', async () => {
      const warn = vi.spyOn(console, 'warn').mockImplementation(() => {})
      loadVerticalMock.mockImplementation(async id => {
        if (id === 'tv') throw new Error('unavailable')
        return CONFIGS[id ?? ''] ?? null
      })
      const wrapper = await run([washer('A'), tv()])
      warn.mockRestore()
      expect(valuesOf(wrapper, 'Hauteur')[0]).toBe('85\u00a0cm')
      expect(rowOf(wrapper, 'Consommation (produit)')).toBeDefined()
    })
  })

  describe('same number of criteria, not the same ones (GOU-4981)', () => {
    const WEIGHTS = { WATER: 0.5, NOISE: 0.2, WEIGHT: 0.2, OLD: 0, BRAND: 0.1 }
    const pair = (
      a: Record<string, { virtual?: boolean }>,
      b: Record<string, { virtual?: boolean }>
    ) => [
      product('A', { score: 14, criteria: 2, scores: a }),
      product('B', { score: 12, criteria: 2, scores: b }),
    ]
    beforeEach(() => {
      loadVerticalMock.mockResolvedValue({
        impactScoreConfig: { criteriasPonderation: WEIGHTS },
      })
    })

    it('warns, and names no best score', async () => {
      const wrapper = await run(
        pair({ WATER: {}, NOISE: {} }, { WATER: {}, WEIGHT: {} })
      )
      expect(
        wrapper.find('[data-testid="compare-criteria-warning"]').exists()
      ).toBe(true)
      expect(wrapper.find('[data-testid="compare-landmarks"]').exists()).toBe(
        false
      )
    })

    it('ignores what the score does not rest on: criterion without weight, value filled in for the product, other score', async () => {
      const wrapper = await run(
        pair(
          { WATER: {}, NOISE: {}, OLD: {} },
          { WATER: {}, NOISE: {}, WEIGHT: { virtual: true }, OTHER: {} }
        )
      )
      expect(
        wrapper.find('[data-testid="compare-criteria-warning"]').exists()
      ).toBe(false)
      expect(wrapper.get('[data-testid="compare-landmarks"]').text()).toContain(
        'Meilleure note : Marque A'
      )
    })

    it('leaves the brand criteria apart, as the count of the API does', async () => {
      const entries = pair(
        { WATER: {}, NOISE: {}, BRAND: {} },
        { WATER: {}, NOISE: {} }
      )
      entries.forEach(entry => {
        const scores = entry.product.scores as {
          impactScore: Record<string, unknown>
        }
        scores.impactScore.brandCriteria = [{ criterion: 'BRAND' }]
      })
      const wrapper = await run(entries)
      expect(
        wrapper.find('[data-testid="compare-criteria-warning"]').exists()
      ).toBe(false)
    })
  })

  describe('focus after "Retirer" (GOU-4981)', () => {
    const removeButton = (wrapper: Wrapper, name: string) =>
      wrapper.get(`[aria-label="Retirer Produit ${name}"]`)
    let host: HTMLElement
    let wrapper: Wrapper | undefined
    beforeEach(() => {
      host = document.body.appendChild(document.createElement('div'))
      vi.mocked(parseCompareHash).mockReturnValue(['A', 'B', 'C'])
    })
    afterEach(() => {
      wrapper?.unmount()
      host.remove()
    })
    const remove = async (name: string, left: CompareProductEntryLike[]) => {
      const button = removeButton(wrapper!, name)
      ;(button.element as HTMLElement).focus()
      await button.trigger('click')
      // What the router does with the new hash.
      loadProductsMock.mockResolvedValue(left)
      vi.mocked(parseCompareHash).mockReturnValue(left.map(({ gtin }) => gtin))
      await useNuxtApp().$router.push({
        hash: `#${left.map(({ gtin }) => gtin).join('Vs')}`,
      })
      await flushPromises()
      await flushPromises()
    }

    it('goes to the product that takes the place, the last one at the end', async () => {
      const [a, b, c] = [product('A'), product('B'), product('C')]
      wrapper = await run([a, b, c, product('D')], host)
      expect(document.activeElement).toBe(document.body)

      await remove('B', [a, c, product('D')])
      expect(document.activeElement).toBe(removeButton(wrapper, 'C').element)

      await remove('D', [a, c])
      expect(document.activeElement).toBe(removeButton(wrapper, 'C').element)
    })

    it('goes to the alert when fewer than two products are left', async () => {
      const [a, b] = [product('A'), product('B')]
      wrapper = await run([a, b], host)
      await remove('A', [b])

      expect(document.activeElement?.getAttribute('role')).toBe('alert')
      expect(document.activeElement?.textContent).toContain(
        'au moins deux produits'
      )
    })
  })

  it('has no line under the score when no product has a count or a date', async () => {
    const wrapper = await run([
      product('A', { score: null }),
      product('B', { score: null }),
    ])

    expect(wrapper.find('[data-testid="compare-score-details"]').exists()).toBe(
      false
    )
  })

  it('links the used offer as every merchant link, and names the merchant of a product only sold used', async () => {
    const usedOffer = {
      price: 342.99,
      currency: 'EUR',
      condition: 'OCCASION',
      datasourceName: 'occasion.example',
      affiliationToken: 'token-occasion',
    }
    const wrapper = await run([
      product('A', { offers: { bestOccasionOffer: usedOffer } }),
      product('B', {
        offers: {
          bestOccasionOffer: {
            ...usedOffer,
            condition: 'REFURBISHED',
            affiliationToken: undefined,
          },
        },
      }),
    ])
    const cards = wrapper.findAll('.compare-products__card')
    const link = cards[0]!.get('[data-testid="compare-used-offer-link"]')

    expect(link.text()).toBe(`Occasion dès ${euro(342.99)}`)
    expect(link.attributes()).toMatchObject({
      href: '/contrib/token-occasion',
      target: '_blank',
      rel: AFFILIATE_LINK_REL,
      referrerpolicy: AFFILIATE_LINK_REFERRER_POLICY,
      'aria-label': `Occasion dès ${euro(342.99)} chez occasion.example : Marque A`,
    })
    expect(cards[0]!.text()).toContain('occasion.example')
    expect(cards[0]!.find('[data-testid="compare-offer-link"]').exists()).toBe(
      false
    )
    expect(wrapper.text()).toContain('Liens affiliés')

    trackProductRedirect.mockClear()
    trackAffiliateClick.mockClear()
    await link.trigger('click')
    expect(trackProductRedirect).toHaveBeenCalledExactlyOnceWith({
      token: 'token-occasion',
      placement: 'compare-header',
      source: 'occasion.example',
      url: '/contrib/token-occasion',
    })
    expect(trackAffiliateClick).toHaveBeenCalledExactlyOnceWith(
      expect.objectContaining({
        placement: 'compare-header',
        merchantName: 'occasion.example',
        gtin: 'A',
        price: 342.99,
        condition: 'OCCASION',
      })
    )

    // No URL: the price stays a text.
    expect(cards[1]!.find('a[target="_blank"]').exists()).toBe(false)
    expect(cards[1]!.text()).toContain(`Reconditionné dès ${euro(342.99)}`)
  })

  it('links the category of the banner to its page', async () => {
    const wrapper = await run([product('A'), product('B')])
    const meta = wrapper.get('.page-banner__meta')

    expect(meta.text()).toBe('Machines à laver · 2 produits')
    expect(meta.get('a').text()).toBe('Machines à laver')
    expect(meta.get('a').attributes('href')).toBe('/lave-linges')
  })

  it('never shows a used price as the new one, and names a refurbished offer', async () => {
    const used = (condition: string) => ({
      bestOccasionOffer: { price: 342.99, currency: 'EUR', condition },
      bestPrice: { price: 342.99, currency: 'EUR' },
    })
    const wrapper = await run([
      product('A', { offers: used('OCCASION') }),
      product('B', { offers: { ...newOffer(500), ...used('REFURBISHED') } }),
    ])
    const cards = wrapper.findAll('.compare-products__card')

    expect(cards[0]!.text()).toContain("Pas d'offre neuve")
    expect(cards[0]!.text()).toContain(`Occasion dès ${euro(342.99)}`)
    expect(cards[1]!.get('.compare-products__price').text()).toContain(
      euro(500)
    )
    expect(cards[1]!.text()).toContain(`Reconditionné dès ${euro(342.99)}`)
    // One new price only: nothing to compare.
    expect(wrapper.text()).not.toContain('Prix neuf le plus bas')
  })

  it('asks to remove a product from its column', async () => {
    const wrapper = await run([product('0001'), product('0002')])
    await wrapper.findAll('.compare-products__remove')[1]!.trigger('click')

    expect(compareStore.removeById).toHaveBeenCalledWith('0002')
    expect(vi.mocked(buildCompareHash)).toHaveBeenLastCalledWith(['0001'])
    expect(routerReplace).toHaveBeenCalled()
  })

  it.each<[string, Array<[string, ProductOptions]>, string[]]>([
    [
      'two products',
      [
        ['A', { score: 14.4, offers: newOffer(700) }],
        ['B', { score: 13, offers: newOffer(650) }],
      ],
      [
        'Meilleure note : Marque A (14,4/20)',
        `Prix neuf le plus bas : Marque B (${euro(650)})`,
      ],
    ],
    [
      'the same product twice',
      [
        ['A', { score: 14.4, offers: newOffer(600) }],
        ['B', { score: 13, offers: newOffer(650) }],
      ],
      [
        `Meilleure note (14,4/20) et prix neuf le plus bas (${euro(600)}) : Marque A`,
      ],
    ],
    [
      'ties, on the displayed value',
      [
        ['A', { score: 14.41, offers: newOffer(600) }],
        ['B', { score: 14.44, offers: newOffer(600) }],
        ['C', { score: 9, offers: newOffer(650) }],
      ],
      [
        'Meilleure note à égalité : Marque A et Marque B (14,4/20)',
        `Prix neuf le plus bas à égalité : Marque A et Marque B (${euro(600)})`,
      ],
    ],
    [
      'a single rated product, a single price',
      [
        ['A', { score: 14, offers: newOffer(600) }],
        ['B', { score: null }],
      ],
      [],
    ],
    [
      'a not rated product among three',
      [
        ['A', { score: 11 }],
        ['B', { score: null }],
        ['C', { score: 12 }],
      ],
      ['Meilleure note : Marque C (12/20)'],
    ],
    [
      'prices in two currencies',
      [
        ['A', { score: null, offers: newOffer(600) }],
        ['B', { score: null, offers: newOffer(500, { currency: 'GBP' }) }],
      ],
      [],
    ],
  ])('names the landmarks: %s', async (_case, products, expected) => {
    expect(
      await landmarksOf(products.map(([model, data]) => product(model, data)))
    ).toEqual(expected)
  })

  it('names no best score on different criteria, and warns under the landmarks', async () => {
    const wrapper = await run([
      product('A', { score: 14, criteria: 7, offers: newOffer(600) }),
      product('B', { score: 13, criteria: 6, offers: newOffer(650) }),
    ])

    expect(wrapper.get('[data-testid="compare-landmarks"]').text()).toBe(
      `Prix neuf le plus bas : Marque A (${euro(600)})`
    )
    expect(
      wrapper
        .find(
          '[data-testid="compare-landmarks"] + [data-testid="compare-criteria-warning"]'
        )
        .exists()
    ).toBe(true)
  })

  it('names no best score across categories', async () => {
    hasMixedVerticalsMock.mockReturnValue(true)
    let resolveVertical: (value: null) => void = () => {}
    loadVerticalMock.mockReturnValue(
      new Promise(resolve => {
        resolveVertical = resolve
      })
    )
    const wrapper = await run([
      product('A', { score: 14 }),
      product('B', { score: 13 }),
    ])
    // The warning comes with the comparison, not above the skeleton.
    expect(wrapper.text()).not.toContain('Alerte')
    resolveVertical(null)
    await flushPromises()

    expect(wrapper.text()).toContain('Alerte')

    expect(wrapper.find('[data-testid="compare-landmarks"]').exists()).toBe(
      false
    )
    expect(wrapper.get('.page-banner__meta').text()).toBe('2 produits')
  })
})

describe('Comparator texts', () => {
  it.each([
    [
      frFR,
      '1 produit est indisponible. Retirez-le',
      '2 produits sont indisponibles. Retirez-les',
    ],
    [
      enUS,
      '1 product is unavailable. Remove it',
      '2 products are unavailable. Remove them',
    ],
  ])(
    'agrees the number of unavailable products (%#)',
    ({ compare }, one, two) => {
      const { t } = createI18n<object, string>({
        legacy: false,
        locale: 'fr-FR',
        messages: { 'fr-FR': { incomplete: compare.errors.incomplete } },
      }).global

      expect(t('incomplete', { count: 1 }, 1)).toContain(one)
      expect(t('incomplete', { count: 2 }, 2)).toContain(two)
    }
  )
})
