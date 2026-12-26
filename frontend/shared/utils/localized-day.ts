/**
 * Day in the language of a locale, always in the Europe/Paris zone so that the server and the browser write the same
 * text. French writes the first day of a month "1er" (charter rule E5), which `Intl` writes "1".
 */
export const formatLocalizedDay = (
  date: Date | number,
  locale: string,
  options: Pick<Intl.DateTimeFormatOptions, 'day' | 'month' | 'year'>
): string => {
  const isFrench = new Intl.Locale(locale).language === 'fr'

  return new Intl.DateTimeFormat(locale, {
    ...options,
    timeZone: 'Europe/Paris',
  })
    .formatToParts(date)
    .map(part =>
      isFrench && part.type === 'day' && part.value === '1' ? '1er' : part.value
    )
    .join('')
}

const HOUR_IN_MS = 3_600_000

/**
 * Midnight in Europe/Paris that starts the Paris day of an instant, `daysLater` days after it. A date without time of
 * the API reaches the page as midnight in the zone of the server, UTC or Paris: both give the same Paris day here.
 */
export const startOfParisDay = (date: Date | number, daysLater = 0): number => {
  const parts = Object.fromEntries(
    new Intl.DateTimeFormat('en-US', {
      timeZone: 'Europe/Paris',
      year: 'numeric',
      month: 'numeric',
      day: 'numeric',
    })
      .formatToParts(date)
      .map(part => [part.type, Number(part.value)])
  )
  const utcMidnight = Date.UTC(
    parts.year!,
    parts.month! - 1,
    parts.day! + daysLater
  )
  // The hour in Paris at UTC midnight is its offset: the clock changes later, at 01:00 UTC.
  const parisOffset = Number(
    new Intl.DateTimeFormat('en-US', {
      timeZone: 'Europe/Paris',
      hour: 'numeric',
      hourCycle: 'h23',
    }).format(utcMidnight)
  )

  return utcMidnight - parisOffset * HOUR_IN_MS
}
