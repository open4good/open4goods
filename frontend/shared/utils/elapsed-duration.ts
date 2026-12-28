export interface ElapsedDuration {
  /** Full years elapsed. */
  years: number
  /** Full months elapsed since the last full year, 0 to 11. */
  months: number
}

// Any leap year: 29 February keeps its place when two days are compared without their year.
const LEAP_YEAR = 1584

const fullYears = (start: Date, end: Date): number => {
  const startInYear = new Date(start).setFullYear(LEAP_YEAR)
  const endInYear = new Date(end).setFullYear(LEAP_YEAR)

  return (
    end.getFullYear() - start.getFullYear() - (endInYear < startInYear ? 1 : 0)
  )
}

const fullMonths = (start: Date, end: Date): number => {
  const months =
    (end.getFullYear() - start.getFullYear()) * 12 +
    end.getMonth() -
    start.getMonth()
  if (months === 0) return 0

  // The end of February completes any month, and the last day of a month completes the month before it (31 March to
  // 30 April), even when the start day does not exist in the end month.
  const isEndOfFebruary = end.getMonth() === 1 && end.getDate() >= 28
  const nextDay = new Date(end)
  nextDay.setDate(end.getDate() + 1)
  const isLastDayOfNextMonth = months === 1 && nextDay.getDate() === 1
  if (isEndOfFebruary || isLastDayOfNextMonth) return months

  const endInStartMonth = new Date(end)
  endInStartMonth.setMonth(end.getMonth() - months)

  return endInStartMonth < start ? months - 1 : months
}

/**
 * Full years and months elapsed from `start` to `end`, in the zone of the runtime. `start` must not be after `end`.
 * Same results as `differenceInYears` and `differenceInMonths % 12` of date-fns 4, which it replaces (GOU-5481).
 */
export const elapsedDuration = (start: Date, end: Date): ElapsedDuration => ({
  years: fullYears(start, end),
  months: fullMonths(start, end) % 12,
})
