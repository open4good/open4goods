import { describe, expect, it } from 'vitest'
import type { ProductDto } from '~~/shared/api-client'
import {
  resolveImpactScoreNote,
  resolveNoteCategory,
  toVerticalPluralName,
} from './_impact-score-note'

const product = (scores: ProductDto['scores']): ProductDto =>
  ({ base: { vertical: 'tv' }, scores }) as ProductDto

describe('_impact-score-note', () => {
  it('reads the position level of a V1 vertical (GOU-3883)', () => {
    const note = resolveImpactScoreNote(
      product({
        scores: { ECOSCORE: { value: 14.2 } },
        impactScore: {
          status: 'RATED',
          currentMethodologyVersion: 1,
          level: 'excellent',
          betterThanPercent: 99,
          ratedCount: 2121,
        },
      } as ProductDto['scores'])
    )

    expect(note).toEqual({
      score: 14.2,
      level: 'excellent',
      betterThanPercent: 99,
    })
  })

  it('hides the score of a V2 not rated product', () => {
    const note = resolveImpactScoreNote(
      product({
        scores: { ECOSCORE: { value: 12 } },
        impactScore: {
          status: 'NOT_RATED',
          currentMethodologyVersion: 2,
          level: 'good',
        },
      } as ProductDto['scores'])
    )

    expect(note).toEqual({ score: null, level: null, betterThanPercent: null })
  })

  it('ignores an unknown level and resolves the vertical name by id', () => {
    const rated = product({
      scores: { ECOSCORE: { value: 9 } },
      impactScore: { status: 'RATED', level: 'top' },
    } as ProductDto['scores'])

    expect(resolveImpactScoreNote(rated).level).toBeNull()
    expect(resolveNoteCategory(rated, { tv: 'téléviseurs' })).toBe(
      'téléviseurs'
    )
    expect(resolveNoteCategory(rated, undefined)).toBe('')
    expect(toVerticalPluralName(' Lave-linge ', 'fr-FR')).toBe('lave-linge')
  })
})
