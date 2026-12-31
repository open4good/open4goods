import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import { createI18n } from 'vue-i18n'
import { defineComponent, h } from 'vue'
import ProductAttributeSourcingLabel from '~~/app/components/product/attributes/ProductAttributeSourcingLabel.vue'
import type { ProductDto } from '~~/shared/api-client'
import type { Edition } from '~~/shared/utils/editions'
import { setsToArrays } from '../../utils/sets-to-arrays'

type ProductRouteHandler = (typeof import('./[gtin]'))['default']

const getProductByGtinMock = vi.hoisted(() => vi.fn())
const useProductServiceMock = vi.hoisted(() =>
  vi.fn(() => ({ getProductByGtin: getProductByGtinMock }))
)
const resolveEditionMock = vi.hoisted(() =>
  vi.fn((): { edition: Edition } => ({ edition: 'de-AT' }))
)
const extractBackendErrorDetailsMock = vi.hoisted(() => vi.fn())
const logBackendErrorMock = vi.hoisted(() => vi.fn())
const setEditionCacheHeadersMock = vi.hoisted(() => vi.fn())
const getRouterParamMock = vi.hoisted(() =>
  vi.fn<(event: unknown, name: string) => string | undefined>()
)
const createErrorMock = vi.hoisted(() =>
  vi.fn(
    (input: {
      statusCode: number
      statusMessage?: string
      message?: string
      cause?: unknown
    }) => ({
      ...input,
      isCreateError: true,
    })
  )
)

const VTooltipStub = defineComponent({
  name: 'VTooltipStub',
  props: { text: { type: String, default: '' } },
  setup(props, { slots }) {
    return () =>
      h('div', { class: 'v-tooltip-stub', 'data-text': props.text }, [
        slots.activator?.({ props: {} }),
        h('div', { class: 'v-tooltip-stub__content' }, slots.default?.()),
      ])
  },
})

const VBtnStub = defineComponent({
  name: 'VBtnStub',
  props: {
    icon: { type: Boolean, default: false },
    density: { type: String, default: 'default' },
    variant: { type: String, default: 'text' },
    ariaLabel: { type: String, default: '' },
  },
  setup(props, { slots }) {
    return () =>
      h(
        'button',
        {
          class: 'v-btn-stub',
          'data-icon': props.icon,
          'data-density': props.density,
          'data-variant': props.variant,
          'aria-label': props.ariaLabel,
          type: 'button',
        },
        slots.default?.()
      )
  },
})

const VIconStub = defineComponent({
  name: 'VIconStub',
  props: {
    icon: { type: String, default: '' },
    color: { type: String, default: '' },
  },
  setup(props) {
    return () =>
      h('i', { class: 'v-icon-stub', 'data-color': props.color }, props.icon)
  },
})

const VCardStub = defineComponent({
  name: 'VCardStub',
  setup(_, { slots }) {
    return () => h('div', { class: 'v-card-stub' }, slots.default?.())
  },
})

const VTableStub = defineComponent({
  name: 'VTableStub',
  setup(_, { slots }) {
    return () => h('table', { class: 'v-table-stub' }, slots.default?.())
  },
})

const VDividerStub = defineComponent({
  name: 'VDividerStub',
  setup() {
    return () => h('hr', { class: 'v-divider-stub' })
  },
})

const VChipStub = defineComponent({
  name: 'VChipStub',
  setup(_, { slots }) {
    return () => h('span', { class: 'v-chip-stub' }, slots.default?.())
  },
})

const i18n = createI18n({
  legacy: false,
  locale: 'en',
  messages: {
    en: {
      product: {
        attributes: {
          sourcing: {
            bestValue: 'Best value',
            sourceCount: {
              one: '{count} source',
              other: '{count} sources',
            },
            columns: {
              source: 'Source',
              value: 'Value',
            },
            empty: 'No sourcing information available.',
            status: {
              conflicts: 'Conflicts detected',
              noConflicts: 'No conflicts detected',
            },
            tooltipAriaLabel: 'Show sourcing details',
          },
        },
      },
    },
  },
})

vi.mock('h3', () => ({
  defineEventHandler: (fn: ProductRouteHandler) => fn,
  getRouterParam: getRouterParamMock,
  createError: createErrorMock,
}))

vi.mock('~~/shared/api-client/services/products.services', () => ({
  useProductService: useProductServiceMock,
}))

vi.mock('~~/shared/utils/editions', () => ({
  resolveEdition: resolveEditionMock,
}))

vi.mock('../../utils/log-backend-error', () => ({
  extractBackendErrorDetails: extractBackendErrorDetailsMock,
  logBackendError: logBackendErrorMock,
}))

vi.mock('../../utils/cache-headers', () => ({
  setEditionCacheHeaders: setEditionCacheHeadersMock,
}))

