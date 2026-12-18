import { afterEach, describe, expect, it } from 'vitest'

import { parseDate, parseDateTime } from '~~/shared/api-client/runtime'

import { toBrandInstantDate, toBrandSourceDate } from './_brand-source-date'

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

describe('toBrandInstantDate', () => {
  afterEach(() => {
    process.env.TZ = initialTimeZone
  })

  it.each(['Europe/Paris', 'America/New_York', 'UTC'])(
    'labels the UTC day of an instant in the short style under TZ=%s (GOU-4475)',
    timeZone => {
      process.env.TZ = timeZone
      const expected = {
        iso: '2026-12-10T23:30:00.000Z',
        label: '10 déc. 2026',
      }

      // The string of the Nuxt route and the Date of the generated client agree.
      expect(toBrandInstantDate('2026-12-10T23:30:00Z', 'fr-FR')).toEqual(
        expected
      )
      expect(
        toBrandInstantDate(parseDateTime('2026-12-10T23:30:00Z'), 'fr-FR')
      ).toEqual(expected)
      expect(toBrandInstantDate('2026-12-10T23:30:00Z', 'en-US')?.label).toBe(
        'Dec 10, 2026'
      )
    }
  )

  it('returns null for a missing or invalid instant', () => {
    expect(toBrandInstantDate(undefined, 'fr-FR')).toBeNull()
    expect(toBrandInstantDate('', 'fr-FR')).toBeNull()
    expect(toBrandInstantDate('20261210T233000Z', 'fr-FR')).toBeNull()
    expect(toBrandInstantDate(new Date(Number.NaN), 'fr-FR')).toBeNull()
  })
})
