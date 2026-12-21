import { readdirSync, readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'
import {
  barometerEditionYear,
  formatBrandPartShare,
  resolveBrandCriterion,
  resolveBrandCriterionScore,
  resolveBrandPartGap,
  resolveImpactCriterionLabel,
} from './_impact-score-brand-part'
import type {
  BrandServiceBarometerDto,
  ProductImpactScoreStatusDto,
} from '~~/shared/api-client'

describe('resolveBrandCriterion', () => {
  const status: ProductImpactScoreStatusDto = {
    status: 'RATED',
    brandCriteria: [{ criterion: 'BRAND_RELIABILITY', status: 'VALUED' }],
  }

  it('finds the brand criterion of a score id, whatever its case', () => {
    expect(resolveBrandCriterion(status, ' brand_reliability ')).toEqual({
      criterion: 'BRAND_RELIABILITY',
      status: 'VALUED',
    })
    expect(resolveBrandCriterion(status, 'REPAIRABILITY_INDEX')).toBeNull()
  })

  it('returns null while no brand criterion is active (field absent)', () => {
    expect(
      resolveBrandCriterion({ status: 'RATED' }, 'BRAND_RELIABILITY')
    ).toBeNull()
    expect(resolveBrandCriterion(null, 'BRAND_RELIABILITY')).toBeNull()
  })
})

// GOU-4675: the row of the details table and the brand card show the same score.
describe('resolveBrandCriterionScore', () => {
  const valued = {
    criterion: 'BRAND_RELIABILITY',
    status: 'VALUED',
    value: 146,
    valueOn20: 14.6,
  } as const

  it('reads the value on 20 of the brand criterion, not the rounded on20', () => {
    expect(
      resolveBrandCriterionScore({ on20: 15, brandCriterion: valued })
    ).toEqual({ criterion: valued, on20: 14.6 })
  })

  it('falls back on on20 for a brand criterion without value', () => {
    const noValue = {
      criterion: 'BRAND_RELIABILITY',
      status: 'NO_VALUE',
      valueOn20: null,
    } as const
    expect(
      resolveBrandCriterionScore({ on20: 15, brandCriterion: noValue })
    ).toEqual({ criterion: noValue, on20: 15 })
    expect(
      resolveBrandCriterionScore({ on20: null, brandCriterion: noValue })
    ).toEqual({ criterion: noValue, on20: null })
  })

  it('keeps on20 without brand criterion (product criterion, V1 matrix)', () => {
    expect(resolveBrandCriterionScore({ on20: 11 })).toEqual({
      criterion: null,
      on20: 11,
    })
    expect(
      resolveBrandCriterionScore({ on20: 15, brandCriterion: null })
    ).toEqual({ criterion: null, on20: 15 })
    expect(resolveBrandCriterionScore({ on20: Number.NaN })).toEqual({
      criterion: null,
      on20: null,
    })
    expect(resolveBrandCriterionScore({})).toEqual({
      criterion: null,
      on20: null,
    })
  })
})

describe('barometerEditionYear', () => {
  it('reads the year from the edition, else from the publication date', () => {
    expect(barometerEditionYear('2026', '2025-10-08')).toBe('2026')
    expect(barometerEditionYear('9', '2026-10-08')).toBe('2026')
    expect(barometerEditionYear('9', null)).toBe('9')
  })
})

describe('formatBrandPartShare', () => {
  it('formats a share as a French percentage, null when missing', () => {
    expect(formatBrandPartShare(0.05, 'fr-FR')?.replace(/\s/g, ' ')).toBe('5 %')
    expect(formatBrandPartShare(0.0483, 'fr-FR')?.replace(/\s/g, ' ')).toBe(
      '4,8 %'
    )
    expect(formatBrandPartShare(null, 'fr-FR')).toBeNull()
  })
})

// Every locale of the app, so that a new locale without the label fails. A
// locale has an entry file (<code>.ts) once the app can load it; a catalogue
// still being translated batch by batch (de-AT.json alone) is not checked yet.
const LOCALES_DIR = resolve(__dirname, '../../i18n/locales')
const LOCALE_FILES = readdirSync(LOCALES_DIR)
const LOCALES = LOCALE_FILES.filter(
  file =>
    file.endsWith('.json') &&
    LOCALE_FILES.includes(file.replace(/\.json$/, '.ts'))
).map(file => ({
  locale: file.replace(/\.json$/, ''),
  messages: JSON.parse(
    readFileSync(resolve(LOCALES_DIR, file), 'utf8')
  ) as Record<string, unknown>,
}))

// t/te over the raw messages of a locale: the labels have no placeholder.
const translatorOf = (messages: Record<string, unknown>) => {
  const lookup = (key: string): string | null => {
    const value = key
      .split('.')
      .reduce<unknown>(
        (node, part) =>
          node && typeof node === 'object'
            ? (node as Record<string, unknown>)[part]
            : undefined,
        messages
      )
    return typeof value === 'string' ? value : null
  }
  return {
    t: (key: string) => lookup(key) ?? key,
    te: (key: string) => lookup(key) != null,
  }
}

// GOU-4469: the details of the ImpactScore showed "BRAND_RELIABILITY". A brand
// criterion has no attribute config: the matrix lists it under its key and
// front-api names its score after it.
describe('resolveImpactCriterionLabel', () => {
  it('lists the locales of the app', () => {
    expect(LOCALES.map(entry => entry.locale)).toEqual(
      expect.arrayContaining(['fr-FR', 'en-US'])
    )
  })

  it.each(LOCALES)(
    'labels the brand criterion in $locale from its id, never with its key',
    ({ messages }) => {
      const { t, te } = translatorOf(messages)

      // Row "not filled" of a product without brand value: no label at all.
      const notFilled = resolveImpactCriterionLabel(
        'BRAND_RELIABILITY',
        undefined,
        t,
        te
      )
      // Valued product: front-api sends the key as the score name.
      const valued = resolveImpactCriterionLabel(
        'brand_reliability',
        'BRAND_RELIABILITY',
        t,
        te
      )

      for (const label of [notFilled, valued]) {
        expect(label.trim()).not.toBe('')
        expect(label).not.toContain('BRAND_RELIABILITY')
      }
      expect(valued).toBe(notFilled)
    }
  )

  it.each(LOCALES)(
    'keeps the label of any other criterion in $locale, else its id',
    ({ messages }) => {
      const { t, te } = translatorOf(messages)

      for (const id of [
        'REPAIRABILITY_INDEX',
        'POWER_CONSUMPTION',
        'CLASSE_ENERGY',
        'DATA_QUALITY',
        'ECOSCORE',
      ]) {
        expect(resolveImpactCriterionLabel(id, ' Served label ', t, te)).toBe(
          'Served label'
        )
        expect(resolveImpactCriterionLabel(id, null, t, te)).toBe(id)
      }
    }
  )

  it('reads "Fiabilité de la marque" in French', () => {
    const fr = LOCALES.find(entry => entry.locale === 'fr-FR')!
    const { t, te } = translatorOf(fr.messages)

    expect(
      resolveImpactCriterionLabel(' brand_reliability ', null, t, te)
    ).toBe('Fiabilité de la marque')
  })
})

// GOU-4469: rule of the api batch (BrandReliabilityResolver), as the brand page
// reads it from BrandDto.
describe('resolveBrandPartGap', () => {
  const note = (
    overrides: Partial<BrandServiceBarometerDto>
  ): BrandServiceBarometerDto => ({
    edition: '2026',
    family: 'televiseur',
    verticalIds: ['tv'],
    reliability: 155,
    url: 'https://www.darty.com/barometre-sav/televiseur',
    ...overrides,
  })
  const brand = (
    serviceBarometer: BrandServiceBarometerDto[],
    publisherBrand = false
  ) => ({ publisherBrand, serviceBarometer })

  it('has no gap for a reliability note of the edition covering the vertical', () => {
    expect(resolveBrandPartGap(brand([note({})]), 'tv', '2026')).toBeNull()
    // Edition compared without case nor surrounding spaces.
    expect(
      resolveBrandPartGap(
        brand([note({ edition: ' Ed-2026 ' })]),
        'tv',
        'ED-2026'
      )
    ).toBeNull()
  })

  it('excludes a brand of the distributor that publishes the barometer', () => {
    expect(resolveBrandPartGap(brand([note({})], true), 'tv', '2026')).toBe(
      'excluded'
    )
    expect(resolveBrandPartGap(brand([], true), 'tv', '2026')).toBe('excluded')
  })

  it('finds the brand absent without a usable note', () => {
    expect(resolveBrandPartGap(brand([]), 'tv', '2026')).toBe('absent')
    // Another edition only.
    expect(
      resolveBrandPartGap(brand([note({ edition: '2025' })]), 'tv', '2026')
    ).toBe('absent')
    // A family of another vertical only.
    expect(
      resolveBrandPartGap(
        brand([note({ verticalIds: ['washing-machine'] })]),
        'tv',
        '2026'
      )
    ).toBe('absent')
    // Reliability not published.
    expect(
      resolveBrandPartGap(brand([note({ reliability: null })]), 'tv', '2026')
    ).toBe('absent')
    // Vertical unknown.
    expect(resolveBrandPartGap(brand([note({})]), undefined, '2026')).toBe(
      'absent'
    )
  })
})
