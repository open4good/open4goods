import { describe, expect, it } from 'vitest'
import { createI18n } from 'vue-i18n'
import type {
  ImpactScoreCriterionConfigDto,
  ProductImpactScoreStatusDto,
} from '~~/shared/api-client'
import deAT from '~~/i18n/locales/de-AT.json'
import enUS from '~~/i18n/locales/en-US.json'
import frFR from '~~/i18n/locales/fr-FR.json'
import {
  formatCriterionValue,
  formatKnownCriteria,
  formatNotRated,
  formatScale,
  formatRatedThreshold,
  formatScaleBounds,
  haveDifferentCountedCriteria,
  isCodedCriterion,
  isImpactScoreV3,
  resolveCriterionPoints,
  resolveFrozenCriterion,
  resolvePossibleRange,
  withFrozenCriterion,
} from './_impact-score-v3'

// Invented values, with the real messages.
const i18nOf = (locale: string) => {
  const { t } = createI18n<object, string>({
    legacy: false,
    locale: locale as 'fr-FR',
    messages: { 'fr-FR': frFR, 'en-US': enUS, 'de-AT': deAT },
  }).global as unknown as { t: (key: string) => string }
  return {
    t,
    locale,
    n: (value: number, options?: Intl.NumberFormatOptions) =>
      new Intl.NumberFormat(locale, options).format(value),
  }
}
const fr = i18nOf('fr-FR')

const rated = (
  extra: Partial<ProductImpactScoreStatusDto> = {}
): ProductImpactScoreStatusDto => ({
  status: 'RATED',
  methodologyVersion: 3,
  currentMethodologyVersion: 3,
  realCriteriaCount: 8,
  totalCriteriaCount: 10,
  possibleMin: 11.2,
  possibleMax: 14.2,
  ...extra,
})
const bounds = (
  worstValue: number,
  bestValue: number
): ImpactScoreCriterionConfigDto => ({
  criterion: 'C',
  scaleType: 'bounds',
  worstValue,
  bestValue,
})

describe('possible score', () => {
  it('is rounded outwards', () => {
    expect(resolvePossibleRange(rated())).toEqual({ min: 11, max: 15 })
    expect(formatKnownCriteria(rated(), fr)).toBe(
      '8 critères connus sur 10 · note possible entre 11 et 15'
    )
  })

  it('never leaves the displayed score out', () => {
    for (let tenths = 0; tenths <= 200; tenths += 1) {
      const score = tenths / 10
      for (const gap of [0, 0.04, 0.5, 3.3]) {
        const range = resolvePossibleRange(
          rated({
            possibleMin: Math.max(0, score - gap),
            possibleMax: Math.min(20, score + gap),
          })
        )!
        expect(range.min).toBeLessThanOrEqual(score)
        expect(range.max).toBeGreaterThanOrEqual(score)
        expect(range.min).toBeGreaterThanOrEqual(0)
        expect(range.max).toBeLessThanOrEqual(20)
      }
    }
    // A sum of weights is not exact.
    expect(
      resolvePossibleRange(
        rated({ possibleMin: 10.9999999999, possibleMax: 14.0000000001 })
      )
    ).toEqual({ min: 11, max: 14 })
  })

  it('shows the count alone when all is known, without bounds, or before version 3', () => {
    expect(formatKnownCriteria(rated({ realCriteriaCount: 10 }), fr)).toBe(
      '10 critères connus sur 10'
    )
    expect(formatKnownCriteria(rated({ possibleMax: null }), fr)).toBe(
      '8 critères connus sur 10'
    )
    // Product of version 2 in a category of version 3.
    const v2 = rated({ methodologyVersion: 2 })
    expect(isImpactScoreV3(v2)).toBe(false)
    expect(formatKnownCriteria(v2, fr)).toBe('8 critères sur 10 renseignés')
  })
})

