import { describe, expect, it } from 'vitest'
import {
  barometerEditionYear,
  formatBrandPartShare,
  resolveBrandCriterion,
} from './_impact-score-brand-part'
import type { ProductImpactScoreStatusDto } from '~~/shared/api-client'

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
