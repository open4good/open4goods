import { createI18n } from 'vue-i18n'
import { describe, expect, it } from 'vitest'

import enUS from './en-US.json'
import frFR from './fr-FR.json'

// vue-i18n reads a bare "|" as its plural separator and would keep only the
// first form ("Nudger"): the separator must be written as a literal.
describe('home SEO title', () => {
  // The app is typed for fr-FR only: the en-US fixture is compiled under that
  // locale key, which goes through the same message parser.
  it.each([
    ['fr-FR', frFR, "Nudger | Comparateur de prix et d'Impact Score"],
    ['en-US', enUS, 'Nudger | Price and Impact Score comparator'],
  ])('keeps the whole title in %s', (_locale, messages, expected) => {
    const i18n = createI18n<object, string>({
      legacy: false,
      locale: 'fr-FR',
      messages: { 'fr-FR': messages },
    })

    expect(String(i18n.global.t('home.seo.title'))).toBe(expected)
  })
})
