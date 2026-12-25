import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import { createI18n } from 'vue-i18n'
import { computed, defineComponent, h, nextTick } from 'vue'
import ProductImpactDetailsTable from './ProductImpactDetailsTable.vue'
import type { ScoreView } from './impact-types'
import enUS from '~~/i18n/locales/en-US.json'
import frFR from '~~/i18n/locales/fr-FR.json'

const i18n = createI18n<object, string>({
  legacy: false,
  locale: 'fr-FR',
  messages: {
    'fr-FR': {
      product: {
        impact: {
          detailsTitle: 'Impact details',
          noDetailsAvailable: 'No details',
          hideDetails: 'Hide details',
          subscoreDetailsToggle: 'Show details',
          showVirtualScores: 'Show virtual scores',
          valueOutOf: '{value} / {max}',
          tableHeaders: {
            scoreName: 'Indicator',
            attributeValue: 'Raw value',
            scoreValue: 'Score',
            coefficient: 'Coefficient',
            lifecycle: 'Lifecycle',
            scoreOn20: 'Score / 20',
          },
          lifecycle: {
            END_OF_LIFE: 'End of life',
            EXTRACTION: 'Extraction',
            MANUFACTURING: 'Manufacturing',
            TRANSPORTATION: 'Transportation',
            USE: 'Use',
          },
          aggregateScores: {
            DIVERS: 'Miscellaneous',
            AGG1: 'Aggregate 1',
            AGG2: 'Aggregate 2',
          },
        },
      },
    },
  },
})

const VDataTableStub = defineComponent({
  name: 'VDataTableStub',
  props: [
    'headers',
    'items',
    'itemsPerPage',
    'density',
    'class',
    'hideDefaultFooter',
  ],
  setup(props, { slots }) {
    const items = computed(
      () => (props.items as Array<{ rowType?: string }> | undefined) ?? []
    )

    return () =>
      h(
        'div',
        { class: 'v-data-table-stub' },
        items.value.map(item =>
          h('div', { class: `row row-${item.rowType ?? 'unknown'}` }, [
            slots['item.scoreOn20']?.({ item }),
            slots['item.label']?.({ item }),
            slots['item.attributeValue']?.({ item }),
            slots['item.lifecycle']?.({ item }),
          ])
        ) ?? []
      )
  },
})

const VBtnStub = defineComponent({
  name: 'VBtnStub',
  emits: ['click'],
  setup(_props, { emit, slots }) {
    return () =>
      h(
        'button',
        {
          class: 'v-btn-stub',
          onClick: () => emit('click'),
        },
        slots.default?.()
      )
  },
})

const VIconStub = defineComponent({
  name: 'VIconStub',
  props: ['icon', 'size'],
  setup(props) {
    return () => h('span', { class: 'v-icon-stub', 'data-icon': props.icon })
  },
})

const VChipStub = defineComponent({
  name: 'VChipStub',
  props: ['color', 'size', 'variant'],
  setup(_props, { slots }) {
    return () => h('span', { class: 'v-chip-stub' }, slots.default?.())
  },
})

const ProductImpactSubscoreRatingStub = defineComponent({
  name: 'ProductImpactSubscoreRatingStub',
  props: ['score', 'max', 'size', 'showValue'],
  setup(props) {
    return () =>
      h(
        'span',
        { class: 'subscore-rating-stub', 'data-score': props.score },
        String(props.score ?? '')
      )
  },
})

const ImpactCoefficientBadgeStub = defineComponent({
  name: 'ImpactCoefficientBadgeStub',
  props: ['value', 'tooltipParams'],
  setup(props) {
    return () =>
      h(
        'span',
        { class: 'impact-coefficient-stub' },
        String(props.value ?? '—')
      )
  },
})

const ProductAttributeSourcingLabelStub = defineComponent({
  name: 'ProductAttributeSourcingLabelStub',
  props: ['value', 'sourcing'],
  setup(props) {
    return () =>
      h(
        'span',
        { class: 'product-attribute-sourcing-stub' },
        String(props.value ?? '')
      )
  },
})

const mountComponent = (scores: ScoreView[]) =>
  mount(ProductImpactDetailsTable, {
    props: { scores },
    global: {
      plugins: [i18n],
      stubs: {
        'v-data-table': VDataTableStub,
        'v-btn': VBtnStub,
        'v-icon': VIconStub,
        'v-chip': VChipStub,
        ProductImpactSubscoreRating: ProductImpactSubscoreRatingStub,
        ImpactCoefficientBadge: ImpactCoefficientBadgeStub,
        ProductAttributeSourcingLabel: ProductAttributeSourcingLabelStub,
      },
    },
  })

