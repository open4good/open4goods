import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import { createI18n } from 'vue-i18n'
import { defineComponent, h } from 'vue'
import ProductImpactSubscoreGenericCard from './ProductImpactSubscoreGenericCard.vue'

import frFR from '~~/i18n/locales/fr-FR.json'
import type { ScoreView } from './impact-types'

const VChipStub = defineComponent({
  name: 'VChipStub',
  setup(_props, { slots }) {
    return () => h('span', { class: 'v-chip-stub' }, slots.default?.())
  },
})
const VIconStub = defineComponent({
  name: 'VIconStub',
  props: ['icon'],
  setup(props) {
    return () =>
      h('span', { class: 'v-icon-stub', 'data-icon': props.icon }, props.icon)
  },
})
const VCardStub = defineComponent({
  name: 'VCardStub',
  setup(_props, { slots }) {
    return () => h('div', { class: 'v-card-stub' }, slots.default?.())
  },
})
const VBtnStub = defineComponent({
  name: 'VBtnStub',
  setup(_props, { slots }) {
    return () => h('button', { class: 'v-btn-stub' }, slots.default?.())
  },
})
const VExpansionPanelsStub = defineComponent({
  name: 'VExpansionPanelsStub',
  setup(_props, { slots }) {
    return () =>
      h('div', { class: 'v-expansion-panels-stub' }, slots.default?.())
  },
})
const VExpansionPanelStub = defineComponent({
  name: 'VExpansionPanelStub',
  setup(_props, { slots }) {
    return () =>
      h('section', { class: 'v-expansion-panel-stub' }, slots.default?.())
  },
})
const VExpansionPanelTitleStub = defineComponent({
  name: 'VExpansionPanelTitleStub',
  setup(_props, { slots }) {
    return () =>
      h('h5', { class: 'v-expansion-panel-title-stub' }, slots.default?.())
  },
})
const VExpansionPanelTextStub = defineComponent({
  name: 'VExpansionPanelTextStub',
  setup(_props, { slots }) {
    return () =>
      h('div', { class: 'v-expansion-panel-text-stub' }, slots.default?.())
  },
})

