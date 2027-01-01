import { mockNuxtImport, mountSuspended } from '@nuxt/test-utils/runtime'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, nextTick, type PropType } from 'vue'

import ProductImpactDetailsTable from '~/components/product/impact/ProductImpactDetailsTable.vue'
import type { ScoreView } from '~/components/product/impact/impact-types'

// GOU-4469: the details of the ImpactScore of a TV showed "Non renseigné
// BRAND_RELIABILITY". The brand criterion has no attribute config: the page named
// its row after the matrix key, and front-api names a valued brand score after it
// too. The page builds the rows with the real fr-FR messages; the impact section
// is replaced by the details table it renders, fed with the page's scores.

const GTIN = '8806099113629'
const PRODUCT_PATH = `/televiseurs/${GTIN}-samsung-tmr65r85h`

const requestFetchMock = vi.hoisted(() => vi.fn())
const selectCategoryBySlugMock = vi.hoisted(() => vi.fn())

mockNuxtImport('useRoute', () => () => ({
  params: { slug: ['televiseurs', `${GTIN}-samsung-tmr65r85h`] },
  path: PRODUCT_PATH,
  query: {},
  hash: '',
}))
mockNuxtImport('navigateTo', () => vi.fn())
vi.mock('~/composables/categories/useCategories', () => ({
  useCategories: () => ({
    selectCategoryBySlug: selectCategoryBySlugMock,
  }),
}))

// V2 matrix of the category with the brand part active (GOU-4406): front-api
// adds BRAND_RELIABILITY to the weights, without any attribute config.
const CATEGORY = {
  id: 'tv',
  verticalHomeUrl: 'televiseurs',
  verticalHomeTitle: 'Téléviseurs',
  impactScoreConfig: {
    criteriasPonderation: { POWER_CONSUMPTION: 0.95, BRAND_RELIABILITY: 0.05 },
  },
  attributesConfig: {
    configs: [
      {
        key: 'POWER_CONSUMPTION',
        name: 'Consommation électrique',
        asScore: true,
      },
    ],
  },
  availableImpactScoreCriterias: ['POWER_CONSUMPTION'],
}

const score = (id: string, name: string, value: number) => ({
  id,
  name,
  value,
  on20: value * 4,
  relativ: { value },
  absolute: { value, min: 0, max: 5 },
})

const productWith = (brandCriterion: Record<string, unknown>) => ({
  gtin: GTIN,
  slug: 'samsung-tmr65r85h',
  fullSlug: PRODUCT_PATH.slice(1),
  names: { pageTitle: 'Samsung TMR65R85H' },
  identity: { brand: 'SAMSUNG', model: 'TMR65R85H' },
  offers: { offersByCondition: {} },
  scores: {
    scores: {
      ECOSCORE: score('ECOSCORE', 'ImpactScore', 2.6),
      POWER_CONSUMPTION: score(
        'POWER_CONSUMPTION',
        'Consommation électrique',
        3
      ),
      ...(brandCriterion.status === 'VALUED'
        ? // front-api names the score after its key (no attribute config).
          {
            BRAND_RELIABILITY: score(
              'BRAND_RELIABILITY',
              'BRAND_RELIABILITY',
              3.9
            ),
          }
        : {}),
    },
    impactScore: {
      status: 'RATED',
      currentMethodologyVersion: 2,
      methodologyVersion: 2,
      brandCriteria: [
        { criterion: 'BRAND_RELIABILITY', weight: 0.05, ...brandCriterion },
      ],
    },
  },
})

// The impact section reduced to its details table and the radar axis names.
const ImpactSectionStub = defineComponent({
  name: 'ProductImpactSectionStub',
  props: {
    scores: { type: Array as PropType<ScoreView[]>, default: () => [] },
    radarData: {
      type: Object as PropType<{ axes?: { name: string }[] } | null>,
      default: null,
    },
  },
  setup(props) {
    return () =>
      h('div', { 'data-test': 'impact-section' }, [
        h(ProductImpactDetailsTable, { scores: props.scores }),
        h(
          'ul',
          { 'data-test': 'radar-axes' },
          (props.radarData?.axes ?? []).map(axis => h('li', axis.name))
        ),
      ])
  },
})

const simpleStub = (name: string) =>
  defineComponent({
    name,
    setup(_props, { slots }) {
      return () => h('div', slots.default?.())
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
        ProductImpactSection: ImpactSectionStub,
        ProductPriceSection: simpleStub('ProductPriceSection-stub'),
        ProductAlternatives: simpleStub('ProductAlternatives-stub'),
        ProductBuyingGuides: simpleStub('ProductBuyingGuides-stub'),
        ProductAttributesSection: simpleStub('ProductAttributesSection-stub'),
        ProductDocumentationSection: simpleStub(
          'ProductDocumentationSection-stub'
        ),
        ProductAdminSection: simpleStub('ProductAdminSection-stub'),
        NudgeToolWizard: simpleStub('NudgeToolWizard-stub'),
      },
    },
  })
}

