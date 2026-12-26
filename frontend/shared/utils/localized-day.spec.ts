import { describe, expect, it } from 'vitest'

import { formatLocalizedDay, startOfParisDay } from './localized-day'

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

describe('startOfParisDay', () => {
  it.each([
    ['winter, server in Paris', '2025-01-07T23:00:00Z', '2025-01-07T23:00:00Z'],
    ['winter, server in UTC', '2025-01-08T00:00:00Z', '2025-01-07T23:00:00Z'],
    ['summer, server in Paris', '2026-06-23T22:00:00Z', '2026-06-23T22:00:00Z'],
    ['summer, server in UTC', '2026-06-24T00:00:00Z', '2026-06-23T22:00:00Z'],
  ])('gives midnight in Paris (%s)', (_, date, expected) => {
    expect(startOfParisDay(new Date(date))).toBe(Date.parse(expected))
  })

  it('counts days, not 24 hours, across a clock change and a month end', () => {
    // 25 October 2026 lasts 25 hours in Paris.
    expect(startOfParisDay(new Date('2026-10-24T22:00:00Z'), 1)).toBe(
      Date.parse('2026-10-25T23:00:00Z')
    )
    expect(startOfParisDay(new Date('2026-12-30T23:00:00Z'), 1)).toBe(
      Date.parse('2026-12-31T23:00:00Z')
    )
  })
})
