import { describe, expect, it } from 'vitest'

import { formatLocalizedDay } from './localized-day'

const NUMERIC = { day: 'numeric', month: 'long', year: 'numeric' } as const
const SHORT = { day: '2-digit', month: 'short', year: 'numeric' } as const

describe('formatLocalizedDay', () => {
  it.each([
    ['fr-FR', NUMERIC, '1er octobre 2026'],
    ['fr-FR', SHORT, '01 oct. 2026'],
    ['de-AT', NUMERIC, '1. Oktober 2026'],
    ['de-AT', SHORT, '01. Okt. 2026'],
    ['en-US', NUMERIC, 'October 1, 2026'],
  ])('writes a day in %s with %o', (locale, options, expected) => {
    expect(
      formatLocalizedDay(new Date('2026-10-01T10:00:00Z'), locale, options)
    ).toBe(expected)
  })

  it('gives the day in Paris, whatever the zone of the runtime', () => {
    // 23:30 UTC on 30 September is already 1 October in Paris.
    expect(
      formatLocalizedDay(Date.UTC(2026, 8, 30, 23, 30), 'fr-FR', NUMERIC)
    ).toBe('1er octobre 2026')
  })
})