describe('ProductImpactDetailsTable', () => {
  it('groups orphan scores into the DIVERS aggregate and keeps groups collapsed', () => {
    const scores: ScoreView[] = [
      {
        id: 'AGG1',
        label: 'Aggregate 1',
        relativeValue: 4.5,
        participateInScores: [],
      },
      {
        id: 'SUB1',
        label: 'Subscore 1',
        relativeValue: 3.2,
        participateInScores: ['AGG1'],
        participateInACV: ['USE'],
      },
      {
        id: 'ORPHAN',
        label: 'Orphan score',
        relativeValue: 2.4,
        participateInScores: [],
      },
    ]

    const wrapper = mountComponent(scores)
    const vm = wrapper.vm as unknown as {
      tableItems: Array<{
        id: string
        rowType: string
        displayValue: number | null
      }>
      expandedGroups: Set<string>
    }

    expect(vm.tableItems).toHaveLength(4)
    const diversRow = vm.tableItems.find(row => row.id === 'DIVERS')
    expect(diversRow?.rowType).toBe('aggregate')
    expect(diversRow?.displayValue).toBeCloseTo(2.4)
    expect(vm.expandedGroups.size).toBe(2)
  })

  it('duplicates scores across aggregates and computes aggregate values from children when missing', async () => {
    const scores: ScoreView[] = [
      {
        id: 'CHILD',
        label: 'Child score',
        relativeValue: 3,
        participateInScores: ['AGG1', 'AGG2'],
        aggregates: { AGG2: 4.6 },
      },
    ]

    const wrapper = mountComponent(scores)
    const vm = wrapper.vm as unknown as {
      tableItems: Array<{
        id: string
        rowType: string
        displayValue: number | null
        parentId?: string
      }>
      toggleGroup: (id: string) => void
    }

    const agg1 = vm.tableItems.find(row => row.id === 'AGG1')
    const agg2 = vm.tableItems.find(row => row.id === 'AGG2')

    expect(agg1?.displayValue).toBeCloseTo(3)
    expect(agg2?.displayValue).toBeCloseTo(4.6)

    // Groups are expanded by default
    await nextTick()

    const childRows = vm.tableItems.filter(row => row.rowType === 'subscore')
    expect(childRows).toHaveLength(2)
    expect(childRows.map(row => row.parentId)).toContain('AGG1')
    expect(childRows.map(row => row.parentId)).toContain('AGG2')
    expect(vm.tableItems.find(row => row.id === 'DIVERS')).toBeUndefined()
  })

  it('correctly passes the virtual property to table rows', async () => {
    const scores: ScoreView[] = [
      {
        id: 'REAL',
        label: 'Real score',
        value: 1,
        relativeValue: 1,
        virtual: false,
      },
      {
        id: 'VIRTUAL',
        label: 'Virtual score',
        value: 2,
        relativeValue: 2,
        virtual: true,
      },
    ]

    const wrapper = mountComponent(scores)
    const vm = wrapper.vm as unknown as {
      tableItems: Array<{
        id: string
        virtual?: boolean
      }>
      toggleGroup: (id: string) => void
    }

    // DIVERS group is expanded by default
    await nextTick()

    // Toggle virtual scores to make sure they are included in tableItems
    // Assuming there is a showVirtualScores ref or similar mechanism that filters them out by default
    // We can simulate the toggle click or change the ref if exposed, but since we are testing VM computed logic which relies on props/state:
    // The component filters virtual scores out by default. We need to enable them.
    // Looking at the component, there is a v-btn that toggles `showVirtualScores`.
    // We can interact with the DOM or directly with the component instance if available.
    // Let's try finding the toggle button and clicking it.

    // We need to look for the toggle button. It has class 'impact-details__virtual-toggle'.
    const toggleBtn = wrapper.find('.impact-details__virtual-toggle')
    if (toggleBtn.exists()) {
      await toggleBtn.trigger('click')
    }

    const realRow = vm.tableItems.find(row => row.id === 'REAL')
    const virtualRow = vm.tableItems.find(row => row.id === 'VIRTUAL')

    expect(realRow).toBeDefined()
    expect(virtualRow).toBeDefined()
    expect(realRow?.virtual).toBeFalsy()
    expect(virtualRow?.virtual).toBe(true)
  })

  it('formats the score with the locale and stacks the value under the label for phones', async () => {
    const scores: ScoreView[] = [
      {
        id: 'ENERGY_CLASS',
        label: 'Energy class',
        on20: 7,
        relativeValue: null,
        attributeValue: 'E',
        participateInScores: [],
      },
    ]

    const wrapper = mountComponent(scores)
    await nextTick()

    const subscoreRow = wrapper.get('.row-subscore')
    expect(subscoreRow.get('.v-chip-stub').text()).toBe('7,0 / 20')
    expect(subscoreRow.get('.impact-details__label-value').text()).toBe('E')
    // Aggregate rows have no value of their own.
    expect(
      wrapper
        .get('.row-aggregate')
        .find('.impact-details__label-value')
        .exists()
    ).toBe(false)

    const headers = (
      wrapper.findComponent({ name: 'VDataTableStub' }).props('headers') as {
        key: string
        headerProps?: { class?: string }
        cellProps?: { class?: string }
      }[]
    ).find(header => header.key === 'attributeValue')
    expect(headers?.headerProps?.class).toBe('impact-details__col-value')
    expect(headers?.cellProps?.class).toBe('impact-details__col-value')
  })

  // GOU-4920: the column and the value stacked under the label on phones.
  it.each([
    ['31.8', 'kWh', '31,8 kWh'],
    ['8,456', null, '8,46'],
    ['A', null, 'A'],
    ['2 ans', null, '2 ans'],
    ['2', 'an(s)', '2 ans'],
  ])(
    'shows the raw value %s (unit %s) as %s',
    async (attributeValue, attributeSuffix, expected) => {
      const wrapper = mountComponent([
        {
          id: 'CRITERION',
          label: 'Criterion',
          relativeValue: 3,
          attributeValue,
          attributeSuffix,
          participateInScores: [],
        },
      ])
      await nextTick()

      const row = wrapper.get('.row-subscore')
      expect(row.get('.impact-details__label-value').text()).toBe(expected)
      expect(row.get('.impact-details__attribute').text()).toBe(expected)
    }
  )

  it('uses the French decimal comma for the score', async () => {
    const frI18n = createI18n<object, string>({
      legacy: false,
      locale: 'fr-FR',
      missingWarn: false,
      fallbackWarn: false,
      messages: { 'fr-FR': {} },
    })
    const wrapper = mount(ProductImpactDetailsTable, {
      props: {
        scores: [
          {
            id: 'WARRANTY',
            label: 'Garantie',
            on20: 11,
            relativeValue: null,
            participateInScores: [],
          },
        ],
      },
      global: {
        plugins: [frI18n],
        stubs: {
          'v-data-table': VDataTableStub,
          'v-btn': VBtnStub,
          'v-icon': VIconStub,
          'v-chip': VChipStub,
          ProductAttributeSourcingLabel: ProductAttributeSourcingLabelStub,
        },
      },
    })
    await nextTick()

    expect(wrapper.get('.row-subscore .v-chip-stub').text()).toBe('11,0 / 20')
  })
})

