import { beforeEach, describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import { createI18n } from 'vue-i18n'
import frFR from '~~/i18n/locales/fr-FR.json'
import { createVuetify } from 'vuetify'
import { defineComponent, h } from 'vue'
import type { Component } from 'vue'
import type { AttributeConfigDto, ProductDto } from '~~/shared/api-client'
import { ECOSCORE_RELATIVE_FIELD } from '~/constants/scores'

vi.mock('vue-router', async importOriginal => ({
  ...(await importOriginal<typeof import('vue-router')>()),
  useRouter: () => ({
    push: vi.fn(),
  }),
}))

vi.mock('~/composables/usePluralizedTranslation', () => ({
  usePluralizedTranslation: () => ({
    translatePlural: (_key: string, count: number) => `${count}`,
  }),
}))

const VDataTableStub = defineComponent({
  name: 'VDataTableStub',
  props: {
    headers: {
      type: Array,
      default: () => [],
    },
    items: {
      type: Array,
      default: () => [],
    },
    sortBy: {
      type: Array,
      default: () => [],
    },
    hideDefaultFooter: {
      type: Boolean,
      default: false,
    },
  },
  emits: ['update:sort-by', 'click:row'],
  setup(props, { slots }) {
    // Renders the score cell of each row, as the real table does.
    return () =>
      h('div', { 'data-test': 'data-table-stub' }, [
        slots.default?.(),
        ...(props.items as Array<{ impactScore: number | null }>).map(item =>
          slots['item.impactScore']?.({ value: item.impactScore, item })
        ),
      ])
  },
})

const CompareToggleStub: Component = {
  inheritAttrs: false,
  props: {
    product: {
      type: Object,
      required: true,
    },
    size: {
      type: String,
      default: 'comfortable',
    },
  },
  setup() {
    return () =>
      h('button', { type: 'button', 'data-test': 'category-product-compare' })
  },
}

const mountTable = async (
  props?: Record<string, unknown>,
  { realTable = false } = {}
) => {
  const module = await import('./CategoryProductTable.vue')
  const CategoryProductTable = module.default

  const i18n = createI18n<object, string>({
    legacy: false,
    locale: 'fr-FR',
    messages: {
      'fr-FR': {
        category: {
          products: {
            headers: {
              compare: 'Compare',
              brand: 'Brand',
              model: 'Model',
              impactScore: 'Impact score',
              bestPrice: 'Best price',
              offers: 'Offers',
              popularAttributes: 'Highlights',
              remainingAttributes: 'Other attributes',
            },
            notRated: 'Not rated',
            priceUnavailable: 'Price unavailable',
            notRatedYet: 'Not rated yet',
          },
        },
        components: {
          impactScoreNote: frFR.components.impactScoreNote,
        },
        common: {
          boolean: {
            true: 'Yes',
            false: 'No',
          },
        },
      },
    },
  })

  const vuetify = createVuetify()

  return mount(CategoryProductTable, {
    props: {
      products: [],
      itemsPerPage: 20,
      popularAttributes: [],
      sortField: null,
      sortOrder: 'desc',
      attributeKeys: [],
      attributeConfigs: {},
      fieldMetadata: {},
      ...props,
    },
    global: {
      plugins: [i18n, vuetify],
      stubs: {
        ...(realTable ? {} : { VDataTableServer: VDataTableStub }),
        CompareToggleButton: CompareToggleStub,
      },
    },
  })
}

const buildProduct = (overrides: Partial<ProductDto> = {}): ProductDto => ({
  gtin: overrides.gtin ?? 1,
  identity: {
    bestName: overrides.identity?.bestName ?? 'Example product',
    model: overrides.identity?.model,
    brand: overrides.identity?.brand ?? 'Brand',
  },
  resources: overrides.resources,
  offers: overrides.offers ?? {
    offersCount: 2,
    bestPrice: {
      price: 499,
      currency: 'EUR',
    },
  },
  attributes: overrides.attributes ?? {
    indexedAttributes: {
      DIAGONALE_POUCES: {
        name: 'Diagonale',
        value: '32',
        numericValue: 32,
      },
    },
  },
  scores: overrides.scores,
  base: overrides.base,
  slug: overrides.slug,
  fullSlug: overrides.fullSlug,
})

describe('CategoryProductTable', () => {
  let attributeConfigs: Record<string, AttributeConfigDto>

  beforeEach(() => {
    attributeConfigs = {
      DIAGONALE_POUCES: {
        key: 'DIAGONALE_POUCES',
        name: 'Screen size',
        suffix: '"',
        filteringType: 'NUMERIC',
      } as AttributeConfigDto,
    }
  })

  it('renders attribute columns with formatted values', async () => {
    const product = buildProduct()

    const wrapper = await mountTable({
      products: [product],
      attributeKeys: ['DIAGONALE_POUCES'],
      attributeConfigs,
      fieldMetadata: {
        'attributes.indexed.DIAGONALE_POUCES.numericValue': {
          mapping: 'attributes.indexed.DIAGONALE_POUCES.numericValue',
          title: 'Screen size',
        },
      },
    })

    const table = wrapper.getComponent(VDataTableStub)
    const headers = table.props('headers') as Array<{ key: string }>
    const items = table.props('items') as Array<Record<string, unknown>>

    expect(
      headers.some(header => header.key === 'attribute:DIAGONALE_POUCES')
    ).toBe(true)
    expect(items[0]!['attribute:DIAGONALE_POUCES']).toBe('32\u00a0"')
  })

  it('agrees the unit of an attribute with its value (GOU-5220)', async () => {
    const wrapper = await mountTable({
      products: [
        buildProduct({
          attributes: {
            indexedAttributes: {
              WARRANTY: { name: 'Garantie', value: '2', numericValue: 2 },
            },
          },
        }),
      ],
      attributeKeys: ['WARRANTY'],
      attributeConfigs: { WARRANTY: { key: 'WARRANTY', suffix: 'an(s)' } },
    })

    const items = wrapper.getComponent(VDataTableStub).props('items') as Array<
      Record<string, unknown>
    >
    expect(items[0]!['attribute:WARRANTY']).toBe('2\u00a0ans')
  })

  it('emits sort updates for attribute columns', async () => {
    const wrapper = await mountTable({
      products: [buildProduct()],
      attributeKeys: ['DIAGONALE_POUCES'],
      attributeConfigs,
      fieldMetadata: {
        'attributes.indexed.DIAGONALE_POUCES.numericValue': {
          mapping: 'attributes.indexed.DIAGONALE_POUCES.numericValue',
          title: 'Screen size',
        },
      },
    })

    const table = wrapper.getComponent(VDataTableStub)
    table.vm.$emit('update:sort-by', [
      { key: 'attribute:DIAGONALE_POUCES', order: 'asc' },
    ])

    expect(wrapper.emitted('update:sort-field')?.[0]?.[0]).toBe(
      'attributes.indexed.DIAGONALE_POUCES.numericValue'
    )
    expect(wrapper.emitted('update:sort-order')?.[0]?.[0]).toBe('asc')
  })

  it('emits sort updates for static sortable columns', async () => {
    const wrapper = await mountTable({
      products: [buildProduct()],
    })

    const table = wrapper.getComponent(VDataTableStub)

    table.vm.$emit('update:sort-by', [{ key: 'brand', order: 'asc' }])
    expect(wrapper.emitted('update:sort-field')?.[0]?.[0]).toBe(
      'attributes.referentielAttributes.BRAND'
    )
    expect(wrapper.emitted('update:sort-order')?.[0]?.[0]).toBe('asc')

    table.vm.$emit('update:sort-by', [{ key: 'impactScore' }])
    expect(wrapper.emitted('update:sort-field')?.[1]?.[0]).toBe(
      ECOSCORE_RELATIVE_FIELD
    )
    expect(wrapper.emitted('update:sort-order')?.[1]?.[0]).toBe('asc')
  })

  // GOU-4871: the API cannot sort on MODEL.
  it('shows the model without offering to sort on it', async () => {
    const wrapper = await mountTable({
      products: [buildProduct({ identity: { model: 'QE55' } })],
    })

    const table = wrapper.getComponent(VDataTableStub)
    const headers = table.props('headers') as Array<{
      key: string
      sortable: boolean
    }>
    const items = table.props('items') as Array<{ model: string }>

    expect(headers.find(header => header.key === 'model')?.sortable).toBe(false)
    expect(items[0]!.model).toBe('QE55')

    table.vm.$emit('update:sort-by', [{ key: 'model', order: 'desc' }])
    expect(wrapper.emitted('update:sort-field')).toBeUndefined()
  })

  it('shows the name, the price and the offers of a line (GOU-5763)', async () => {
    const page = buildProduct({ identity: { model: 'SM-S931B' } })
    const line = {
      ...page,
      identity: { brand: 'SAMSUNG' },
      names: { displayName: 'Samsung Galaxy S25 128 Go' },
      offers: {
        ...page.offers,
        line: {
          offersCount: 60,
          bestPrice: { price: 424.98, currency: 'EUR' as const },
          colors: [],
        },
      },
    }

    const wrapper = await mountTable({ products: [page, line] })
    const [pageRow, lineRow] = wrapper
      .getComponent(VDataTableStub)
      .props('items') as Array<Record<string, unknown>>

    expect(pageRow).toMatchObject({ model: 'SM-S931B', offersCount: 2 })
    expect(lineRow).toMatchObject({
      model: 'Galaxy S25 128 Go',
      offersCount: 60,
    })
    expect(lineRow!.bestPrice).toContain('424')
  })

  // GOU-5963: the table sorted the page again, on the displayed texts ("5 001 €" before "49 999 €").
  it.each(['asc', 'desc'] as const)(
    'keeps the order of the server under a price sort (%s)',
    async sortOrder => {
      const prices = [49999, 24999, 5001, 4999, 899]
      if (sortOrder === 'asc') {
        prices.reverse()
      }
      const wrapper = await mountTable(
        {
          products: prices.map((price, index) =>
            buildProduct({
              gtin: index + 1,
              offers: {
                offersCount: 1,
                bestPrice: { price, currency: 'EUR' },
              },
            })
          ),
          // Fewer than the rows: the page is cut by the server, never by the table.
          itemsPerPage: 3,
          sortField: 'price.minPrice.price',
          sortOrder,
        },
        { realTable: true }
      )

      const shown = wrapper.findAll('tbody tr').map(row =>
        Number(
          row
            .text()
            .match(/([\d\s]+),\d\d/)?.[1]
            ?.replace(/\s/g, '')
        )
      )
      expect(shown).toEqual(prices)
    }
  )

  it('hides the internal Vuetify footer for external pagination', async () => {
    const wrapper = await mountTable()

    const table = wrapper.getComponent(VDataTableStub)

    expect(table.props('hideDefaultFooter')).toBe(true)
  })

  describe('DA v1 note', () => {
    const ranked = buildProduct({
      base: { vertical: 'tv' },
      scores: {
        scores: { ECOSCORE: { value: 10 } },
        impactScore: { status: 'RATED', level: 'poor' },
      } as ProductDto['scores'],
    })

    it('renders the list pastille', async () => {
      const wrapper = await mountTable({ products: [ranked] })

      const note = wrapper.get('.impact-score-note--list')
      expect(note.attributes('data-level')).toBe('poor')
    })
  })
})