describe('scale', () => {
  it('describes the two bounds with the unit', () => {
    const years = { ...fr, unit: 'an(s)' }
    expect(formatScaleBounds(bounds(0, 5), years)).toBe(
      '0 an vaut 0/20, 5 ans ou plus valent 20/20.'
    )
    expect(formatScaleBounds(bounds(200, 60), { ...fr, unit: 'kWh' })).toBe(
      '200 kWh ou plus valent 0/20, 60 kWh ou moins valent 20/20.'
    )
    expect(formatScaleBounds(bounds(1, 0), { ...fr, unit: 'W' })).toBe(
      '1 W ou plus valent 0/20, 0 W vaut 20/20.'
    )
  })

  it('keeps the real values of bounds read on the category, never a rounded 0', () => {
    expect(formatScaleBounds(bounds(52.25, 38.5), { ...fr, unit: 'dB' })).toBe(
      '52,25 dB ou plus valent 0/20, 38,5 dB ou moins valent 20/20.'
    )
    expect(formatScaleBounds(bounds(0.0123, 0.0041), fr)).toBe(
      '0,012 ou plus valent 0/20, 0,0041 ou moins valent 20/20.'
    )
  })

  it('lists the grades, and says nothing without scale', () => {
    expect(
      formatScale(
        {
          criterion: 'C',
          scaleType: 'grades',
          grades: [
            { grade: 'A', value: 100, relativeValue: 5 },
            { grade: 'B', value: 80, relativeValue: 3.3 },
          ],
        },
        fr
      )
    ).toBe('A : 20/20 · B : 13,2/20')
    expect(formatScale(null, fr)).toBe('')
    expect(formatScale({ criterion: 'C', scaleType: 'bounds' }, fr)).toBe('')
  })

  it.each(['fr-FR', 'en-US', 'de-AT'])(
    'has no word of a former method in %s',
    locale => {
      const messages = { 'fr-FR': frFR, 'en-US': enUS, 'de-AT': deAT }[locale]!
      expect(JSON.stringify(messages.components.impactScore.v3)).not.toMatch(
        /sigma|normal|percentil|quantil|centile|observ|beobacht/i
      )
    }
  )
})

describe('criterion', () => {
  const config = {
    methodologyVersion: 3,
    scaleRevision: 'rev-1',
    criteria: [
      {
        criterion: 'PANEL',
        scaleType: 'grades' as const,
        grades: [
          { grade: 'LCD', value: 1, relativeValue: 4 },
          { grade: 'QLED', value: 1, relativeValue: 4 },
          { grade: 'OLED', value: 0, relativeValue: 1 },
        ],
      },
      { ...bounds(0, 5), criterion: 'WARRANTY' },
    ],
  }
  const panel = { criterion: 'PANEL', status: 'known' as const, value: 0 }
  const warranty = { criterion: 'WARRANTY', status: 'known' as const, value: 2 }
  const status = rated({
    scaleRevision: 'rev-1',
    criteria: [{ ...panel, valueLabel: 'OLED' }, warranty],
  })

  it('names the panel, never 0 or 1', () => {
    const oled = resolveFrozenCriterion(status, config, 'PANEL')
    expect(isCodedCriterion(oled)).toBe(true)
    expect(formatCriterionValue(oled, fr)).toBe('OLED')
    const unnamed = resolveFrozenCriterion(
      rated({ scaleRevision: 'rev-1', criteria: [{ ...panel, value: 1 }] }),
      config,
      'PANEL'
    )
    expect(formatCriterionValue(unnamed, fr)).toBe('LCD, QLED')
  })

  it('gives a number with its unit', () => {
    const frozen = resolveFrozenCriterion(status, config, 'warranty', 'an(s)')
    expect(isCodedCriterion(frozen)).toBe(false)
    expect(formatCriterionValue(frozen, fr)).toBe('2 ans')
  })

  it('describes the scale of the score only', () => {
    expect(
      resolveFrozenCriterion(status, { methodologyVersion: 2 }, 'WARRANTY')
        ?.config
    ).toBeNull()
    // Another scale, no detail, or a product of version 2: nothing to describe.
    for (const other of [
      { ...status, scaleRevision: 'rev-0' },
      { ...status, criteria: undefined },
      { ...status, methodologyVersion: 2 },
    ]) {
      expect(resolveFrozenCriterion(other, config, 'WARRANTY')).toMatchObject({
        config: null,
      })
    }
    expect(
      resolveFrozenCriterion(
        { methodologyVersion: 2, currentMethodologyVersion: 2 },
        { methodologyVersion: 2 },
        'WARRANTY'
      )
    ).toBeNull()
  })

  it('gives points that add up as written', () => {
    expect(
      resolveCriterionPoints({ criterion: 'C', points: 2.06, maxPoints: 3.44 })
    ).toEqual({ points: 2.06, max: 3.44, lost: 1.38 })
    expect(resolveCriterionPoints({ criterion: 'C' })).toBeNull()
  })
})

