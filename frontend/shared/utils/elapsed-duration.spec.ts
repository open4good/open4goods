import { describe, expect, it } from 'vitest'

import { elapsedDuration } from './elapsed-duration'

const day = (value: string) => new Date(`${value}T00:00:00`)

// Expected values computed with date-fns 4.4.0 (differenceInYears, differenceInMonths % 12) before its removal.
describe('elapsedDuration', () => {
  it.each([
    // Ordinary days
    ['2024-05-10', '2024-05-10', 0, 0],
    ['2024-05-10', '2024-06-09', 0, 0],
    ['2024-05-10', '2024-06-10', 0, 1],
    ['2023-11-15', '2025-02-14', 1, 2],
    ['2023-11-15', '2025-02-15', 1, 3],
    ['2020-12-31', '2021-01-01', 0, 0],
    // The 31st to a shorter month
    ['2024-03-31', '2024-04-29', 0, 0],
    ['2024-03-31', '2024-04-30', 0, 1],
    ['2024-01-31', '2024-04-30', 0, 2],
    ['2024-01-31', '2024-05-01', 0, 3],
    ['2023-01-31', '2023-02-27', 0, 0],
    ['2023-01-31', '2023-02-28', 0, 1],
    ['2024-01-31', '2024-02-28', 0, 1],
    ['2023-08-31', '2024-02-29', 0, 6],
    // From and to 29 February
    ['2024-02-29', '2024-03-28', 0, 0],
    ['2024-02-29', '2024-03-29', 0, 1],
    ['2024-02-29', '2025-02-27', 0, 11],
    ['2024-02-29', '2025-02-28', 0, 0],
    ['2024-02-29', '2025-03-01', 1, 0],
    ['2024-02-29', '2028-02-29', 4, 0],
    ['2023-02-28', '2024-02-29', 1, 0],
  ])('from %s to %s: %i years, %i months', (start, end, years, months) => {
    expect(elapsedDuration(day(start), day(end))).toEqual({ years, months })
  })

  it('counts the time of the day', () => {
    const start = new Date('2023-05-10T12:00:00')

    expect(elapsedDuration(start, new Date('2024-05-10T11:59:59'))).toEqual({
      years: 0,
      months: 11,
    })
    expect(elapsedDuration(start, new Date('2024-05-10T12:00:00'))).toEqual({
      years: 1,
      months: 0,
    })
  })

  it('leaves its arguments unchanged', () => {
    const start = day('2022-01-31')
    const end = day('2024-04-30')
    elapsedDuration(start, end)

    expect([start, end]).toEqual([day('2022-01-31'), day('2024-04-30')])
  })
})
