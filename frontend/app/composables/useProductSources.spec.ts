import { describe, expect, it } from 'vitest'

import {
  attributedProductSources,
  declaresAttribution,
  formatSourceDate,
  indexProductSources,
} from './useProductSources'

describe('useProductSources', () => {
  it('credits only the sources declaring a licence or an attribution', () => {
    const sources = [
      { name: 'fr-indice-durabilite', license: 'Licence Ouverte 2.0' },
      { name: 'rakuten.com', portalUrl: 'https://www.rakuten.com/' },
      { name: 'open-prices', license: ' ', attribution: 'Contributors' },
      { name: 'icecat.biz', license: '  ', attribution: '' },
      { name: ' ', license: 'Licence Ouverte 2.0' },
    ]

    expect(
      attributedProductSources(sources).map(source => source.name)
    ).toEqual(['fr-indice-durabilite', 'open-prices'])
    expect(attributedProductSources(null)).toEqual([])
    expect(declaresAttribution(undefined)).toBe(false)
  })

  it('indexes the sources by normalised name', () => {
    const index = indexProductSources([
      { name: ' Data-Gouv ', license: 'Licence Ouverte 2.0' },
      { name: 'data-gouv', license: 'ignored duplicate' },
      { name: '' },
    ])

    expect(index.size).toBe(1)
    expect(index.get('data-gouv')?.license).toBe('Licence Ouverte 2.0')
  })

  it('formats the date of a source record in UTC, nothing when missing', () => {
    const lateEvening = Date.UTC(2025, 10, 30, 23, 30)
    expect(formatSourceDate(lateEvening, 'fr-FR')).toBe('30 novembre 2025')
    expect(formatSourceDate(lateEvening, 'en-US')).toBe('November 30, 2025')
    expect(formatSourceDate(null, 'fr-FR')).toBeNull()
    expect(formatSourceDate(undefined, 'fr-FR')).toBeNull()
    expect(formatSourceDate(Number.NaN, 'fr-FR')).toBeNull()
  })
})
