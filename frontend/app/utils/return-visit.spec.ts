import { describe, expect, it } from 'vitest'
import {
  addReturnVisitProperty,
  consumeReturnVisitMarker,
  formatLocalDate,
  RETURN_VISIT_STORAGE_KEY,
  returnVisitValue,
} from './return-visit'

const NOW = new Date(2026, 10, 30, 10, 0, 0)

const daysAgo = (days: number): string =>
  formatLocalDate(
    new Date(NOW.getFullYear(), NOW.getMonth(), NOW.getDate() - days)
  )

const memoryStorage = (initial?: string) => {
  const values = new Map<string, string>()
  if (initial !== undefined) {
    values.set(RETURN_VISIT_STORAGE_KEY, initial)
  }
  return {
    values,
    getItem: (key: string) => values.get(key) ?? null,
    setItem: (key: string, value: string) => {
      values.set(key, value)
    },
  }
}

describe('formatLocalDate', () => {
  it('formats the local calendar date as AAAA-MM-JJ', () => {
    expect(formatLocalDate(new Date(2026, 0, 5, 23, 59))).toBe('2026-01-05')
  })
})

describe('returnVisitValue', () => {
  it.each([
    [null, 'non'],
    [daysAgo(1), 'oui'],
    [daysAgo(5), 'oui'],
    [daysAgo(28), 'oui'],
    [daysAgo(29), 'non'],
    [daysAgo(-1), 'non'],
    ['n/a', 'non'],
    ['2026-02-30', 'non'],
    ['2026-11-29T00:00', 'non'],
  ])('last visit %s gives %s', (lastVisit, expected) => {
    expect(returnVisitValue(lastVisit, formatLocalDate(NOW))).toBe(expected)
  })

  it('counts calendar days across a month and a year', () => {
    expect(returnVisitValue('2025-12-31', '2026-01-28')).toBe('oui')
    expect(returnVisitValue('2025-12-31', '2026-01-29')).toBe('non')
  })
})

describe('consumeReturnVisitMarker', () => {
  it('returns non and writes today without a stored date', () => {
    const storage = memoryStorage()
    expect(consumeReturnVisitMarker(storage, NOW)).toBe('non')
    expect(storage.values.get(RETURN_VISIT_STORAGE_KEY)).toBe('2026-11-30')
    expect([...storage.values.keys()]).toEqual([RETURN_VISIT_STORAGE_KEY])
  })

  it('returns oui for J-1 and J-28, non for J-29', () => {
    expect(consumeReturnVisitMarker(memoryStorage(daysAgo(1)), NOW)).toBe('oui')
    expect(consumeReturnVisitMarker(memoryStorage(daysAgo(28)), NOW)).toBe(
      'oui'
    )
    expect(consumeReturnVisitMarker(memoryStorage(daysAgo(29)), NOW)).toBe(
      'non'
    )
  })

  it('returns non for an invalid or future date and rewrites it', () => {
    const invalid = memoryStorage('hier')
    expect(consumeReturnVisitMarker(invalid, NOW)).toBe('non')
    expect(invalid.values.get(RETURN_VISIT_STORAGE_KEY)).toBe('2026-11-30')

    const future = memoryStorage(daysAgo(-3))
    expect(consumeReturnVisitMarker(future, NOW)).toBe('non')
    expect(future.values.get(RETURN_VISIT_STORAGE_KEY)).toBe('2026-11-30')
  })

  it('returns nothing on a second pageview of the same day', () => {
    const storage = memoryStorage(daysAgo(5))
    expect(consumeReturnVisitMarker(storage, NOW)).toBe('oui')
    expect(consumeReturnVisitMarker(storage, NOW)).toBeNull()
  })

  it('returns nothing, without throwing, when the storage fails', () => {
    const quota = {
      getItem: () => null,
      setItem: () => {
        throw new DOMException('quota', 'QuotaExceededError')
      },
    }
    const denied = {
      getItem: () => {
        throw new DOMException('denied', 'SecurityError')
      },
      setItem: () => undefined,
    }
    expect(consumeReturnVisitMarker(quota, NOW)).toBeNull()
    expect(consumeReturnVisitMarker(denied, NOW)).toBeNull()
    expect(consumeReturnVisitMarker(null, NOW)).toBeNull()
  })
})

describe('addReturnVisitProperty', () => {
  const pageview = JSON.stringify({
    n: 'pageview',
    u: 'https://nudger.fr/',
    d: 'nudger.fr',
  })

  it('adds retour_28j to a pageview and keeps other properties', () => {
    const body = JSON.stringify({ n: 'pageview', p: { a: 'b' } })
    expect(JSON.parse(addReturnVisitProperty(body, () => 'oui')).p).toEqual({
      a: 'b',
      retour_28j: 'oui',
    })
    expect(JSON.parse(addReturnVisitProperty(pageview, () => 'non')).p).toEqual(
      { retour_28j: 'non' }
    )
  })

  it('leaves the body unchanged without a marker', () => {
    expect(addReturnVisitProperty(pageview, () => null)).toBe(pageview)
  })

  it('does not consume the marker for other events', () => {
    let calls = 0
    const body = JSON.stringify({ n: 'Outbound Link: Click' })
    expect(
      addReturnVisitProperty(body, () => {
        calls += 1
        return 'oui'
      })
    ).toBe(body)
    expect(addReturnVisitProperty('not json', () => 'oui')).toBe('not json')
    expect(calls).toBe(0)
  })
})
