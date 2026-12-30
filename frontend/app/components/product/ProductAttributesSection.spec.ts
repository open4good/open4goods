import { mountSuspended, registerEndpoint } from '@nuxt/test-utils/runtime'
import { flushPromises } from '@vue/test-utils'
import { describe, expect, it, vi, beforeEach, afterEach } from 'vitest'
import { createI18n } from 'vue-i18n'
import { defineComponent, h, ref } from 'vue'
import { ProductDtoFromJSON } from '~~/shared/api-client'
import type { ProductDto } from '~~/shared/api-client'
import { projectProductForPage } from '~~/server/utils/product-page-projection'
import { setsToArrays } from '~~/server/utils/sets-to-arrays'
import deAT from '~~/i18n/locales/de-AT.json'
import enUS from '~~/i18n/locales/en-US.json'
import frFR from '~~/i18n/locales/fr-FR.json'

const runtimeConfigMock = vi.hoisted(() => ({
  public: { staticServer: 'https://static.example' },
}))

vi.mock('#app', async importOriginal => ({
  ...(await importOriginal<typeof import('#app')>()),
  useRuntimeConfig: () => runtimeConfigMock,
}))

vi.mock('#imports', async importOriginal => ({
  ...(await importOriginal<typeof import('#imports')>()),
  useRuntimeConfig: () => runtimeConfigMock,
}))

const isLoggedInRef = ref(false)

vi.mock('~/composables/useAuth', () => ({
  useAuth: () => ({
    isLoggedIn: isLoggedInRef,
  }),
}))

const copySpy = vi.fn()
const copiedRef = ref(false)
vi.mock('@vueuse/core', async importOriginal => ({
  ...(await importOriginal<typeof import('@vueuse/core')>()),
  useClipboard: () => ({
    copy: copySpy,
    copied: copiedRef,
  }),
}))

const VCardStub = defineComponent({
  name: 'VCardStub',
  setup(_, { slots, attrs }) {
    return () =>
      h('div', { class: ['v-card-stub', attrs.class] }, slots.default?.())
  },
})

const VTableStub = defineComponent({
  name: 'VTableStub',
  setup(_, { slots, attrs }) {
    return () =>
      h('table', { class: ['v-table-stub', attrs.class] }, slots.default?.())
  },
})

const VDataTableStub = defineComponent({
  name: 'VDataTableStub',
  props: [
    'headers',
    'items',
    'itemsPerPage',
    'itemClass',
    'density',
    'class',
    'rowProps',
  ],
  setup(props, { slots }) {
    return () =>
      h(
        'div',
        { class: ['v-data-table-stub', props.class] },
        ((props.items as Array<Record<string, unknown>>) ?? []).map(item => {
          const rowClass =
            (typeof props.itemClass === 'function'
              ? props.itemClass(item) // Vuetify 2 legacy / custom prop in stub
              : props.itemClass) ||
            (typeof props.rowProps === 'function'
              ? props.rowProps(item)
              : props.rowProps)

          return h('div', { class: ['v-data-table-row-stub', rowClass] }, [
            slots['item.attribute']?.({ item }),
            slots['item.bestValue']?.({ item }),
            slots['item.sources']?.({ item }),
            slots['item.indexed']?.({ item }),
          ])
        })
      )
  },
})

const VIconStub = defineComponent({
  name: 'VIconStub',
  props: {
    icon: { type: String, default: '' },
    color: { type: String, default: '' },
    size: { type: [Number, String], default: 24 },
  },
  setup(props) {
    return () =>
      h(
        'i',
        {
          class: 'v-icon-stub',
          'data-icon': props.icon,
          'data-color': props.color,
          'data-size': props.size,
        },
        props.icon
      )
  },
})

const VChipStub = defineComponent({
  name: 'VChipStub',
  setup(_, { slots, attrs }) {
    return () =>
      h('span', { class: ['v-chip-stub', attrs.class] }, slots.default?.())
  },
})

const VTooltipStub = defineComponent({
  name: 'VTooltipStub',
  props: {
    text: { type: String, default: '' },
  },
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
    value: { type: String, default: undefined },
  },
  setup(props, { slots, attrs }) {
    return () =>
      h(
        'button',
        {
          class: ['v-btn-stub', attrs.class],
          'data-icon': props.icon,
          'data-density': props.density,
          'data-variant': props.variant,
          type: 'button',
          value: props.value,
        },
        slots.default?.()
      )
  },
})