const brandRowOf = (wrapper: Awaited<ReturnType<typeof mountProductPage>>) =>
  wrapper
    .findAll('.impact-details__label')
    .find(label => label.text().includes('Fiabilité de la marque'))

describe('ProductPage, label of the brand criterion (GOU-4469)', () => {
  beforeEach(() => {
    // The product is cached under its GTIN by useAsyncData.
    clearNuxtData()
    useNuxtApp().$fetch = requestFetchMock as unknown as typeof $fetch
    requestFetchMock.mockReset()
    selectCategoryBySlugMock.mockReset()
    selectCategoryBySlugMock.mockResolvedValue(CATEGORY)
  })

  it('names the row of a product without brand value, never "Non renseigné"', async () => {
    requestFetchMock.mockResolvedValue(
      productWith({ status: 'NO_VALUE', value: null, valueOn20: null })
    )
    const wrapper = await mountProductPage()
    const details = wrapper.get('[data-test="impact-section"]')

    expect(
      details.findAll('.impact-details__indicator').length
    ).toBeGreaterThan(0)
    const row = brandRowOf(wrapper)
    expect(row).toBeDefined()
    // Brand data, not missing product data (frontend/AGENTS.md): the row says
    // so in the words of its card.
    const tableRow = row!.element.closest('tr')!
    expect(tableRow.textContent).toContain('Pas de donnée de marque')
    expect(tableRow.textContent).not.toContain('Non renseigné')
    expect(details.text()).not.toContain('Non renseigné')
    expect(details.text()).not.toContain('BRAND_RELIABILITY')
    // The other criteria keep their label.
    expect(details.text()).toContain('Consommation électrique')

    // Its card, once the row is expanded: no key in its header either.
    await row!.trigger('click')
    await nextTick()
    expect(
      details.get('[data-test="brand-criterion-notice"]').text()
    ).toContain('Pas de donnée de marque')
    expect(details.text()).not.toContain('BRAND_RELIABILITY')
  })

  it('names the row and the radar axis of a valued brand score', async () => {
    requestFetchMock.mockResolvedValue(
      productWith({ status: 'VALUED', value: 155, valueOn20: 15.5 })
    )
    const wrapper = await mountProductPage()
    const details = wrapper.get('[data-test="impact-section"]')

    expect(brandRowOf(wrapper)).toBeDefined()
    expect(
      wrapper.findAll('[data-test="radar-axes"] li').map(axis => axis.text())
    ).toEqual(['Consommation électrique', 'Fiabilité de la marque'])
    expect(details.text()).not.toContain('BRAND_RELIABILITY')
  })
})

