import { mount } from '@vue/test-utils'
import { createI18n } from 'vue-i18n'
import { describe, expect, it } from 'vitest'

import CategoryReservedPlacesNote from './CategoryReservedPlacesNote.vue'
import deAT from '~~/i18n/locales/de-AT.json'
import enUS from '~~/i18n/locales/en-US.json'
import frFR from '~~/i18n/locales/fr-FR.json'

describe('CategoryReservedPlacesNote', () => {
  // GOU-5766: English and German had never been read. The app is typed for fr-FR only: each locale is compiled under
  // that key, which goes through the same message parser.
  it.each([
    ['fr-FR', frFR, /^Les 10 premières places .* au moins 80 % du poids total/],
    ['en-US', enUS, /^The first 10 places .* at least 80% of the total weight/],
    [
      'de-AT',
      deAT,
      /^Die ersten 10 Plätze .* mindestens 80 % des Gesamtgewichts/,
    ],
  ])('reads the reserved places in %s', (_locale, messages, expected) => {
    const i18n = createI18n<object, string>({
      legacy: false,
      locale: 'fr-FR',
      messages: { 'fr-FR': messages },
    })
    const wrapper = mount(CategoryReservedPlacesNote, {
      props: { places: 10, percent: 80 },
      global: { plugins: [i18n] },
    })

    expect(wrapper.attributes('role')).toBe('note')
    expect(wrapper.attributes('data-testid')).toBe(
      'results-note-reserved-places'
    )
    expect(wrapper.text()).toMatch(expected)
    expect(wrapper.text()).not.toMatch(/[{}]/)
  })
})
