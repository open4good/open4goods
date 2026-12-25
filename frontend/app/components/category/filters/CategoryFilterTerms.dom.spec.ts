import { describe, expect, it } from 'vitest'
import { createI18n } from 'vue-i18n'
import { mount } from '@vue/test-utils'
import type { FieldMetadataDto } from '~~/shared/api-client'

import CategoryFilterTerms from './CategoryFilterTerms.vue'

// The app ships fr-FR only: each case feeds its own labels to that locale.
const conditionLabels = {
  fr: { new: 'Neuf', used: 'Occasion' },
  en: { new: 'New', used: 'Used' },
}

const mountTerms = (labels: keyof typeof conditionLabels) =>
  mount(CategoryFilterTerms, {
    props: {
      field: {
        mapping: 'price.conditions',
        title: 'État des offres',
      } as FieldMetadataDto,
      aggregation: {
        buckets: [
          { key: 'NEW', count: 981 },
          { key: 'OCCASION', count: 673 },
        ],
      } as never,
    },
    global: {
      plugins: [
        createI18n<object, string>({
          legacy: false,
          locale: 'fr-FR',
          messages: {
            'fr-FR': {
              category: {
                filters: { condition: conditionLabels[labels] },
              },
            },
          },
        }),
      ],
      stubs: {
        VCheckbox: {
          props: ['label'],
          template: '<div class="cb">{{ label }}<slot name="append" /></div>',
        },
        VTextField: true,
      },
    },
  })

describe('CategoryFilterTerms condition labels', () => {
  it('shows Neuf / Occasion in French with counts', () => {
    const text = mountTerms('fr').text()
    expect(text).toContain('Neuf')
    expect(text).toContain('Occasion')
    expect(text).toContain('981')
    expect(text).not.toContain('NEW')
  })

  it('shows the New / Used labels of the messages', () => {
    const text = mountTerms('en').text()
    expect(text).toContain('New')
    expect(text).toContain('Used')
    expect(text).not.toContain('OCCASION')
  })
})

describe('CategoryFilterTerms boolean labels', () => {
  const booleanTrueLabels = { fr: 'Oui', en: 'Yes' }

  const mountBool = (labels: keyof typeof booleanTrueLabels) =>
    mount(CategoryFilterTerms, {
      props: {
        field: {
          mapping: 'attributes.indexed.LOW_NOISE.value',
          title: 'Silencieux',
        } as FieldMetadataDto,
        aggregation: { buckets: [{ key: 'TRUE', count: 42 }] } as never,
      },
      global: {
        plugins: [
          createI18n<object, string>({
            legacy: false,
            locale: 'fr-FR',
            messages: {
              'fr-FR': {
                category: {
                  filters: { booleanTrue: booleanTrueLabels[labels] },
                },
              },
            },
          }),
        ],
        stubs: {
          VCheckbox: {
            props: ['label'],
            template: '<div class="cb">{{ label }}<slot name="append" /></div>',
          },
          VTextField: true,
        },
      },
    })

  it('shows Oui for TRUE with its count', () => {
    const text = mountBool('fr').text()
    expect(text).toContain('Oui')
    expect(text).toContain('42')
    expect(text).not.toContain('TRUE')
  })

  it('shows the TRUE label of the messages', () => {
    expect(mountBool('en').text()).toContain('Yes')
  })
})

describe('CategoryFilterTerms value code labels', () => {
  // ADR 0025 section 10: front-api labels the codes of the catalogue in the page language
  const mountCodes = () =>
    mount(CategoryFilterTerms, {
      props: {
        field: {
          mapping: 'attributes.indexed.INSTALLATION_TYPE.value',
          title: 'Installation',
        } as FieldMetadataDto,
        aggregation: {
          buckets: [
            { key: 'FREE_STANDING', count: 4, label: 'Pose libre' },
            { key: 'BUILT_IN', count: 2 },
          ],
        } as never,
      },
      global: {
        plugins: [
          createI18n<object, string>({
            legacy: false,
            locale: 'fr-FR',
            messages: { 'fr-FR': {} },
          }),
        ],
        stubs: {
          VCheckbox: {
            props: ['label'],
            template: '<div class="cb">{{ label }}<slot name="append" /></div>',
          },
          VTextField: true,
        },
      },
    })

  it('shows the label of a code, and a code without label as before', () => {
    const text = mountCodes().text()
    expect(text).toContain('Pose libre')
    expect(text).not.toContain('FREE_STANDING')
    expect(text).toContain('BUILT_IN')
  })
})

describe('CategoryFilterTerms with several brand terms', () => {
  // The brand page link selects every raw BRAND value of a brand (GOU-3501).
  const mountBrands = (
    terms: string[],
    buckets: { key: string; count: number }[]
  ) =>
    mount(CategoryFilterTerms, {
      props: {
        field: {
          mapping: 'attributes.referentielAttributes.BRAND',
          title: 'Marque',
        } as FieldMetadataDto,
        aggregation: { buckets } as never,
        modelValue: {
          field: 'attributes.referentielAttributes.BRAND',
          operator: 'term',
          terms,
        } as never,
      },
      global: {
        plugins: [
          createI18n<object, string>({
            legacy: false,
            locale: 'fr-FR',
            messages: { 'fr-FR': {} },
          }),
        ],
        stubs: {
          VCheckbox: {
            props: ['label', 'modelValue'],
            emits: ['update:modelValue'],
            template:
              '<label class="cb" :data-checked="String(modelValue)" @click="$emit(\'update:modelValue\', !modelValue)">{{ label }}</label>',
          },
          VTextField: true,
        },
      },
    })

  const checked = (wrapper: ReturnType<typeof mountBrands>) =>
    wrapper
      .findAll('.cb')
      .filter(option => option.attributes('data-checked') === 'true')
      .map(option => option.text())

  it('checks every selected value, a synonym included', () => {
    const wrapper = mountBrands(
      ['HOTPOINT/ARISTON', 'Hotpoint'],
      [
        { key: 'BOSCH', count: 12 },
        { key: 'HOTPOINT/ARISTON', count: 2 },
        { key: 'Hotpoint', count: 1 },
      ]
    )

    expect(checked(wrapper)).toEqual(['HOTPOINT/ARISTON', 'Hotpoint'])
  })

  it('checks the option merging case variants, and unchecking it clears them all', async () => {
    const wrapper = mountBrands(
      ['MIELE', 'Miele'],
      [
        { key: 'MIELE', count: 2 },
        { key: 'Miele', count: 3 },
      ]
    )

    expect(wrapper.findAll('.cb')).toHaveLength(1)
    expect(checked(wrapper)).toHaveLength(1)

    await wrapper.get('.cb').trigger('click')

    expect(wrapper.emitted('update:modelValue')?.at(-1)).toEqual([null])
  })
})
