import { describe, it, expect } from 'vitest'
import { computeWhyHighlights, resolveWhyVariant } from './_impact-score-why'
import type { ScoreView } from '~/components/product/impact/impact-types'

const criterion = (
  id: string,
  relativeValue: number | null,
  extra: Partial<ScoreView> = {}
): ScoreView => ({
  id,
  label: id.toLowerCase(),
  relativeValue,
  coefficient: 1,
  ...extra,
})

describe('computeWhyHighlights', () => {
  const scores: ScoreView[] = [
    criterion('ECOSCORE', 4),
    criterion('A', 5, { attributeValue: '41', attributeSuffix: 'W' }),
    criterion('B', 4),
    criterion('C', 3),
    criterion('D', 0.5),
    criterion('E', 1.5),
    criterion('F', 2),
    criterion('MISSING', null, { notFilled: true }),
  ]

  it('cites the two criteria furthest above and below the average', () => {
    const { strengths, weaknesses } = computeWhyHighlights(scores, 'fr-FR')
    expect(strengths.map(s => s.id)).toEqual(['A', 'B'])
    expect(weaknesses.map(s => s.id)).toEqual(['D', 'E'])
    expect(strengths[0]?.value).toBe('41 W')
  })

  it('agrees the unit with the value and with the average (GOU-5220)', () => {
    const { strengths } = computeWhyHighlights(
      [
        criterion('WARRANTY', 5, {
          attributeValue: '1',
          attributeSuffix: 'an(s)',
          absolute: { avg: 1.96 },
        }),
      ],
      'fr-FR'
    )
    expect(strengths[0]).toMatchObject({
      value: '1 an',
      categoryAverage: '2 ans',
    })
  })

  it('lists unfilled criteria as missing, never as weaknesses', () => {
    const { weaknesses, missing } = computeWhyHighlights(scores, 'fr-FR')
    expect(missing).toEqual(['missing'])
    expect(weaknesses.map(s => s.id)).not.toContain('MISSING')
  })

  it('never lists a brand criterion without value as missing product data', () => {
    const { missing } = computeWhyHighlights(
      [
        ...scores,
        criterion('BRAND_RELIABILITY', null, {
          notFilled: true,
          brandCriterion: {
            criterion: 'BRAND_RELIABILITY',
            status: 'NO_VALUE',
          },
        }),
      ],
      'fr-FR'
    )
    expect(missing).toEqual(['missing'])
  })

  it('ignores the global score and criteria with no relative value', () => {
    const { strengths, weaknesses } = computeWhyHighlights(
      [criterion('ECOSCORE', 5), criterion('X', null)],
      'fr-FR'
    )
    expect(strengths).toEqual([])
    expect(weaknesses).toEqual([])
  })

  it('breaks ties by weight then id, deterministically', () => {
    const tied = [
      criterion('B', 4, { coefficient: 1 }),
      criterion('A', 4, { coefficient: 1 }),
      criterion('C', 4, { coefficient: 3 }),
    ]
    expect(
      computeWhyHighlights(tied, 'fr-FR').strengths.map(s => s.id)
    ).toEqual(['C', 'A'])
  })

  it('does not cite a criterion exactly on the average', () => {
    const { strengths, weaknesses } = computeWhyHighlights(
      [criterion('A', 2.5)],
      'fr-FR'
    )
    expect(strengths).toEqual([])
    expect(weaknesses).toEqual([])
  })

  it('exposes the category average only when available', () => {
    const { strengths } = computeWhyHighlights(
      [
        criterion('A', 5, {
          attributeValue: '41',
          attributeSuffix: 'W',
          absolute: { avg: 78.04 },
        }),
        criterion('B', 4),
      ],
      'fr-FR'
    )
    expect(strengths[0]?.categoryAverage).toBe('78 W')
    expect(strengths[1]?.categoryAverage).toBeNull()
  })
})

describe('computeWhyHighlights value', () => {
  it.each([
    ['31.8', 'fr-FR', '31,8 kWh'],
    ['31.8', 'en-US', '31.8 kWh'],
  ])('formats %s in %s as %s', (attributeValue, locale, expected) => {
    const { strengths } = computeWhyHighlights(
      [criterion('A', 5, { attributeValue, attributeSuffix: 'kWh' })],
      locale
    )
    expect(strengths[0]?.value).toBe(expected)
  })
})

describe('resolveWhyVariant', () => {
  it('maps position levels and Non noté to variants', () => {
    expect(resolveWhyVariant({ status: 'RATED', level: 'excellent' })).toBe(
      'top'
    )
    expect(resolveWhyVariant({ status: 'RATED', level: 'good' })).toBe('middle')
    expect(resolveWhyVariant({ status: 'RATED', level: 'fair' })).toBe('middle')
    expect(resolveWhyVariant({ status: 'RATED', level: 'poor' })).toBe('bottom')
    expect(resolveWhyVariant({ status: 'NOT_RATED' })).toBe('notRated')
  })
})

describe('computeWhyHighlights category average', () => {
  const pick = (extra: Partial<ScoreView>) =>
    computeWhyHighlights([criterion('A', 5, extra)], 'fr-FR').strengths[0]

  it('drops the average when the value is a class, not a number', () => {
    const item = pick({
      attributeValue: 'A',
      absolute: { avg: 85.1 } as ScoreView['absolute'],
    })
    expect(item?.value).toBe('A')
    expect(item?.categoryAverage).toBeNull()
  })

  it('formats a numeric average with the French separator and the unit', () => {
    const item = pick({
      attributeValue: '41',
      attributeSuffix: 'W',
      absolute: { avg: 1234.56 } as ScoreView['absolute'],
    })
    expect(item?.categoryAverage?.replace(/\s/g, ' ')).toBe('1 234,6 W')
  })
})
