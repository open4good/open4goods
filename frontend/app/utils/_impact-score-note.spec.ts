import { describe, expect, it } from 'vitest'
import type { ProductDto } from '~~/shared/api-client'
import { resolveImpactScoreNote } from './_impact-score-note'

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
      verticalId: 'tv',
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

    expect(note).toEqual({
      score: null,
      level: null,
      betterThanPercent: null,
      verticalId: 'tv',
    })
  })

  it('ignores an unknown level', () => {
    const rated = product({
      scores: { ECOSCORE: { value: 9 } },
      impactScore: { status: 'RATED', level: 'top' },
    } as ProductDto['scores'])

    expect(resolveImpactScoreNote(rated).level).toBeNull()
  })

  it('drops the level words for a product of version 3 only (GOU-5826)', () => {
    const noteOf = (methodologyVersion: number) =>
      resolveImpactScoreNote(
        product({
          scores: { ECOSCORE: { value: 12 } },
          impactScore: {
            status: 'RATED',
            methodologyVersion,
            currentMethodologyVersion: 3,
          },
        } as ProductDto['scores'])
      )
    expect(noteOf(3).rankOnly).toBe(true)
    expect(noteOf(2)).not.toHaveProperty('rankOnly')
  })
})
