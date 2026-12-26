import { describe, expect, it } from 'vitest'

import { nameInSentence } from './_name-in-sentence'

describe('nameInSentence', () => {
  it.each(['de-AT', 'de-DE', 'de'])('keeps the capital in %s', locale => {
    expect(nameInSentence('Kühlschränke', locale)).toBe('Kühlschränke')
  })

  it.each([
    ['fr-FR', 'Réfrigérateurs', 'réfrigérateurs'],
    ['fr-FR', 'Écrans PC', 'écrans pc'],
    ['en-US', 'Washing Machines', 'washing machines'],
  ])('lowercases as before in %s: %s', (locale, name, expected) => {
    expect(nameInSentence(name, locale)).toBe(expected)
  })

  it('still lowercases with an invalid language tag', () => {
    expect(nameInSentence('Téléviseurs', 'not_a_locale')).toBe('téléviseurs')
  })
})
