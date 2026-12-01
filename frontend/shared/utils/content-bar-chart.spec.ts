import { describe, expect, it } from 'vitest'

import { formatBarChartDate, toBarChartRows } from './content-bar-chart'

describe('toBarChartRows', () => {
  it('scales the bars on the largest value, in the written order', () => {
    expect(
      toBarChartRows([
        { label: '60 à 70 L', value: 16 },
        { label: '70 à 80 L', value: 64 },
        { label: 'Vide', value: 0 },
      ])
    ).toEqual([
      { label: '60 à 70 L', value: 16, percent: 25 },
      { label: '70 à 80 L', value: 64, percent: 100 },
      { label: 'Vide', value: 0, percent: 0 },
    ])
  })

  it('reads the JSON string of the :data prop and numeric strings', () => {
    expect(toBarChartRows('[{"label":"A","value":"112.5"}]')).toEqual([
      { label: 'A', value: 112.5, percent: 100 },
    ])
  })

  it('drops entries without a label or a usable value instead of drawing zero', () => {
    expect(
      toBarChartRows([
        { label: 'Sans valeur' },
        { label: 'Vide', value: '' },
        { label: 'Négatif', value: -3 },
        { label: '', value: 4 },
        'texte',
        { label: 'Gardé', value: 4 },
      ])
    ).toEqual([{ label: 'Gardé', value: 4, percent: 100 }])
  })

  it('returns no row for invalid data', () => {
    expect(toBarChartRows(undefined)).toEqual([])
    expect(toBarChartRows('{not json')).toEqual([])
    expect(toBarChartRows({ label: 'A', value: 1 })).toEqual([])
  })
})

describe('formatBarChartDate', () => {
  it('formats an ISO day without a time zone shift', () => {
    expect(formatBarChartDate('2026-11-30', 'fr-FR')).toBe('30/11/2026')
  })

  it('keeps any other text as written', () => {
    expect(formatBarChartDate(' novembre 2026 ', 'fr-FR')).toBe('novembre 2026')
  })
})
