import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import { createI18n } from 'vue-i18n'

import deAT from '../../../i18n/locales/de-AT.json'
import enUS from '../../../i18n/locales/en-US.json'
import frFR from '../../../i18n/locales/fr-FR.json'
import MetriksExcludedVisits from './MetriksExcludedVisits.vue'

const text = (locale: string, visits: number | null) =>
  mount(MetriksExcludedVisits, {
    props: { visits },
    global: {
      plugins: [
        createI18n<object, string>({
          legacy: false,
          locale: locale as 'fr-FR',
          messages: { 'fr-FR': frFR, 'en-US': enUS, 'de-AT': deAT },
        }),
      ],
    },
  })
    .text()
    .replace(/\s+/g, ' ')

describe('MetriksExcludedVisits', () => {
  it.each([
    ['fr-FR', 938, 'Hors robots et hors autres hôtes : 938 visites écartées'],
    ['fr-FR', 0, 'Hors robots et hors autres hôtes : 0 visite écartée'],
    ['en-US', 2194, 'Robots and other hosts left out: 2,194 visits excluded'],
    ['en-US', 1, 'Robots and other hosts left out: 1 visit excluded'],
    [
      'de-AT',
      938,
      'Ohne Bots und ohne andere Hosts: 938 Besuche ausgeschlossen',
    ],
    ['de-AT', 1, 'Ohne Bots und ohne andere Hosts: 1 Besuch ausgeschlossen'],
  ])('reads in %s for %s visits', (locale, visits, expected) => {
    expect(text(locale, visits)).toBe(expected)
  })

  it.each(['fr-FR', 'en-US', 'de-AT'])(
    'shows no number in %s when the count is unavailable',
    locale => {
      expect(text(locale, null)).not.toBe('')
      expect(text(locale, null)).not.toMatch(/\d|metriks\./)
    }
  )
})