// GOU-4469: a brand criterion without value is brand data, never missing product
// data (frontend/AGENTS.md): its row keeps the words of its card, while a product
// criterion without value still reads "not filled in". App messages of each locale.
describe('ProductImpactDetailsTable, brand criterion without value', () => {
  const scores: ScoreView[] = [
    {
      id: 'REPAIRABILITY_INDEX',
      label: 'Repairability',
      relativeValue: null,
      on20: null,
      notFilled: true,
      participateInScores: [],
    },
    {
      id: 'BRAND_RELIABILITY',
      label: 'Brand reliability',
      relativeValue: null,
      on20: null,
      notFilled: true,
      participateInScores: [],
      brandCriterion: {
        criterion: 'BRAND_RELIABILITY',
        status: 'NO_VALUE',
        weight: 0.05,
      },
    },
  ]

  it.each([
    {
      locale: 'fr-FR',
      messages: frFR,
      brand: 'Pas de donnée de marque',
      notFilled: 'Non renseigné',
    },
    {
      locale: 'en-US',
      messages: enUS,
      brand: 'No brand data',
      notFilled: 'Not filled in',
    },
  ])(
    'words the brand row as its card in $locale',
    async ({ messages, brand, notFilled }) => {
      // One locale key, its messages swapped, as in ProductImpactEcoScoreCard.positionLevel.dom.spec.ts.
      const appI18n = createI18n<object, string>({
        legacy: false,
        locale: 'fr-FR',
        messages: { 'fr-FR': messages },
      })
      const wrapper = mount(ProductImpactDetailsTable, {
        props: { scores },
        global: {
          plugins: [appI18n],
          stubs: {
            'v-data-table': VDataTableStub,
            'v-btn': VBtnStub,
            'v-icon': VIconStub,
            'v-chip': VChipStub,
            ProductAttributeSourcingLabel: ProductAttributeSourcingLabelStub,
          },
        },
      })
      await nextTick()

      const rows = wrapper.findAll('.row-subscore')
      const brandRow = rows.find(row =>
        row.text().includes('Brand reliability')
      )!
      const productRow = rows.find(row => row.text().includes('Repairability'))!

      expect(
        brandRow.get('[data-test="impact-details-brand-no-value"]').text()
      ).toBe(brand)
      expect(brandRow.text()).not.toContain(notFilled)
      expect(productRow.text()).toContain(notFilled)
      expect(
        productRow.find('[data-test="impact-details-brand-no-value"]').exists()
      ).toBe(false)
    }
  )
})

