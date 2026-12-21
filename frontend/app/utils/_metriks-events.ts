import type {
  MetriksEvent,
  MetriksEventsResponse,
} from '~~/shared/types/metriks-events'

/**
 * Reading helpers of the Metriks schema 2.0 events of the /metriks sub-pages (GOU-4577). A measure in error, or a
 * value the upstream left empty, reads `null`: the page writes « Indisponible », never 0.
 */

export const findEvent = (
  response: MetriksEventsResponse | null | undefined,
  id: string
): MetriksEvent | null =>
  response?.events.find(event => event.id === id) ?? null

/** Value of a measure, `null` when it is missing, in error or empty. */
export const eventValue = (event: MetriksEvent | null): number | null =>
  event?.status === 'ok' && typeof event.value === 'number' ? event.value : null

/** Error message of a measure in error, `null` otherwise. */
export const eventError = (event: MetriksEvent | null): string | null =>
  event?.status === 'error' ? (event.errorMessage ?? '') : null

export const eventParam = (event: MetriksEvent | null, key: string): unknown =>
  event?.params?.[key] ?? null

export const eventNumberParam = (
  event: MetriksEvent | null,
  key: string
): number | null => {
  const value = eventParam(event, key)
  return typeof value === 'number' ? value : null
}

export const eventStringParam = (
  event: MetriksEvent | null,
  key: string
): string | null => {
  const value = eventParam(event, key)
  return typeof value === 'string' ? value : null
}

/** Rows of a table event (`params.rows`), `[]` when the event has none. */
export const eventRows = <T extends object>(
  event: MetriksEvent | null
): T[] => {
  const rows = eventParam(event, 'rows')
  return Array.isArray(rows) ? (rows as T[]) : []
}

/** Plain number in the locale, unit written elsewhere (`1 234`, `2,1`). */
export const formatNumber = (
  value: number,
  locale: string,
  maximumFractionDigits = 0
): string =>
  new Intl.NumberFormat(locale, {
    maximumFractionDigits,
    minimumFractionDigits: 0,
  }).format(value)

/** `2026-12-21T04:15:00Z` → `21 décembre 2026, 05:15`, Paris time. */
export const formatInstant = (instant: string, locale: string): string => {
  const date = new Date(instant)
  if (Number.isNaN(date.getTime())) return instant
  return new Intl.DateTimeFormat(locale, {
    day: 'numeric',
    month: 'long',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    timeZone: 'Europe/Paris',
  }).format(date)
}
