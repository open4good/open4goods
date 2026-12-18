import { afterEach, describe, expect, it } from 'vitest'

import { parseDate } from '~~/shared/api-client/runtime'

import { toBrandSourceDate } from './_brand-source-date'

const initialTimeZone = process.env.TZ

describe('toBrandSourceDate', () => {
  afterEach(() => {
    process.env.TZ = initialTimeZone
  })

  it.each(['Europe/Paris', 'America/New_York', 'UTC'])(
    'keeps the stated day under TZ=%s (GOU-4391)',
    timeZone => {
      process.env.TZ = timeZone

      expect(toBrandSourceDate('2026-10-08', 'fr-FR')).toEqual({
        iso: '2026-10-08',
        label: '8 octobre 2026',
      })
      expect(toBrandSourceDate('2026-12-16', 'en-US')).toEqual({
        iso: '2026-12-16',
        label: 'December 16, 2026',
      })
      // A Date from the generated client (local midnight) gives the same day.
      expect(toBrandSourceDate(parseDate('2026-10-08'), 'fr-FR')?.iso).toBe(
        '2026-10-08'
      )
    }
  )

  it('returns null for a missing or invalid date', () => {
    expect(toBrandSourceDate(null, 'fr-FR')).toBeNull()
    expect(toBrandSourceDate('', 'fr-FR')).toBeNull()
    expect(toBrandSourceDate('not a date', 'fr-FR')).toBeNull()
    expect(toBrandSourceDate('2026-02-30', 'fr-FR')).toBeNull()
    expect(toBrandSourceDate(new Date(Number.NaN), 'fr-FR')).toBeNull()
  })
})