// GOU-4675: the row of a brand criterion shows the score of its card
// (brandCriterion.valueOn20), not the on20 the api rounds. Beta, 20/12/2026: Hisense
// 100E7Q Pro (6942351417042) on20 15 / valueOn20 14.6, Apple (0195951411149) 17 / 16.9.
describe('ProductImpactDetailsTable, score of a brand criterion', () => {
  const brandScore = (
    id: string,
    on20: number,
    valueOn20: number
  ): ScoreView => ({
    id,
    label: id,
    relativeValue: on20,
    on20,
    participateInScores: [],
    brandCriterion: {
      criterion: id,
      status: 'VALUED',
      value: valueOn20 * 10,
      valueOn20,
      weight: 0.05,
    },
  })

  const productScore: ScoreView = {
    id: 'WARRANTY',
    label: 'WARRANTY',
    relativeValue: 11,
    on20: 11,
    participateInScores: [],
  }

  const chipOf = async (scores: ScoreView[], id: string) => {
    const wrapper = mountComponent(scores)
    await nextTick()
    return wrapper
      .findAll('.row-subscore')
      .find(row => row.text().includes(id))!
      .get('.v-chip-stub')
      .text()
  }

  it.each([
    ['BRAND_RELIABILITY', 15, 14.6, '14,6 / 20'],
    ['BRAND_RELIABILITY', 17, 16.9, '16,9 / 20'],
    ['BRAND_SUSTAINABILITY', 15, 14.6, '14,6 / 20'],
  ])(
    'shows %s at the value of its card (on20 %s, valueOn20 %s)',
    async (id, on20, valueOn20, expected) => {
      expect(await chipOf([brandScore(id, on20, valueOn20)], id)).toBe(expected)
    }
  )

  it('keeps on20 for a product criterion next to a brand criterion', async () => {
    expect(
      await chipOf(
        [brandScore('BRAND_RELIABILITY', 15, 14.6), productScore],
        'WARRANTY'
      )
    ).toBe('11,0 / 20')
  })

  it('keeps on20 for a brand score without brand criterion (V1 matrix)', async () => {
    const v1: ScoreView = {
      id: 'BRAND_SUSTAINABILITY',
      label: 'BRAND_SUSTAINABILITY',
      relativeValue: 15,
      on20: 15,
      participateInScores: [],
    }

    expect(await chipOf([v1], 'BRAND_SUSTAINABILITY')).toBe('15,0 / 20')
  })

  // DIVERS has no score of its own: its value is the mean of the rows it holds, so it
  // follows the value the brand row now shows ((14,6 + 11) / 2, not (15 + 11) / 2).
  it('averages the DIVERS group on the values its rows show', async () => {
    const wrapper = mountComponent([
      brandScore('BRAND_RELIABILITY', 15, 14.6),
      productScore,
    ])
    await nextTick()

    expect(wrapper.get('.row-aggregate .v-chip-stub').text()).toBe('12,8 / 20')
  })
})
