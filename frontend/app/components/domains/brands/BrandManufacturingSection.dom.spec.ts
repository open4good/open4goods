import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import { createI18n } from 'vue-i18n'

import BrandManufacturingSection from './BrandManufacturingSection.vue'
import deAT from '~~/i18n/locales/de-AT.json'
import frFR from '~~/i18n/locales/fr-FR.json'
import type { BrandManufacturingSiteDto } from '~~/shared/api-client'

const TITLE = 'Rapport semestriel 2026, p. 17 et 20 : SEH (Hongrie)'
const sites = [
  {
    country: 'HU',
    confidence: 'group_factory',
    sources: [
      {
        label: TITLE,
        url: 'https://images.samsung.com/report.pdf',
        license: 'Données publiées par la société',
      },
      {
        label: TITLE,
        url: 'https://www.wikidata.org/wiki/Q1',
        license: 'CC0-1.0',
      },
    ],
  },
] as unknown as BrandManufacturingSiteDto[]

const textsIn = (locale: 'fr-FR' | 'de-AT' | 'fr-BE') => {
  const wrapper = mount(BrandManufacturingSection, {
    props: { sites, verticalId: 'tv' },
    global: {
      plugins: [
        createI18n<object, string>({
          legacy: false,
          locale,
          messages: { 'de-AT': deAT, 'fr-FR': frFR, 'fr-BE': frFR },
        }),
      ],
    },
  })
  const texts = (name: string) =>
    wrapper
      .findAll(`[data-test="brand-manufacturing-${name}"]`)
      .map(item => item.text())

  return { titles: texts('source-link'), licenses: texts('license') }
}

describe('BrandManufacturingSection sources per edition (GOU-5360)', () => {
  it('shows the domain and a German licence text in de-AT', () => {
    expect(textsIn('de-AT')).toEqual({
      titles: ['images.samsung.com', 'www.wikidata.org'],
      licenses: ['Vom Unternehmen veröffentlichte Daten', 'CC0-1.0'],
    })
  })

  it.each(['fr-FR', 'fr-BE'] as const)(
    'keeps the referential texts in %s',
    locale => {
      expect(textsIn(locale)).toEqual({
        titles: [TITLE, TITLE],
        licenses: ['Données publiées par la société', 'CC0-1.0'],
      })
    }
  )
})