const VBtnToggleStub = defineComponent({
  name: 'VBtnToggleStub',
  props: ['modelValue'],
  emits: ['update:modelValue'],
  setup(props, { slots, attrs }) {
    return () =>
      h('div', { class: ['v-btn-toggle-stub', attrs.class] }, slots.default?.())
  },
})

const VDividerStub = defineComponent({
  name: 'VDividerStub',
  setup() {
    return () => h('hr', { class: 'v-divider-stub' })
  },
})

const VImgStub = defineComponent({
  name: 'VImgStub',
  props: {
    src: { type: String, default: '' },
    alt: { type: String, default: '' },
  },
  setup(props, { attrs }) {
    return () =>
      h('img', {
        class: ['v-img-stub', attrs.class],
        src: props.src,
        alt: props.alt,
      })
  },
})

const VTextFieldStub = defineComponent({
  name: 'VTextFieldStub',
  props: {
    modelValue: { type: String, default: '' },
    label: { type: String, default: '' },
  },
  emits: ['update:modelValue'],
  setup(props, { emit, attrs }) {
    const onInput = (event: Event) => {
      const target = event.target as HTMLInputElement | null
      emit('update:modelValue', target?.value ?? '')
    }

    return () =>
      h('label', { class: ['v-text-field-stub', attrs.class] }, [
        props.label
          ? h('span', { class: 'v-text-field-stub__label' }, props.label)
          : null,
        h('input', {
          class: 'v-text-field-stub__input',
          value: props.modelValue,
          onInput,
          type: 'text',
        }),
      ])
  },
})

const VCheckboxStub = defineComponent({
  name: 'VCheckboxStub',
  props: {
    modelValue: { type: Boolean, default: false },
    label: { type: String, default: '' },
  },
  emits: ['update:modelValue'],
  setup(props, { emit, attrs }) {
    const onChange = (event: Event) => {
      const target = event.target as HTMLInputElement | null
      emit('update:modelValue', target?.checked ?? false)
    }

    return () =>
      h('label', { class: ['v-checkbox-stub', attrs.class] }, [
        h('input', {
          class: 'v-checkbox-stub__input',
          type: 'checkbox',
          checked: props.modelValue,
          onChange,
        }),
        props.label
          ? h('span', { class: 'v-checkbox-stub__label' }, props.label)
          : null,
      ])
  },
})

const VRowStub = defineComponent({
  name: 'VRowStub',
  setup(_, { slots, attrs }) {
    return () =>
      h('div', { class: ['v-row-stub', attrs.class] }, slots.default?.())
  },
})

const VColStub = defineComponent({
  name: 'VColStub',
  props: {
    cols: { type: [Number, String], default: 12 },
    sm: { type: [Number, String], default: undefined },
    lg: { type: [Number, String], default: undefined },
  },
  setup(_, { slots, attrs }) {
    return () =>
      h('div', { class: ['v-col-stub', attrs.class] }, slots.default?.())
  },
})

const VTimelineStub = defineComponent({
  name: 'VTimelineStub',
  setup(_, { slots }) {
    return () => h('div', { class: 'v-timeline-stub' }, slots.default?.())
  },
})

const VTimelineItemStub = defineComponent({
  name: 'VTimelineItemStub',
  props: {
    dotColor: { type: String, default: '' },
    size: { type: [Number, String], default: 'small' },
    fillDot: { type: Boolean, default: false },
  },
  setup(_, { slots }) {
    return () =>
      h('div', { class: 'v-timeline-item-stub' }, [
        slots.opposite?.(),
        slots.default?.(),
      ])
  },
})

