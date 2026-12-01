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
        createI18n({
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
          createI18n({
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