// Invented weights and scales.
describe('ProductPage in version 3 (GOU-5826)', () => {
  const CONFIG = {
    criterion: 'DISPLAY_PANEL_FAMILY',
    scaleType: 'grades',
    grades: [
      { grade: 'LCD', value: 1, relativeValue: 4 },
      { grade: 'OLED', value: 0, relativeValue: 1 },
    ],
  }
  const mountV3 = async (methodologyVersion: number) => {
    clearNuxtData()
    useNuxtApp().$fetch = requestFetchMock as unknown as typeof $fetch
    selectCategoryBySlugMock.mockResolvedValue({
      ...CATEGORY,
      attributesConfig: {
        configs: [
          ...CATEGORY.attributesConfig.configs,
          {
            key: 'DISPLAY_PANEL_FAMILY',
            name: 'Dalle',
            asScore: true,
            numericMapping: { LCD: 1, OLED: 0 },
          },
        ],
      },
      availableImpactScoreCriterias: [
        'POWER_CONSUMPTION',
        'DISPLAY_PANEL_FAMILY',
        'WARRANTY',
        'WEIGHT',
      ],
      impactScoreConfig: {
        methodologyVersion: 3,
        scaleRevision: 'rev-1',
        criteriasPonderation: {
          POWER_CONSUMPTION: 0.4,
          DISPLAY_PANEL_FAMILY: 0.3,
          WARRANTY: 0.2,
          WEIGHT: 0.1,
        },
        criteria: [CONFIG],
      },
    })
    const product = productWith({ status: 'NO_VALUE' })
    requestFetchMock.mockResolvedValue({
      ...product,
      scores: {
        scores: {
          ...product.scores.scores,
          DISPLAY_PANEL_FAMILY: score('DISPLAY_PANEL_FAMILY', 'Dalle', 0),
        },
        impactScore: {
          status: 'RATED',
          currentMethodologyVersion: 3,
          methodologyVersion,
          scaleRevision: 'rev-1',
          criteria: [
            {
              criterion: 'DISPLAY_PANEL_FAMILY',
              status: 'known',
              value: 0,
              valueLabel: 'OLED',
              relativeValue: 1,
            },
            { criterion: 'POWER_CONSUMPTION', status: 'known', value: 3 },
            { criterion: 'WARRANTY', status: 'unknown' },
            { criterion: 'WEIGHT', status: 'notApplicable' },
          ],
        },
      },
    })
    const wrapper = await mountProductPage()
    const scores = wrapper.findComponent(ImpactSectionStub).props('scores')
    return {
      wrapper,
      byId: new Map(scores.map(view => [view.id, view])),
      rows: wrapper
        .findAll('[data-test="impact-section"] tbody tr')
        .map(row => row.text().replace(/\s+/g, ' ')),
    }
  }

  it('names the panel and tells unknown from not applicable', async () => {
    const { wrapper, byId, rows } = await mountV3(3)
    expect(byId.get('DISPLAY_PANEL_FAMILY')).toMatchObject({
      attributeValue: 'OLED',
      absoluteValue: 'OLED',
      on20: 4,
      distribution: [],
      frozen: { config: CONFIG },
    })
    expect(byId.get('WARRANTY')).toMatchObject({ notFilled: true })
    expect(rows.filter(row => row.includes('Inconnu'))).toHaveLength(1)
    expect(rows.filter(row => row.includes('Sans objet'))).toHaveLength(1)
    // No axis for a code.
    expect(
      wrapper.findAll('[data-test="radar-axes"] li').map(axis => axis.text())
    ).toEqual(['Consommation électrique'])
  })

  it('describes no scale for a product still in version 2', async () => {
    const { byId, rows } = await mountV3(2)
    expect(byId.get('POWER_CONSUMPTION')?.frozen).toEqual({
      version: 2,
      criterion: null,
      config: null,
      unit: null,
    })
    expect(rows.join()).not.toMatch(/Inconnu|Sans objet/)
    // Neither the criteria nor the weights of version 3 are those of this score.
    expect(rows.join()).not.toContain('Non renseigné')
    expect([...byId.values()].map(view => view.coefficient ?? null)).toEqual(
      [...byId.values()].map(() => null)
    )
  })

  it('gives the weight a criterion has on this air conditioner', async () => {
    clearNuxtData()
    useNuxtApp().$fetch = requestFetchMock as unknown as typeof $fetch
    const names = {
      CLASSE_ENERGY: 'Classe énergie',
      NOISE_LEVEL: 'Bruit',
      POWER_CONSUMPTION_TYPICAL: 'Consommation horaire',
    }
    const ids = Object.keys(names) as (keyof typeof names)[]
    selectCategoryBySlugMock.mockResolvedValue({
      ...CATEGORY,
      id: 'air-conditioner',
      attributesConfig: {
        configs: ids.map(key => ({ key, name: names[key], asScore: true })),
      },
      availableImpactScoreCriterias: ids,
      impactScoreConfig: {
        methodologyVersion: 3,
        scaleRevision: 'rev-1',
        criteriasPonderation: {
          CLASSE_ENERGY: 0.5,
          NOISE_LEVEL: 0.3,
          POWER_CONSUMPTION_TYPICAL: 0.2,
        },
        criteria: [],
      },
    })
    requestFetchMock.mockResolvedValue({
      ...productWith({ status: 'NO_VALUE' }),
      scores: {
        scores: {
          ECOSCORE: score('ECOSCORE', 'ImpactScore', 2.6),
          CLASSE_ENERGY: {
            ...score('CLASSE_ENERGY', names.CLASSE_ENERGY, 3),
            metadatas: {
              twinGtin: '4000000000002',
              twinSource: 'other-source',
            },
          },
        },
        impactScore: {
          status: 'RATED',
          currentMethodologyVersion: 3,
          methodologyVersion: 3,
          scaleRevision: 'rev-1',
          criteria: [
            {
              criterion: 'CLASSE_ENERGY',
              status: 'known',
              relativeValue: 3,
              maxPoints: 12.5,
            },
            { criterion: 'NOISE_LEVEL', status: 'unknown', maxPoints: 7.5 },
            { criterion: 'POWER_CONSUMPTION_TYPICAL', status: 'notApplicable' },
          ],
        },
      },
    })
    const wrapper = await mountProductPage()
    const openCard = async (name: string) => {
      const label = wrapper
        .findAll('.impact-details__label')
        .find(item => item.text().includes(name))!
      await label.trigger('click')
      await nextTick()
      const card = wrapper
        .findAll('.impact-subscore')
        .find(item => item.text().includes(name))!
      return card.text().replace(/\s+/g, ' ')
    }
    const energy = await openCard(names.CLASSE_ENERGY)
    expect(energy).toContain('Compte pour 63% de la note totale')
    expect(energy).not.toMatch(/twin|4000000000002|other-source/)
    expect(await openCard(names.NOISE_LEVEL)).toContain(
      'Compte pour 38% de la note totale'
    )
    expect(await openCard(names.POWER_CONSUMPTION_TYPICAL)).not.toContain(
      'Compte pour'
    )
  })
})