describe('ProductImpactSubscoreGenericCard', () => {
  // ... existing i18n setup ...

  //...

  const i18n = createI18n<object, string>({
    legacy: false,
    locale: 'fr-FR',
    messages: {
      'fr-FR': {
        product: {
          impact: {
            percentile: 'Percentile',
            weightChip: 'Counts for {value}% of the total score',
            importanceTitle: 'Why it matters',
            tableHeaders: {
              ranking: 'Rank',
            },
            rankingBadge: 'Rank {ranking} / {count}',
            rankingBadgeSingle: 'Rank {ranking}',
            lifecycle: {
              USE: 'Use',
              END_OF_LIFE: 'End of life',
            },
            subscores: {
              default: {
                ranking: 'Rank {ranking} out of {count}.',
                readIndicator: {
                  title: 'How to read this indicator',
                  higher: {
                    worst: 'Worst indicator is {worst}.',
                    best: 'Best indicator is {best} across {count} {verticalTitle}.',
                    average:
                      'Average is {average}, equivalent to {averageOn20}/20.',
                    product: '{productName} scores {productOn20}/20.',
                  },
                  lower: {
                    worst: 'Highest indicator is {worst}.',
                    best: 'Lowest indicator is {best} across {count} {verticalTitle}.',
                    average:
                      'Average is {average}, equivalent to {averageOn20}/20.',
                    product: '{productName} scores {productOn20}/20.',
                  },
                },
              },
              repairability_index: {
                ranking: 'Rank {ranking} out of {count}.',
                readIndicator: {
                  title: 'Repairability indicator guidance',
                  higher: {
                    worst: 'Worst repairability indicator is {worst}.',
                    best: 'Best repairability indicator is {best} across {count} {verticalTitle}.',
                    average:
                      'Average repairability is {average}, equivalent to {averageOn20}/20.',
                    product: '{productName} repairability is {productOn20}/20.',
                  },
                  lower: {
                    worst: 'Highest repairability indicator is {worst}.',
                    best: 'Lowest repairability indicator is {best} across {count} {verticalTitle}.',
                    average:
                      'Average repairability is {average}, equivalent to {averageOn20}/20.',
                    product: '{productName} repairability is {productOn20}/20.',
                  },
                },
              },
            },
          },
        },
      },
    },
  })

  const score: ScoreView = {
    id: 'CO2',
    label: 'CO2 emissions',
    description: 'Lower is better',
    relativeValue: 3.6,
    absoluteValue: 42.5,
    absolute: { min: 10, max: 100, avg: 55, count: 200, value: 42.5 },
    energyClassDisplay: 'A',
    distribution: [
      { label: '1', value: 5 },
      { label: '2', value: 10 },
    ],
    coefficient: 0.42,
    ranking: 3,
    on20: 17.3,
    metadatas: {
      coverage: 'High',
    },
  }

  it('renders the header, value summary, chart and explanation details', () => {
    const wrapper = mount(ProductImpactSubscoreGenericCard, {
      props: {
        score,
        productName: 'Demo Product',
        productBrand: 'EcoCorp',
        productModel: 'Air 2000',
        productImage: '/cover.png',
        verticalTitle: 'televisions',
      },
      global: {
        plugins: [i18n],
        stubs: {
          ProductImpactSubscoreChart: true,
          VChip: VChipStub,
          VIcon: VIconStub,
          VCard: VCardStub,
          VBtn: VBtnStub,
          VExpansionPanels: VExpansionPanelsStub,
          VExpansionPanel: VExpansionPanelStub,
          VExpansionPanelTitle: VExpansionPanelTitleStub,
          VExpansionPanelText: VExpansionPanelTextStub,
          ImpactCoefficientBadge: defineComponent({
            name: 'ImpactCoefficientBadgeStub',
            props: [
              'value',
              'labelKey',
              'labelParams',
              'tooltipKey',
              'tooltipParams',
            ],
            setup(props) {
              return () =>
                h(
                  'span',
                  { class: 'coefficient-stub' },
                  `coefficient:${props.value}`
                )
            },
          }),
          ClientOnly: defineComponent({
            name: 'ClientOnlyStub',
            setup(_, { slots }) {
              return () => slots.default?.()
            },
          }),
        },
      },
    })

    expect(wrapper.text()).toContain('coefficient:0.42')
    expect(wrapper.text()).toContain('17,3')
    expect(wrapper.find('.impact-subscore__value-number').text()).toBe('42,5')
    expect(wrapper.text()).toContain('A')
    expect(wrapper.text()).toContain('How to read this indicator')
    expect(wrapper.text()).toContain('Lower is better')
    expect(wrapper.text()).not.toContain('Percentile')
    expect(wrapper.text()).toContain('Rank')
    expect(wrapper.text()).toContain('3')
    expect(wrapper.text()).toContain('High')
    expect(wrapper.text()).not.toContain('Rank 3 out of 200.')
  })

  it('uses specialised translations when available', () => {
    const specializedScore: ScoreView = {
      ...score,
      id: 'REPAIRABILITY_INDEX',
      label: 'Repairability index',
    }

    const wrapper = mount(ProductImpactSubscoreGenericCard, {
      props: {
        score: specializedScore,
        productName: 'Demo Product',
        productBrand: 'EcoCorp',
        productModel: 'Air 2000',
        productImage: '/cover.png',
        verticalTitle: 'televisions',
      },
      global: {
        plugins: [i18n],
        stubs: {
          ProductImpactSubscoreChart: true,
          VChip: VChipStub,
          VIcon: VIconStub,
          VCard: VCardStub,
          VBtn: VBtnStub,
          VExpansionPanels: VExpansionPanelsStub,
          VExpansionPanel: VExpansionPanelStub,
          VExpansionPanelTitle: VExpansionPanelTitleStub,
          VExpansionPanelText: VExpansionPanelTextStub,
          ImpactCoefficientBadge: defineComponent({
            name: 'ImpactCoefficientBadgeStub',
            props: [
              'value',
              'labelKey',
              'labelParams',
              'tooltipKey',
              'tooltipParams',
            ],
            setup(props) {
              return () =>
                h(
                  'span',
                  { class: 'coefficient-stub' },
                  `coefficient:${props.value}`
                )
            },
          }),
          ClientOnly: defineComponent({
            name: 'ClientOnlyStub',
            setup(_, { slots }) {
              return () => slots.default?.()
            },
          }),
        },
      },
    })

    expect(wrapper.text()).toContain('Repairability indicator guidance')
  })

  it('renders lifecycle badges in the header when available', () => {
    const scoreWithLifecycle: ScoreView = {
      ...score,
      participateInACV: ['USE', 'end_of_life'],
    }

    const wrapper = mount(ProductImpactSubscoreGenericCard, {
      props: {
        score: scoreWithLifecycle,
        productName: 'Demo Product',
        productBrand: 'EcoCorp',
        productModel: 'Air 2000',
        productImage: '/cover.png',
        verticalTitle: 'televisions',
      },
      global: {
        plugins: [i18n],
        stubs: {
          ProductImpactSubscoreChart: true,
          VChip: VChipStub,
          VIcon: VIconStub,
          VCard: VCardStub,
          VBtn: VBtnStub,
          VExpansionPanels: VExpansionPanelsStub,
          VExpansionPanel: VExpansionPanelStub,
          VExpansionPanelTitle: VExpansionPanelTitleStub,
          VExpansionPanelText: VExpansionPanelTextStub,
          ImpactCoefficientBadge: true,
          ClientOnly: true,
        },
      },
    })

    const header = wrapper.find('.impact-subscore-header')
    expect(header.exists()).toBe(true)
    expect(header.text()).toContain('Use')
    expect(header.text()).toContain('end_of_life')
  })

  describe('energy class', () => {
    // The API still sends the EPREL file name, which no server hosts (GOU-5213).
    const eprelImage = {
      energyClassImage: 'C-Left-LightGreen-WithAGScale.svg',
    }

    const mountEnergyCard = (energyClassDisplay: string | null) =>
      mount(ProductImpactSubscoreGenericCard, {
        props: {
          score: { ...score, ...eprelImage, energyClassDisplay },
          productName: 'Demo Product',
          productBrand: 'EcoCorp',
          productModel: 'Air 2000',
          productImage: null,
          verticalTitle: 'televisions',
        },
        global: {
          plugins: [i18n],
          stubs: {
            ProductImpactSubscoreHeader: true,
            ProductImpactSubscoreChart: true,
            ProductImpactSubscoreExplanation: true,
            ImpactCoefficientBadge: true,
          },
        },
      })

    it('shows the letter without any label image', () => {
      const wrapper = mountEnergyCard('C')

      expect(wrapper.get('.impact-subscore__badge').text()).toBe('C')
      expect(
        wrapper.get('.impact-subscore__energy').attributes('aria-label')
      ).toBeTruthy()
      expect(wrapper.find('img, v-img, .v-img').exists()).toBe(false)
      expect(wrapper.html()).not.toContain(eprelImage.energyClassImage)
    })

    it('renders no badge when only the image is known', () => {
      const wrapper = mountEnergyCard(null)

      expect(wrapper.find('.impact-subscore__badge').exists()).toBe(false)
      expect(wrapper.html()).not.toContain(eprelImage.energyClassImage)
    })
  })

  describe('criterion value', () => {
    const mountCard = (overrides: Partial<ScoreView>, locale = 'fr-FR') =>
      mount(ProductImpactSubscoreGenericCard, {
        props: {
          score: {
            ...score,
            energyClassDisplay: null,
            absoluteValue: null,
            ...overrides,
          },
          productName: 'Demo Product',
          productBrand: 'EcoCorp',
          productModel: 'Air 2000',
          productImage: null,
          verticalTitle: 'televisions',
        },
        global: {
          plugins: [
            createI18n<object, string>({
              legacy: false,
              // createI18n types the locale as the ones of the app's messages.
              locale: locale as 'fr-FR',
              messages: { [locale]: {} },
              missingWarn: false,
              fallbackWarn: false,
            }),
          ],
          stubs: {
            ProductImpactSubscoreHeader: true,
            ProductImpactSubscoreChart: true,
            ProductImpactSubscoreExplanation: true,
            ProductAttributeSourcingLabel: true,
            ImpactCoefficientBadge: true,
          },
        },
      })

    it.each<[string, Partial<ScoreView>, string, string, string]>([
      [
        'the attribute value, not the rounded score value',
        { attributeValue: '2.42', absoluteValue: '2.4', unit: 'an(s)' },
        'fr-FR',
        '2,42',
        'ans',
      ],
      [
        'the attribute value in English',
        { attributeValue: '2.42', absoluteValue: '2.4', unit: 'year(s)' },
        'en-US',
        '2.42',
        'years',
      ],
      [
        'the unit agreed with the attribute value',
        { attributeValue: '1.96', absoluteValue: '2.0', unit: 'an(s)' },
        'fr-FR',
        '1,96',
        'an',
      ],
      [
        'the score value without attribute value',
        { attributeValue: null, absoluteValue: '55.5', unit: 'kg' },
        'fr-FR',
        '55,5',
        'kg',
      ],
      [
        'a text that is not a number as is',
        { attributeValue: 'Acier 2.0', absoluteValue: '3.1' },
        'fr-FR',
        'Acier 2.0',
        '',
      ],
      [
        'the energy class of the score',
        { attributeValue: '5', absoluteValue: 'C', energyClassDisplay: 'C' },
        'fr-FR',
        'C',
        '',
      ],
      ['a dash without any value', { attributeValue: ' ' }, 'fr-FR', '—', ''],
    ])('shows %s', (_case, overrides, locale, value, unit) => {
      const wrapper = mountCard(overrides, locale)

      expect(wrapper.get('.impact-subscore__attribute-value').text()).toBe(
        value
      )
      expect(wrapper.get('.impact-subscore__value-number').text()).toBe(
        [value, unit].filter(Boolean).join(' ')
      )
    })
  })
})

