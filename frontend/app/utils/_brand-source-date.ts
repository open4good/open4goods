export interface BrandSourceDate {
  /** `YYYY-MM-DD`, for the `datetime` attribute of `<time>`. */
  iso: string
  label: string
}

const CALENDAR_DATE = /^(\d{4})-(\d{2})-(\d{2})/

/**
 * `YYYY-MM-DD` of a source date. front-api sends a `LocalDate` as `YYYY-MM-DD` and the
 * Nuxt route keeps it so (GOU-4391): the string is read as is, never as an instant.
 * A `Date` comes from the generated client (`parseDate`, local midnight): its local
 * components are the stated day.
 */
const toCalendarDate = (value: Date | string): string | null => {
  if (value instanceof Date) {
    if (Number.isNaN(value.getTime())) {
      return null
    }
    const year = String(value.getFullYear()).padStart(4, '0')
    const month = String(value.getMonth() + 1).padStart(2, '0')
    const day = String(value.getDate()).padStart(2, '0')
    return `${year}-${month}-${day}`
  }
  const match = CALENDAR_DATE.exec(value.trim())
  return match ? `${match[1]}-${match[2]}-${match[3]}` : null
}

/**
 * Date of a brand barometer, commitment or recall (GOU-3733). The label is formatted
 * from the calendar day at UTC midnight in UTC, so the server and the client render the
 * same day whatever their zone. Null when missing or invalid.
 */
export const toBrandSourceDate = (
  value: Date | string | null | undefined,
  locale: string
): BrandSourceDate | null => {
  if (!value) {
    return null
  }
  const iso = toCalendarDate(value)
  if (!iso) {
    return null
  }
  const date = new Date(`${iso}T00:00:00Z`)
  if (Number.isNaN(date.getTime()) || date.toISOString().slice(0, 10) !== iso) {
    return null
  }
  return {
    iso,
    label: new Intl.DateTimeFormat(locale, {
      dateStyle: 'long',
      timeZone: 'UTC',
    }).format(date),
  }
}