const buildProduct = (): ProductDto => ({
  gtin: 1234567890123,
  base: {
    gtin: 1234567890123,
    creationDate: Date.UTC(2023, 3, 12),
    lastChange: Date.UTC(2024, 4, 1),
    gtinInfo: {
      upcType: 'GTIN_13',
    },
  },
  identity: {
    brand: 'BrandX',
    model: 'Model Y',
    akaBrands: new Set(['Brand X Alternative']),
    akaModels: new Set(['Model Y Prime']),
  },
  attributes: {
    indexedAttributes: {
      weight: {
        name: 'Weight',
        value: '<strong>2 kg</strong>',
        sourcing: {
          bestValue: '2 kg',
          conflicts: false,
          sources: new Set([
            {
              datasourceName: 'datasource-a',
              value: '2 kg',
              language: 'fr',
              icecatTaxonomyId: 1010,
            },
          ]),
        },
      },
      depth: {
        name: 'Depth',
        numericValue: 45,
        sourcing: {
          bestValue: '45 cm',
          conflicts: true,
          sources: new Set([
            {
              datasourceName: 'datasource-a',
              value: '45 cm',
              language: 'fr',
              icecatTaxonomyId: 2020,
            },
            {
              datasourceName: 'datasource-b',
              value: '44 cm',
              language: 'en',
              icecatTaxonomyId: 2020,
            },
          ]),
        },
      },
      wireless: {
        name: 'Wireless',
        sourcing: {
          bestValue: 'Yes',
          conflicts: false,
          sources: new Set(),
        },
      },
    },
    classifiedAttributes: [
      {
        name: 'Performance',
        features: [{ name: 'Battery life', value: '10 h' }],
        unFeatures: [{ name: 'Noise level', value: 'High' }],
        attributes: [
          {
            name: 'Power',
            value: '<em>200 W</em>',
            sourcing: {
              bestValue: '200 W',
              conflicts: false,
              sources: new Set([
                {
                  datasourceName: 'datasource-a',
                  value: '200 W',
                },
              ]),
            },
          },
        ],
      },
      {
        name: 'Dimensions',
        features: [],
        unFeatures: [],
        attributes: [
          {
            name: 'Height',
            value: '120 cm',
            sourcing: {
              bestValue: '120 cm',
              conflicts: false,
              sources: new Set(),
            },
          },
        ],
      },
    ],
  },
})