// Invented scales. The score of a category in version 3 has no `scoring`, which used to fall back to the Sigma text.
describe('ProductImpactSubscoreGenericCard in version 3 (GOU-5826)', () => {
  const mountV3 = (score: Partial<ScoreView>) =>
    mount(ProductImpactSubscoreGenericCard, {
      props: {
        score: {
          id: 'WARRANTY',
          label: 'Garantie',
          relativeValue: 2,
          on20: 8,
          attributeValue: '2',
          unit: 'an(s)',
          absolute: { min: 1, max: 10, avg: 2.1, stdDev: 0.9, count: 200 },
          ranking: 40,
          ...score,
        },
        productName: 'Demo',
        productBrand: '',
        productModel: '',
        productImage: null,
        verticalTitle: 'Téléviseurs',
      },
      global: {
        plugins: [
          createI18n<object, string>({
            legacy: false,
            locale: 'fr-FR',
            messages: { 'fr-FR': frFR },
          }),
        ],
        stubs: { ProductImpactSubscoreChart: true, 'v-icon': true },
      },
    })
  const scaleOf = (wrapper: ReturnType<typeof mountV3>) =>
    wrapper.get('[data-test="subscore-scale"]').text().replace(/\s+/g, ' ')
  const FORMER = /sigma|distribution|percentile|observ|quantile|moyenne|écart/i

  it('explains a warranty of 2 years, 8/20, by its bounds of 0 and 5 years', () => {
    const wrapper = mountV3({
      frozen: {
        version: 3,
        unit: 'an(s)',
        criterion: { criterion: 'WARRANTY', status: 'known', value: 2 },
        config: {
          criterion: 'WARRANTY',
          scaleType: 'bounds',
          worstValue: 0,
          bestValue: 5,
        },
      },
    })
    expect(wrapper.text()).toMatch(/8\s*\/20/)
    expect(scaleOf(wrapper)).toContain(
      '0 an vaut 0/20, 5 ans ou plus valent 20/20.Cette échelle est fixée pour la version 3 : elle ne change pas quand un produit arrive ou part.'
    )
    expect(wrapper.text()).not.toMatch(FORMER)
  })

  it('gives the table of a graded criterion', () => {
    const wrapper = mountV3({
      attributeValue: 'OLED',
      unit: null,
      frozen: {
        version: 3,
        unit: null,
        criterion: { criterion: 'PANEL', valueLabel: 'OLED', value: 0 },
        config: {
          criterion: 'PANEL',
          scaleType: 'grades',
          grades: [
            { grade: 'LCD', value: 1, relativeValue: 4 },
            { grade: 'OLED', value: 0, relativeValue: 1 },
          ],
        },
      },
    })
    expect(
      wrapper.findAll('tbody tr').map(row => row.text().replace(/\s+/g, ''))
    ).toEqual(['LCD16/20', 'OLED4/20'])
    expect(wrapper.text()).not.toMatch(/\b[01]\b(?!\/)/)
  })

  it('describes nothing when the API gives no scale', () => {
    const wrapper = mountV3({
      frozen: { version: 2, unit: 'an(s)', criterion: null, config: null },
    })
    expect(wrapper.find('[data-test="subscore-scale"]').exists()).toBe(false)
    expect(wrapper.text()).not.toMatch(FORMER)
  })
})
