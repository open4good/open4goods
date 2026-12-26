import { describe, expect, it } from 'vitest'
import type { VerticalConfigDto } from '~~/shared/api-client'
import { pickMethodologyVerticalFields } from './_impact-score-verticals'

describe('pickMethodologyVerticalFields', () => {
  it('keeps what the page reads and drops the rest, absent fields included', () => {
    const vertical = {
      id: 'tv',
      enabled: true,
      order: 1,
      verticalHomeTitle: 'Téléviseurs',
      verticalHomeUrl: 'televiseurs',
      verticalHomeDescription: 'Une longue description',
      imageMedium: '/tv-medium.webp',
      aggregatedScores: [{ key: 'ENERGY' }],
    } as unknown as VerticalConfigDto

    expect(pickMethodologyVerticalFields(vertical)).toEqual({
      id: 'tv',
      enabled: true,
      order: 1,
      verticalHomeTitle: 'Téléviseurs',
      verticalHomeUrl: 'televiseurs',
      imageMedium: '/tv-medium.webp',
    })
  })
})