describe('server/api/products/[gtin]', () => {
  let handler: ProductRouteHandler
  let consoleErrorSpy: ReturnType<typeof vi.spyOn>

  beforeEach(async () => {
    vi.resetModules()

    getProductByGtinMock.mockReset()
    useProductServiceMock.mockReturnValue({
      getProductByGtin: getProductByGtinMock,
    })
    resolveEditionMock.mockReturnValue({ edition: 'fr-FR' })
    extractBackendErrorDetailsMock.mockResolvedValue({
      statusCode: 502,
      statusMessage: 'Bad Gateway',
      statusText: 'Bad Gateway',
      bodyText: undefined,
      isResponseError: false,
      logMessage: 'HTTP 502 - Bad Gateway',
    })
    logBackendErrorMock.mockReset()
    getRouterParamMock.mockImplementation((event, name) => {
      const context = (
        event as {
          context?: { params?: Record<string, string | undefined> }
        }
      ).context
      return context?.params?.[name]
    })
    createErrorMock.mockImplementation(input => ({
      ...input,
      isCreateError: true,
    }))

    consoleErrorSpy = vi
      .spyOn(console, 'error')
      .mockImplementation(() => undefined)

    handler = (await import('./[gtin]')).default
  })

  afterEach(() => {
    consoleErrorSpy.mockRestore()
    vi.clearAllMocks()
  })

  it('fetches product data and forwards the domain language', async () => {
    const productResponse = { gtin: 1234567890123, slug: 'test-product' }
    getProductByGtinMock.mockResolvedValue(productResponse)

    const event = {
      node: {
        req: {
          headers: { host: 'nudger.example' },
        },
      },
      context: { params: { gtin: '1234567890123' } },
    } as unknown as Parameters<ProductRouteHandler>[0]

    const response = await handler(event)

    expect(setEditionCacheHeadersMock).toHaveBeenCalledWith(
      event,
      'public, max-age=300, s-maxage=300'
    )
    expect(resolveEditionMock).toHaveBeenCalledWith('nudger.example')
    expect(useProductServiceMock).toHaveBeenCalledWith('fr-FR')
    expect(getProductByGtinMock).toHaveBeenCalledWith(1234567890123, true)
    expect(response).toEqual(productResponse)
  })

  it('serialises sourcing sets to arrays consumable by the UI', async () => {
    // The route returns the Sets of the generated client; the `json-sets`
    // plugin writes them as arrays (GOU-3824).
    const event = {
      node: {
        req: {
          headers: { host: 'nudger.example' },
        },
      },
      context: { params: { gtin: '9876543210987' } },
    } as unknown as Parameters<ProductRouteHandler>[0]

    const productResponse: ProductDto = {
      gtin: 9876543210987,
      slug: 'sourcing-test-product',
      attributes: {
        indexedAttributes: {
          weight: {
            name: 'Weight',
            value: '1 kg',
            sourcing: {
              bestValue: '1 kg',
              conflicts: false,
              sources: new Set([
                {
                  datasourceName: 'icecat.biz',
                  value: '1 kg',
                },
                {
                  datasourceName: 'eprel',
                  value: '1 kg',
                },
              ]),
            },
          },
        },
        classifiedAttributes: [
          {
            name: 'General',
            attributes: [
              {
                name: 'Colour',
                value: 'Black',
                sourcing: {
                  bestValue: 'Black',
                  conflicts: false,
                  sources: new Set([
                    {
                      datasourceName: 'icecat.biz',
                      value: 'Black',
                    },
                    {
                      datasourceName: 'fnac.com',
                      value: 'Black',
                    },
                  ]),
                },
              },
            ],
          },
        ],
      },
    }

    getProductByGtinMock.mockResolvedValueOnce(productResponse)

    const response = setsToArrays(await handler(event))

    const indexedSources =
      response.attributes?.indexedAttributes?.weight?.sourcing?.sources
    expect(Array.isArray(indexedSources)).toBe(true)
    expect(indexedSources).toEqual([
      expect.objectContaining({ datasourceName: 'icecat.biz', value: '1 kg' }),
      expect.objectContaining({ datasourceName: 'eprel', value: '1 kg' }),
    ])

    const groupedSources =
      response.attributes?.classifiedAttributes?.[0]?.attributes?.[0]?.sourcing
        ?.sources
    expect(Array.isArray(groupedSources)).toBe(true)
    expect(groupedSources).toHaveLength(2)

    const wrapper = mount(ProductAttributeSourcingLabel, {
      props: {
        sourcing:
          response.attributes?.indexedAttributes?.weight?.sourcing ?? null,
        value: '1 kg',
      },
      global: {
        plugins: [i18n],
        stubs: {
          VTooltip: VTooltipStub,
          VBtn: VBtnStub,
          VIcon: VIconStub,
          VCard: VCardStub,
          VTable: VTableStub,
          VDivider: VDividerStub,
          VChip: VChipStub,
        },
      },
    })

    const tableRows = wrapper.findAll('.v-table-stub tbody tr')
    expect(tableRows).toHaveLength(2)
    expect(tableRows[0]?.text()).toContain('icecat.biz')
    expect(tableRows[1]?.text()).toContain('eprel')
  })

  describe('projection to what the product page reads (GOU-5635)', () => {
    const fullReference = (id: number, ecoscore: number) => ({
      id,
      fullSlug: `/televiseurs/${id}-reference`,
      bestName: `Reference ${id}`,
      brand: 'BRAND',
      model: `M${id}`,
      scores: {
        scores: {
          ECOSCORE: {
            id: 'ECOSCORE',
            name: 'Impact Score',
            description: 'Long description of the score',
            virtual: true,
            value: ecoscore,
            absolute: { min: 0, max: 20, avg: 10, count: 2010, value: 12 },
            relativ: { min: 0, max: 20, avg: 10, count: 2010, value: 14 },
            metadatas: { unit: 'points' },
            percent: 70,
            on20: ecoscore,
          },
          REPARABILITY: {
            id: 'REPARABILITY',
            name: 'Repairability',
            value: 7,
            absolute: { min: 1, max: 10, avg: 6, value: 7.5 },
          },
        },
        ranking: { globalPosition: 1, globalCount: 2010 },
      },
    })

    const productEvent = () =>
      ({
        node: { req: { headers: { host: 'nudger.example' } } },
        context: { params: { gtin: '8806096732168' } },
      }) as unknown as Parameters<ProductRouteHandler>[0]

    const buildRichProduct = (): ProductDto =>
      ({
        gtin: 8806096732168,
        scores: {
          scores: {
            ECOSCORE: {
              id: 'ECOSCORE',
              name: 'Impact Score',
              value: 13,
              ranking: 482,
              lowestScore: fullReference(111, 4),
              highestScore: fullReference(222, 18),
            },
            WARRANTY: { id: 'WARRANTY', value: 2 },
          },
          ecoscore: {
            id: 'ECOSCORE',
            value: 13,
            lowestScore: fullReference(111, 4),
            highestScore: fullReference(222, 18),
          },
          ranking: {
            globalPosition: 482,
            globalCount: 2010,
            globalBest: fullReference(222, 18),
            globalBetter: fullReference(333, 14),
            specializedPosition: 3,
          },
        },
        attributes: {
          indexedAttributes: {
            WEIGHT: { name: 'Weight', value: '14 kg' },
            MINGUARANTEEDSUPPORTYEARS: { name: 'Support', value: '7' },
          },
          allAttributes: {
            MINGUARANTEEDSUPPORTYEARS: {
              name: 'MINGUARANTEEDSUPPORTYEARS',
              value: '7',
              sourcing: { conflicts: false },
            },
            ECOTAXE: {
              name: 'ECOTAXE',
              value: '12',
              sourcing: { conflicts: true },
            },
            'Panel type': {
              name: 'Panel type',
              value: 'OLED',
              sourcing: { conflicts: false },
            },
            COLOR: { name: 'COLOR', value: 'Black' },
          },
        },
      }) as unknown as ProductDto

    it('keeps the name, link and score values of the reference products', async () => {
      getProductByGtinMock.mockResolvedValue(buildRichProduct())

      const response = await handler(productEvent())
      const ecoscore = response.scores?.scores?.ECOSCORE

      expect(ecoscore).toMatchObject({
        id: 'ECOSCORE',
        value: 13,
        ranking: 482,
      })
      expect(ecoscore?.highestScore).toEqual({
        id: 222,
        fullSlug: '/televiseurs/222-reference',
        bestName: 'Reference 222',
        brand: 'BRAND',
        model: 'M222',
        scores: {
          scores: {
            ECOSCORE: {
              id: 'ECOSCORE',
              value: 18,
              absolute: { value: 12 },
              relativ: { value: 14 },
              percent: 70,
              on20: 18,
            },
            REPARABILITY: {
              id: 'REPARABILITY',
              value: 7,
              absolute: { value: 7.5 },
            },
          },
        },
      })
      expect(ecoscore?.lowestScore?.bestName).toBe('Reference 111')
      expect(response.scores?.scores?.WARRANTY).toEqual({
        id: 'WARRANTY',
        value: 2,
      })
      // `scores.ecoscore` stays: the alternatives and the compare page read it.
      expect(response.scores?.ecoscore).toEqual({
        id: 'ECOSCORE',
        value: 13,
        lowestScore: ecoscore?.lowestScore,
        highestScore: ecoscore?.highestScore,
      })
    })

    it('keeps how the reserved places move the product (GOU-5744)', async () => {
      const product = buildRichProduct()
      const impactScore = { position: 2, placement: 'RESERVED' }
      Object.assign(product.scores!, { impactScore })
      getProductByGtinMock.mockResolvedValue(product)

      const response = await handler(productEvent())

      expect(response.scores?.impactScore).toEqual(impactScore)
    })

    it('drops the scores of the ranking references and keeps their link', async () => {
      getProductByGtinMock.mockResolvedValue(buildRichProduct())

      const response = await handler(productEvent())

      expect(response.scores?.ranking).toEqual({
        globalPosition: 482,
        globalCount: 2010,
        specializedPosition: 3,
        globalBest: {
          id: 222,
          fullSlug: '/televiseurs/222-reference',
          bestName: 'Reference 222',
          brand: 'BRAND',
          model: 'M222',
        },
        globalBetter: {
          id: 333,
          fullSlug: '/televiseurs/333-reference',
          bestName: 'Reference 333',
          brand: 'BRAND',
          model: 'M333',
        },
      })
    })

    it('keeps only the conflicting raw attributes and every indexed one', async () => {
      const product = buildRichProduct()
      getProductByGtinMock.mockResolvedValue(product)

      const response = await handler(productEvent())

      expect(Object.keys(response.attributes?.allAttributes ?? {})).toEqual([
        'ECOTAXE',
      ])
      expect(response.attributes?.indexedAttributes).toEqual({
        WEIGHT: { name: 'Weight', value: '14 kg' },
        MINGUARANTEEDSUPPORTYEARS: { name: 'Support', value: '7' },
      })
      // The backend product is copied, not trimmed in place.
      expect(Object.keys(product.attributes?.allAttributes ?? {})).toHaveLength(
        4
      )
      expect(
        product.scores?.scores?.ECOSCORE?.highestScore?.scores?.scores?.ECOSCORE
          ?.description
      ).toBe('Long description of the score')
    })

    it('keeps the offers of another barcode with their twinGtin (GOU-5504)', async () => {
      const offers = {
        offersCount: 2,
        bestPrice: { price: 399, twinGtin: '4000000000002' },
        headlineOffer: { price: 399, twinGtin: '4000000000002' },
        offersByCondition: {
          NEW: [{ price: 399, twinGtin: '4000000000002' }, { price: 449 }],
        },
      }
      getProductByGtinMock.mockResolvedValue({ ...buildRichProduct(), offers })

      const response = await handler(productEvent())

      expect(getProductByGtinMock).toHaveBeenCalledWith(8806096732168, true)
      expect(response.offers).toEqual(offers)
    })

    it('serves every raw attribute on /api/products/{gtin}/attributes', async () => {
      getProductByGtinMock.mockResolvedValue(buildRichProduct())
      const attributesHandler = (await import('./[gtin]/attributes.get'))
        .default as unknown as ProductRouteHandler

      const response = (await attributesHandler(productEvent())) as unknown as {
        allAttributes: Record<string, unknown>
      }

      expect(Object.keys(response.allAttributes)).toEqual([
        'MINGUARANTEEDSUPPORTYEARS',
        'ECOTAXE',
        'Panel type',
        'COLOR',
      ])
      expect(setEditionCacheHeadersMock).toHaveBeenCalledWith(
        expect.anything(),
        'public, max-age=300, s-maxage=300'
      )
      expect(useProductServiceMock).toHaveBeenCalledWith('fr-FR')
    })
  })

  it('throws a 400 error when the GTIN parameter is missing', async () => {
    getRouterParamMock.mockReturnValueOnce(undefined)

    const event = {
      node: {
        req: {
          headers: { host: 'nudger.example' },
        },
      },
      context: { params: { gtin: undefined } },
    } as unknown as Parameters<ProductRouteHandler>[0]

    await expect(handler(event)).rejects.toMatchObject({ statusCode: 400 })
    expect(useProductServiceMock).not.toHaveBeenCalled()
  })

  it('translates backend errors into HTTP responses', async () => {
    const backendFailure = new Error('backend boom')
    getProductByGtinMock.mockRejectedValueOnce(backendFailure)

    const event = {
      node: {
        req: {
          headers: {
            host: 'nudger.example',
          },
        },
      },
      context: { params: { gtin: '1234567890123' } },
    } as unknown as Parameters<ProductRouteHandler>[0]

    await expect(handler(event)).rejects.toMatchObject({ statusCode: 502 })

    expect(extractBackendErrorDetailsMock).toHaveBeenCalledWith(backendFailure)
    expect(logBackendErrorMock).toHaveBeenCalledWith({
      namespace: 'server/api/products/[gtin]',
      details: expect.objectContaining({
        statusCode: 502,
        logMessage: 'HTTP 502 - Bad Gateway',
      }),
    })
  })
})