const i18n = createI18n<object, string>({
  legacy: false,
  locale: 'fr-FR',
  messages: {
    'fr-FR': {
      product: {
        attributes: {
          title: 'Technical specifications',
          subtitle: 'Browse every specification and filter with keywords.',
          searchPlaceholder: 'Search a specification',
          report: enUS.product.attributes.report,
          audit: {
            title: 'Attribute sourcing audit',
            subtitle:
              'Compare indexed attributes with their synonyms and data sources.',
            searchPlaceholder: 'Search attributes',
            filters: {
              indexed: 'Indexed',
              notIndexed: 'Not indexed',
            },
            columns: {
              attribute: 'Attribute',
              bestValue: 'Best value',
              sources: 'Sources',
              indexed: 'Status',
            },
            indexed: 'Indexed',
            notIndexed: 'Not indexed',
            noBestValue: 'No value',
            empty: 'No attribute configuration is available yet.',
            emptyFiltered: 'No attributes match the current filters.',
          },
          main: {
            title: 'Key specifications',
            identity: {
              title: 'Identity card',
              brand: 'Brand',
              akaBrands: 'Also referenced as',
              model: 'Model',
              akaModels: 'Other names',
              knownSince: 'Known since',
              lastUpdated: 'Last update',
              gtin: 'GTIN',
              gtinLabel: 'GTIN barcode reference',
              gtinImageAlt: 'GTIN barcode for {gtin}',
              barcodeType: {
                GTIN_13: 'EAN-13',
              },
              copy: 'Copy',
              copySuccess: 'Copied!',
              empty:
                'Identity information is not yet available for this product.',
            },
            attributes: {
              empty: 'Indexed attributes will appear here when available.',
              outOfTen: '{value}\u00a0/10',
              unverified: 'not verified',
              fromTwin: 'read under barcode {gtin}',
            },
          },
          detailed: {
            title: 'Detailed specifications',
            unknownLabel: 'Specification',
            untitledGroup: 'Additional details',
            empty:
              'No detailed specifications are available for this product yet.',
            noResults: 'No specifications match your search.',
            viewTable: 'Table view',
            viewCards: 'Card view',
            tooltips: {
              viewTable: 'Switch to table view',
              viewCards: 'Switch to card view',
            },
            columns: {
              group: 'Category',
              count: 'Count',
            },
          },
          sourcing: {
            bestValue: 'Best value',
            description: 'Details provided by our trusted data sources.',
            sourceCount: {
              one: '1 source',
              other: '{count} sources',
            },
            columns: {
              source: 'Source',
              value: 'Value',
              language: 'Lang',
              taxonomy: 'Taxo.',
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
      common: {
        boolean: {
          true: 'Yes',
          false: 'No',
        },
      },
    },
  },
})

const mountComponent = async (
  product: ProductDto,
  options?: {
    attributeConfigs?: Array<Record<string, unknown>>
    isLoggedIn?: boolean
    reportSheet?: { name: string; url: string }
  }
) => {
  isLoggedInRef.value = options?.isLoggedIn ?? false
  const module = await import('./ProductAttributesSection.vue')
  const Component = module.default

  const wrapper = await mountSuspended(Component, {
    props: {
      product,
      attributeConfigs: options?.attributeConfigs ?? [],
      reportSheet: options?.reportSheet ?? null,
    },
    global: {
      plugins: [i18n],
      stubs: {
        VCard: VCardStub,
        VTable: VTableStub,
        VDataTable: VDataTableStub,
        VIcon: VIconStub,
        VChip: VChipStub,
        VTooltip: VTooltipStub,
        VBtn: VBtnStub,
        VBtnToggle: VBtnToggleStub,
        VDivider: VDividerStub,
        VImg: VImgStub,
        VTextField: VTextFieldStub,
        VCheckbox: VCheckboxStub,
        VRow: VRowStub,
        VCol: VColStub,
        VTimeline: VTimelineStub,
        VTimelineItem: VTimelineItemStub,
      },
    },
  })

  return wrapper
}

describe('ProductAttributesSection', () => {
  beforeEach(() => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date(Date.UTC(2024, 5, 1)))
  })

  afterEach(() => {
    vi.useRealTimers()
  })

  it('renders the main attributes table with formatted values', async () => {
    const wrapper = await mountComponent(buildProduct())

    const rows = wrapper.findAll('table.v-table-stub tbody tr')
    expect(rows.length).toBeGreaterThanOrEqual(3)

    const mainText = rows.map(row => row.text()).join(' ')
    expect(mainText).toContain('Weight')
    expect(mainText).toContain('2 kg')
    expect(mainText).toContain('Depth')
    expect(mainText).toContain('45 cm')
    expect(mainText).toContain('Wireless')
    expect(mainText).toContain('Yes')

    const richValue = wrapper.find('.product-attributes__table-value')
    expect(richValue.exists()).toBe(true)
    expect(richValue.text()).toContain('2 kg')
  })

  it('appends the configured unit to indexed numeric values', async () => {
    const product = buildProduct()
    product.attributes = {
      ...product.attributes,
      indexedAttributes: {
        WIDTH: { name: 'Width', value: '59.5', numericValue: 59.5 },
        WARRANTY: { name: 'Warranty', value: '2', numericValue: 2 },
        YEAR: { name: 'Year', value: '2023', numericValue: 2023 },
      },
    } as ProductDto['attributes']

    const wrapper = await mountComponent(product, {
      attributeConfigs: [
        { key: 'WIDTH', unit: 'cm' },
        { key: 'WARRANTY', suffix: 'year(s)' },
        { key: 'YEAR' },
      ],
    })

    const mainText = wrapper
      .findAll('table.v-table-stub tbody tr')
      .map(row => row.text())
      .join(' ')
    expect(mainText).toContain('59,5\u00a0cm')
    expect(mainText).toContain('2\u00a0years')
    expect(mainText).toContain('2023')
    expect(mainText).not.toContain('2,023')
  })

  it('shows the official indices out of 10 with one decimal (GOU-3702)', async () => {
    const product = buildProduct()
    product.attributes = {
      ...product.attributes,
      indexedAttributes: {
        DURABILITY_INDEX: {
          name: 'Indice de durabilité',
          value: '7.84772510822511',
          numericValue: 7.84772510822511,
          sourcing: { bestValue: '7.84772510822511', conflicts: false },
        },
        REPAIRABILITY_INDEX: {
          name: 'Indice de réparabilité',
          value: '9',
          numericValue: 9,
        },
        WIDTH: { name: 'Width', value: '59.5', numericValue: 59.5 },
      },
    } as ProductDto['attributes']

    // Product without vertical: no attribute configuration.
    const wrapper = await mountComponent(product, { attributeConfigs: [] })

    const rows = wrapper
      .findAll('table.v-table-stub tbody tr')
      .map(row => row.text())
    const mainText = rows.join(' ')
    expect(mainText).toContain('Indice de durabilité')
    expect(mainText).toContain('7,8\u00a0/10')
    expect(mainText).not.toContain('7.847')
    expect(mainText).not.toContain('7,847')
    expect(mainText).toContain('Indice de réparabilité')
    expect(mainText).toContain('9,0\u00a0/10')
    expect(mainText).not.toContain('DURABILITY_INDEX')
    expect(mainText).not.toContain('REPAIRABILITY_INDEX')
    expect(mainText).toContain('59.5')
  })

  it('marks the values the front-api flags as unverified (GOU-3942)', async () => {
    const product = buildProduct()
    product.attributes = {
      ...product.attributes,
      indexedAttributes: {
        GPU_MODEL: {
          name: 'GPU',
          value: 'GeForce RTX 4060',
          provenance: { sourceClass: 'MERCHANT', confidence: 'LOW' },
          unverified: true,
        },
        WEIGHT: {
          name: 'Weight',
          value: '1.4 kg',
          provenance: { sourceClass: 'ICECAT', confidence: 'HIGH' },
          unverified: false,
        },
        WIDTH: { name: 'Width', value: '35 cm' },
      },
    } as ProductDto['attributes']

    const wrapper = await mountComponent(product)

    const rows = wrapper.findAll('table.v-table-stub tbody tr')
    const rowOf = (label: string) =>
      rows.find(row => row.text().includes(label))
    expect(rowOf('GPU')?.find('.product-attributes__unverified').text()).toBe(
      'not verified'
    )
    expect(
      rowOf('Weight')?.find('.product-attributes__unverified').exists()
    ).toBe(false)
    expect(
      rowOf('Width')?.find('.product-attributes__unverified').exists()
    ).toBe(false)
    expect(frFR.product.attributes.main.attributes.unverified).toBe(
      'non vérifiée'
    )
    expect(enUS.product.attributes.main.attributes.unverified).toBe(
      'not verified'
    )
  })

  it('adds the values of the other barcodes after those of the page (GOU-5506)', async () => {
    const product = buildProduct()
    product.attributes = {
      ...product.attributes,
      indexedAttributes: {
        WIDTH: { name: 'Width', value: '59.5', numericValue: 59.5 },
      },
    } as ProductDto['attributes']
    const rowsOf = async () =>
      (await mountComponent(product)).findAll('table.v-table-stub tbody tr')
    const alone = await rowsOf()
    expect(alone).toHaveLength(1)
    expect(alone[0]?.find('.product-attributes__twin').exists()).toBe(false)

    product.attributes!.twinAttributes = {
      DEPTH: {
        name: 'Depth',
        value: '60',
        numericValue: 60,
        unverified: true,
        sourcing: { bestValue: '60', conflicts: false },
        twinGtin: '4000000000002',
      },
    }
    const joined = await rowsOf()

    expect(joined).toHaveLength(2)
    expect(joined[0]?.html()).toBe(alone[0]?.html())
    expect(joined[1]?.text()).toContain('Depth')
    expect(joined[1]?.text()).toContain('60')
    expect(joined[1]?.find('.product-attributes__unverified').text()).toBe(
      'not verified'
    )
    expect(joined[1]?.find('.product-attributes__twin').text()).toBe(
      'read under barcode 4000000000002'
    )
    // The record of the same source on this page is another one
    expect(
      joined.map(row =>
        row
          .findComponent({ name: 'ProductAttributeSourcingLabel' })
          .props('fromTwin')
      )
    ).toEqual([false, true])
    expect(frFR.product.attributes.main.attributes.fromTwin).toBe(
      'relevée sous le code-barres {gtin}'
    )
    expect(enUS.product.attributes.main.attributes.fromTwin).toBe(
      'read under barcode {gtin}'
    )
  })

  it('receives the values of the other barcodes from the front-api answer (GOU-5506)', async () => {
    // Same steps as `/api/products/{gtin}`: generated client, projection
    // (GOU-5635), JSON of the page payload.
    const fromApi = projectProductForPage(
      ProductDtoFromJSON({
        gtin: 4000000000001,
        attributes: {
          indexedAttributes: {},
          allAttributes: { Depth: { name: 'Depth', value: '61' } },
          twinAttributes: {
            DEPTH: {
              name: 'Depth',
              value: '60',
              numericValue: 60,
              sourcing: {
                bestValue: '60',
                conflicts: false,
                sources: [{ datasourceName: 'eprel', value: '60' }],
              },
              unverified: true,
              twinGtin: '0400000000002',
            },
          },
        },
      })
    )
    const product: ProductDto = JSON.parse(
      JSON.stringify(setsToArrays(fromApi))
    )
    expect(product.attributes?.allAttributes).toEqual({})

    const wrapper = await mountComponent(product, {
      attributeConfigs: [{ key: 'DEPTH', unit: 'cm' }],
    })

    // Direct rows only: the sourcing tooltip holds a table of its own
    const rows = wrapper.findAll(
      '.product-attributes__table--main > tbody > tr'
    )
    expect(rows).toHaveLength(1)
    expect(rows[0]?.text()).toContain('60\u00a0cm')
    expect(rows[0]?.find('.product-attributes__unverified').exists()).toBe(true)
    expect(rows[0]?.find('.product-attributes__twin').text()).toBe(
      'read under barcode 0400000000002'
    )
    expect(
      rows[0]
        ?.findComponent({ name: 'ProductAttributeSourcingLabel' })
        .props('sourcing')
    ).toMatchObject({ sources: [{ datasourceName: 'eprel', value: '60' }] })
  })

  it('shows the label front-api gives to a value code (ADR 0025)', async () => {
    const product = buildProduct()
    product.attributes = {
      ...product.attributes,
      indexedAttributes: {
        INSTALLATION_TYPE: {
          name: 'Installation',
          value: 'FREE_STANDING',
          label: 'Pose libre',
          sourcing: { bestValue: 'FREE_STANDING', conflicts: false },
        },
        COLOR: { name: 'Couleur', value: 'BLACK' },
      },
    } as ProductDto['attributes']

    const wrapper = await mountComponent(product, { attributeConfigs: [] })

    const mainText = wrapper
      .findAll('table.v-table-stub tbody tr')
      .map(row => row.text())
      .join(' ')
    expect(mainText).toContain('Pose libre')
    expect(mainText).not.toContain('FREE_STANDING')
    // Without label, the value is shown as before
    expect(mainText).toContain('BLACK')
  })

  it('formats identity dates in UTC whatever the runtime time zone (SSR/client hydration)', async () => {
    const originalTimeZone = process.env.TZ
    // Browser time zone ahead of the UTC server: 23:30 UTC is already the next day.
    process.env.TZ = 'Europe/Paris'

    try {
      const product = buildProduct()
      product.base = {
        ...product.base,
        creationDate: Date.UTC(2026, 5, 13, 23, 30),
        lastChange: Date.UTC(2026, 9, 21, 22, 15),
      }

      const wrapper = await mountComponent(product)
      const identityValues = wrapper
        .findAll('.product-attributes__identity-value')
        .map(node => node.text())

      expect(identityValues).toContain('13 juin 2026')
      expect(identityValues).toContain('21 oct. 2026')
      expect(identityValues).not.toContain('14 juin 2026')
      expect(identityValues).not.toContain('22 oct. 2026')
    } finally {
      process.env.TZ = originalTimeZone
    }
  })

  it('filters out GTIN-prefixed internal codes from the alternate names list', async () => {
    const product = buildProduct()
    product.identity = {
      ...product.identity,
      akaBrands: new Set(['Brand X Alternative', '8431312260509_CAFR']),
      akaModels: new Set(['Model Y Prime', '3401598765432_XYZ']),
    }

    const wrapper = await mountComponent(product)

    expect(wrapper.text()).toContain('Brand X Alternative')
    expect(wrapper.text()).toContain('Model Y Prime')
    expect(wrapper.text()).not.toContain('8431312260509_CAFR')
    expect(wrapper.text()).not.toContain('3401598765432_XYZ')
  })

  it('filters detailed groups with the search input', async () => {
    const wrapper = await mountComponent(buildProduct())

    const input = wrapper.find('input.v-text-field-stub__input')
    await input.setValue('Power')

    // Switch to cards mode as cards are expected
    // const gridBtn = wrapper
    //   .findAll('.v-btn-stub')
    //   .find(b => b.html().includes('mdi-view-grid'))
    // if (gridBtn) await gridBtn.trigger('click')

    // Simulate toggle change manually as stub doesn't handle click->update
    const toggle = wrapper.findComponent({ name: 'VBtnToggleStub' })
    if (toggle.exists()) {
      toggle.vm.$emit('update:modelValue', 'cards')
    }

    await flushPromises()

    const cards = wrapper.findAll('.product-attributes__detail-card')
    if (cards.length !== 1) {
      console.log('DEBUG: Card count mismatch. Wrapper HTML:', wrapper.html())
    }
    expect(cards).toHaveLength(1)
    expect(cards[0]!.text()).toContain('Power')

    await input.setValue('unknown spec')
    await flushPromises()

    const emptyState = wrapper.find('.product-attributes__empty--detailed')
    expect(emptyState.exists()).toBe(true)
    expect(emptyState.text()).toBe('No specifications match your search.')
  })

  it('renders the attribute audit table for logged-in users', async () => {
    const wrapper = await mountComponent(buildProduct(), {
      isLoggedIn: true,
      attributeConfigs: [
        {
          key: 'weight',
          name: 'Weight',
          synonyms: { icecat: new Set(['weight', 'mass']) },
        },
        {
          key: 'depth',
          name: 'Depth',
          synonyms: { icecat: new Set(['depth']) },
        },
        {
          key: 'color',
          name: 'Color',
          synonyms: { eprel: new Set(['color']) },
        },
      ],
    })

    const rows = wrapper.findAll(
      '.product-attributes__audit-table .v-data-table-row-stub'
    )
    // 3 indexed (Weight, Depth, Wireless) + 4 raw (Power, Height, Battery life, Noise level)
    // 3 indexed (Weight, Depth, Wireless) + 4 raw (Power, Height, Battery life, Noise level)
    expect(rows).toHaveLength(7)
    expect(wrapper.text()).toContain('Attribute sourcing audit')
    expect(wrapper.text()).toContain('Weight')
    // Color is in config but not in data, so it should NOT be shown
    expect(wrapper.text()).not.toContain('Color')
    // Power is raw data, so it SHOULD be shown
    expect(wrapper.text()).toContain('Power')

    const indexedRows = wrapper.findAll(
      '.product-attributes__audit-row--indexed'
    )
    // 3 indexed attributes are now styled as indexed
    expect(indexedRows).toHaveLength(3)

    const unindexedRows = wrapper.findAll(
      '.product-attributes__audit-row--unindexed'
    )
    // 4 raw attributes are unindexed
    expect(unindexedRows).toHaveLength(4)
  })

  it('filters audit table by data source name', async () => {
    const wrapper = await mountComponent(buildProduct(), {
      isLoggedIn: true,
      attributeConfigs: [],
    })

    const input = wrapper.find('input.v-text-field-stub__input')
    await input.setValue('datasource-a')
    await flushPromises()

    // Should verify that rows containing 'datasource-a' are present
    // Weight (indexed) has datasource-a
    // Depth (indexed) has datasource-a
    // Power (raw) has datasource-a
    // Wireless (indexed) has NO sources (set empty)
    // Height (raw) has NO sources
    // So expected: Weight, Depth, Power.
    // We must restrict check to the audit table rows, because 'Wireless' is also a Main Attribute
    // and thus rendered elsewhere in the component.
    const auditRows = wrapper.findAll('.product-attributes__audit-row')
    const auditText = auditRows.map(r => r.text()).join(' ')

    expect(auditText).toContain('Weight')
    expect(auditText).toContain('Depth')
    expect(auditText).toContain('Power')
    expect(auditText).not.toContain('Wireless')
    expect(auditText).not.toContain('Height')
  })

  it('applies correct styling classes to indexed rows', async () => {
    const wrapper = await mountComponent(buildProduct(), {
      isLoggedIn: true,
      attributeConfigs: [],
    })

    // Indexed rows should have 'product-attributes__audit-row--indexed'
    const indexedRows = wrapper.findAll(
      '.product-attributes__audit-row--indexed'
    )
    expect(indexedRows.length).toBeGreaterThan(0)

    // And they should NOT have '--matched' or '--unindexed'
    // Note: The previous logic might have assigned 'matched' to indexed rows if matched?
    // But our new logic strictly assigns 'indexed' first.
    // 'Weight' is indexed. Let's find the row for Weight.
    // In stub, we can't easily find specifically "the row with Weight" by class,
    // but we can assume if we have indexed attributes, we should have the class.
    expect(indexedRows.length).toBe(3) // Weight, Depth, Wireless
  })

  it('renders attributes from allAttributes in audit table', async () => {
    const product = buildProduct()
    // Add an attribute that is ONLY in allAttributes, not in classifiedAttributes
    product.attributes!.allAttributes = {
      'only-in-all': {
        name: 'OnlyInAll',
        value: '123',
        icecatTaxonomyIds: new Set(),
        sourcing: {
          sources: new Set(),
        },
      },
    }

    const wrapper = await mountComponent(product, {
      isLoggedIn: true,
      attributeConfigs: [],
    })

    const auditRows = wrapper.findAll('.product-attributes__audit-row')
    const auditText = auditRows.map(r => r.text()).join(' ')

    expect(auditText).toContain('OnlyInAll')
  })

  it('loads every raw attribute of the audit table after mount (GOU-5635)', async () => {
    // `/api/products/{gtin}` keeps only the raw attributes the page reads.
    const product = buildProduct()
    product.gtin = 3838782960482
    product.attributes!.allAttributes = {
      MIN_GUARANTEED_SPARE_PARTS: {
        name: 'MIN_GUARANTEED_SPARE_PARTS',
        value: '10',
        sourcing: { sources: new Set() },
      },
    }
    registerEndpoint('/api/products/3838782960482/attributes', () => ({
      allAttributes: {
        MIN_GUARANTEED_SPARE_PARTS: {
          name: 'MIN_GUARANTEED_SPARE_PARTS',
          value: '10',
          sourcing: { sources: [] },
        },
        SPIN_NOISE: {
          name: 'Spin noise',
          value: '72 dB',
          sourcing: { sources: [] },
        },
      },
    }))

    const wrapper = await mountComponent(product, {
      isLoggedIn: true,
      attributeConfigs: [],
    })
    await vi.waitFor(() => {
      const auditText = wrapper
        .findAll('.product-attributes__audit-row')
        .map(r => r.text())
        .join(' ')
      expect(auditText).toContain('Spin noise')
    })
    const auditText = wrapper
      .findAll('.product-attributes__audit-row')
      .map(r => r.text())
      .join(' ')
    expect(auditText).toContain('MIN_GUARANTEED_SPARE_PARTS')
  })

  it('absorbs a raw attribute matched to an indexed config by Icecat id', async () => {
    const product = buildProduct()
    product.attributes!.allAttributes = {
      'masse-nette': {
        name: 'Masse nette',
        value: '2 kg',
        icecatTaxonomyIds: new Set([4242]),
        sourcing: { sources: new Set() },
      },
    }

    const wrapper = await mountComponent(product, {
      isLoggedIn: true,
      attributeConfigs: [
        { key: 'weight', name: 'Weight', icecatFeaturesIds: new Set([4242]) },
      ],
    })

    const auditRows = wrapper.findAll('.product-attributes__audit-row')
    const auditText = auditRows.map(r => r.text()).join(' ')

    expect(auditText).toContain('Weight')
    expect(auditText).not.toContain('Masse nette')
  })

  it('displays localized GTIN label and supports copy to clipboard', async () => {
    const product = buildProduct()
    const wrapper = await mountComponent(product)

    // Check localized label (GTIN_13 -> EAN-13)
    const gtinRow = wrapper.find('.product-attributes__gtin-row')
    expect(gtinRow.exists()).toBe(true)
    expect(gtinRow.text()).toContain('EAN-13')

    // Find copy button
    const copyBtn = wrapper.find('.product-attributes__copy-btn')
    expect(copyBtn.exists()).toBe(true)

    // Trigger click
    await copyBtn.trigger('click')

    // Expect copy to be called with the GTIN
    expect(copySpy).toHaveBeenCalledWith('1234567890123')
  })

  it('restores the leading zeros of a numeric GTIN in the barcode and the text (GOU-4131)', async () => {
    const product = buildProduct()
    product.gtin = 42420096072
    product.base!.gtin = 42420096072
    const wrapper = await mountComponent(product)

    const image = wrapper.find('.product-attributes__gtin-image')
    expect(image.attributes('aria-label')).toBe('0042420096072')
    expect(image.attributes('role')).toBe('img')
    expect(image.find('path').attributes('d')).toBe(
      buildGtinBarcode('0042420096072')!.path
    )
    expect(wrapper.find('.product-attributes__gtin-value').text()).toBe(
      '0042420096072'
    )

    await wrapper.find('.product-attributes__copy-btn').trigger('click')
    expect(copySpy).toHaveBeenCalledWith('0042420096072')
  })

  it('links to the contact form prefilled with the product page, not an offer (GOU-5600)', async () => {
    const product = buildProduct()
    product.gtin = 42420096072
    const name = `Télé "Été" & Co #1 +50 % l'écran {gtin} | «\u00a0A\u00a0»`
    const url = 'https://nudger.fr/televiseurs/0042420096072-tele-ete'
    const wrapper = await mountComponent(product, {
      reportSheet: { name, url },
    })

    const links = wrapper.findAll('.product-offer-report')
    expect(links).toHaveLength(1)
    const link = links[0]!
    expect(link.text()).toBe('Report incorrect data')
    expect(link.attributes('rel')).toBe('nofollow')
    expect(link.attributes('aria-label')).toBeUndefined()

    const target = new URL(link.attributes('href')!, 'https://nudger.fr')
    expect(target.pathname).toBe('/contact')
    expect(target.hash).toBe('')
    expect([...target.searchParams.keys()]).toEqual(['subject', 'message'])
    expect(target.searchParams.get('subject')).toBe(
      'Error on a product page: 0042420096072'
    )
    expect(target.searchParams.get('message')).toBe(
      `Product: ${name}\nGTIN: 0042420096072\nPage: ${url}\n\n` +
        'Incorrect data, and the correct value if you know it:'
    )
    // The subject is what separates these messages from those on an offer.
    for (const { product: texts } of [frFR, enUS, deAT]) {
      expect(texts.attributes.report.subject.split('{gtin}')[0]).not.toBe(
        texts.price.report.subject.split('{gtin}')[0]
      )
    }
  })
})