describe('formatRatedThreshold', () => {
  const t = (key: string, named: Record<string, unknown>) =>
    `${key.split('.').at(-1)} ${named.percent} ${named.count}`

  it('reads both limits from the configuration', () => {
    const config = { minRealWeightCoverage: 0.5, minRealCriteriaCount: 3 }
    expect(formatRatedThreshold(config, t)).toBe('threshold 50 3')
    // Never a sentence with a hole.
    expect(formatRatedThreshold({ minRealWeightCoverage: 0.5 }, t)).toBe('')
  })
})

describe('haveDifferentCountedCriteria', () => {
  const scored = (...counted: string[]) =>
    rated({
      criteria: ['A', 'B', 'C'].map(criterion => ({
        criterion,
        status: 'known',
        ...(counted.includes(criterion) && { maxPoints: 10 }),
      })),
    })

  it('compares the criteria, not only how many they are', () => {
    expect(haveDifferentCountedCriteria([scored('A'), scored('A')])).toBe(false)
    expect(haveDifferentCountedCriteria([scored('A'), scored('B')])).toBe(true)
  })

  it('compares the totals when a score has no detail', () => {
    expect(haveDifferentCountedCriteria([scored('A'), rated()])).toBe(false)
    expect(
      haveDifferentCountedCriteria([rated(), rated({ totalCriteriaCount: 9 })])
    ).toBe(true)
  })
})

describe('withFrozenCriterion', () => {
  const view = { id: 'C', label: 'C', relativeValue: null, value: null }
  const known = (extra = {}) => ({
    version: 3,
    criterion: {
      criterion: 'C',
      status: 'known' as const,
      value: 8.5,
      relativeValue: 4.25,
      ...extra,
    },
    config: bounds(0, 10),
    unit: null,
  })

  it('fills a value the product has no attribute for, and keeps the others', () => {
    expect(withFrozenCriterion(view, known(), fr)).toMatchObject({
      attributeValue: '8,5',
      on20: 17,
    })
    expect(
      withFrozenCriterion({ ...view, attributeValue: '8.5 dB' }, known(), fr)
        .attributeValue
    ).toBe('8.5 dB')
  })

  it('invents no value for an unknown criterion', () => {
    expect(
      withFrozenCriterion(view, known({ status: 'unknown' }), fr).attributeValue
    ).toBeUndefined()
  })
})

describe('not rated', () => {
  const low = {
    status: 'NOT_RATED' as const,
    notRatedReason: 'LOW_COVERAGE' as const,
    realCriteriaCount: 3,
    totalCriteriaCount: 10,
    currentMethodologyVersion: 3,
  }

  it('says how many criteria are known', () => {
    expect(formatNotRated({ ...low, methodologyVersion: 3 }, fr)).toBe(
      "3 critères connus sur 10, ce n'est pas assez pour comparer ce produit"
    )
    expect(formatNotRated({ ...low, methodologyVersion: 2 }, fr)).toMatch(
      /\(3 sur 10 critères renseignés\)/
    )
  })

  it('names the version being calculated', () => {
    const outdated = { ...low, notRatedReason: 'OUTDATED_METHOD' as const }
    expect(formatNotRated(outdated, fr)).toMatch(/méthode v3\.$/)
    expect(
      formatNotRated({ ...outdated, currentMethodologyVersion: 2 }, fr)
    ).toBe('Note en cours de recalcul avec la méthode v2.')
  })
})
