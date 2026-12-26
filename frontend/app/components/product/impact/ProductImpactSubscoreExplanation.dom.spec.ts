import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import { createI18n } from 'vue-i18n'
import { defineComponent, h, ref } from 'vue'
import ProductImpactSubscoreExplanation from './ProductImpactSubscoreExplanation.vue'
import { impactMethodologyHrefKey } from './impact-types'
import type { ScoreView } from './impact-types'
import { resolveLocalizedRoutePath } from '~~/shared/utils/localized-routes'
import enUS from '../../../../i18n/locales/en-US.json'

describe('ProductImpactSubscoreExplanation', () => {
  const i18n = createI18n<object, string>({
    legacy: false,
    locale: 'fr-FR',
    // The app ships fr-FR only: the English labels are fed to that locale.
    messages: {
      'fr-FR': enUS,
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

  const VChipStub = defineComponent({
    name: 'VChipStub',
    setup(_props, { slots }) {
      return () => h('span', { class: 'v-chip-stub' }, slots.default?.())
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

  const globalOptions = {
    plugins: [i18n],
    stubs: {
      VIcon: VIconStub,
      VChip: VChipStub,
      VCard: VCardStub,
      VBtn: VBtnStub,
      VExpansionPanels: VExpansionPanelsStub,
      VExpansionPanel: VExpansionPanelStub,
      VExpansionPanelTitle: VExpansionPanelTitleStub,
      VExpansionPanelText: VExpansionPanelTextStub,
    },
  }

  // Mock global Nudger objects if needed, or just rely on i18n
  // The component imports 'useI18n' from 'vue-i18n'

  const baseScore: ScoreView = {
    id: 'test-score',
    label: 'Test Score',
    description: 'A test score description',
    value: 3.5,
    relativeValue: 3.5,
    on20: 14,
    impactBetterIs: 'GREATER',
    scoring: {
      normalization: {
        method: 'SIGMA',
        params: { sigmaK: 2 },
      },
      scale: { min: 0, max: 5 },
    },
    absolute: {
      min: 1.0,
      max: 5.0,
      avg: 2.5,
      count: 100,
      value: 3.5,
    },
  }

  const defaultProps = {
    score: baseScore,
    absoluteValue: '3.5 kg',
    productName: 'Test Product',
    productBrand: 'Test Brand',
    productModel: 'Test Model',
    verticalTitle: 'Ovens',
  }

  it('renders the explanation title', () => {
    const wrapper = mount(ProductImpactSubscoreExplanation, {
      props: defaultProps,
      global: globalOptions,
    })
    expect(wrapper.text()).toContain('How to read this indicator')
  })

  it('displays the average as a pivot score of 10/20 (Sigma scoring)', () => {
    const wrapper = mount(ProductImpactSubscoreExplanation, {
      props: defaultProps,
      global: globalOptions,
    })

    // Check for the updated text structure
    const text = wrapper.text()
    expect(text).toContain('the average reaches 2,5')
  })

  it('displays the product score on 20 scale using the provided on20 value', () => {
    const wrapper = mount(ProductImpactSubscoreExplanation, {
      props: defaultProps,
      global: globalOptions,
    })

    const text = wrapper.text()
    // Product on 20 is 14
    expect(text).toContain('Test Brand Test Model posts a test score of 3,5')
    expect(text).toContain('converts to 14/20')
  })

  it('displays min and max values without claiming they are 0/20 or 20/20', () => {
    const wrapper = mount(ProductImpactSubscoreExplanation, {
      props: defaultProps,
      global: globalOptions,
    })

    const text = wrapper.text()

    // Worst (Lowest for HIGHER impactBetterIs)
    expect(text).toContain('The lowest test score recorded is 1.')
    expect(text).not.toContain('corresponds to a 0/20 score')

    // Best (Highest for HIGHER impactBetterIs)
    expect(text).toContain(
      'The highest test score observed among the 100 ovens is 5.'
    )
    expect(text).not.toContain('worth 20/20')
  })

  it('handles "impactBetterIs LOWER" correctly (Worst is High, Best is Low)', () => {
    const scoreLower: ScoreView = {
      ...baseScore,
      impactBetterIs: 'LOWER',
      absolute: { ...baseScore.absolute!, min: 10, max: 50, avg: 30 },
    }

    const wrapper = mount(ProductImpactSubscoreExplanation, {
      props: { ...defaultProps, score: scoreLower },
      global: globalOptions,
    })

    const text = wrapper.text()
    // Best (Lowest for LOWER impactBetterIs)
    expect(text).toContain(
      'The lowest test score observed among the 100 ovens is 10.'
    )
  })

  it('displays unit when provided', () => {
    const scoreWithUnit: ScoreView = {
      ...baseScore,
      unit: 'kg',
    }

    const wrapper = mount(ProductImpactSubscoreExplanation, {
      props: { ...defaultProps, score: scoreWithUnit },
      global: globalOptions,
    })

    const text = wrapper.text()
    expect(text).toContain('2,5kg') // Average with unit
    expect(text).toContain('5kg') // Max with unit
  })

  it.each([
    [
      'de-AT',
      'Jahr(e)',
      ['1 Jahr.', '2,5 Jahre', 'is 5 Jahre.', 'of 3,5 Jahre,', '(1 Jahr)'],
    ],
    [
      'fr-FR',
      'an(s)',
      ['1 An.', '2,5 Ans', 'is 5 Ans.', 'of 3,5 Ans,', '(1 An)'],
    ],
    [
      'fr-FR',
      'cycle(s)',
      ['1 cycle.', '2,5 cycles', 'is 5 cycles.', 'of 3,5 cycles,', '(1 cycle)'],
    ],
  ] as const)(
    'agrees and separates the unit in %s: %s',
    (locale, unit, expected) => {
      const wrapper = mount(ProductImpactSubscoreExplanation, {
        props: {
          ...defaultProps,
          score: {
            ...baseScore,
            unit,
            absolute: { ...baseScore.absolute, stdDev: 1 },
          },
        },
        global: {
          ...globalOptions,
          plugins: [
            createI18n<object, string>({
              legacy: false,
              locale,
              messages: { [locale]: enUS },
            }),
          ],
        },
      })

      const text = wrapper.text()
      expected.forEach(value => expect(text).toContain(value))
      expect(text).not.toContain(unit)
    }
  )

  it('displays distribution explanation when stdDev is present', () => {
    const scoreWithSigma: ScoreView = {
      ...baseScore,
      unit: 'W',
      absolute: {
        ...baseScore.absolute,
        stdDev: 1.5,
      },
    }

    const wrapper = mount(ProductImpactSubscoreExplanation, {
      props: { ...defaultProps, score: scoreWithSigma },
      global: globalOptions,
    })

    const text = wrapper.text()
    expect(text).toContain('Standard deviation (1,5W)')
  })

  it('shows the highest real value as the first position', () => {
    const wrapper = mount(ProductImpactSubscoreExplanation, {
      props: { ...defaultProps, score: { ...baseScore, ranking: 99 } },
      global: globalOptions,
    })

    expect(wrapper.text()).toContain('Rank 1/100')
  })

  it('shows the lowest real value as the last position', () => {
    const wrapper = mount(ProductImpactSubscoreExplanation, {
      props: { ...defaultProps, score: { ...baseScore, ranking: 0 } },
      global: globalOptions,
    })

    expect(wrapper.text()).toContain('Rank 100/100')
  })

  it('does not rank an imputed criterion', () => {
    const wrapper = mount(ProductImpactSubscoreExplanation, {
      props: {
        ...defaultProps,
        score: { ...baseScore, ranking: 633, virtual: true },
      },
      global: globalOptions,
    })

    expect(wrapper.text()).not.toContain('Rank ')
  })

  it('links to the methodology of the product category', () => {
    const wrapper = mount(ProductImpactSubscoreExplanation, {
      props: defaultProps,
      global: {
        ...globalOptions,
        provide: {
          [impactMethodologyHrefKey as symbol]: ref('/fours/ecoscore'),
        },
      },
    })

    expect(
      wrapper
        .find('.impact-subscore-explanation__method-link')
        .attributes('href')
    ).toBe('/fours/ecoscore')
  })

  it('links to the generic methodology without a category', () => {
    const wrapper = mount(ProductImpactSubscoreExplanation, {
      props: defaultProps,
      global: globalOptions,
    })

    const href = wrapper
      .find('.impact-subscore-explanation__method-link')
      .attributes('href')
    expect(href).toBe(resolveLocalizedRoutePath('impact-score', 'fr-FR'))
    expect(href).not.toContain('frigos')
  })
})
