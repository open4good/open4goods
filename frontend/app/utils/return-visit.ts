/**
 * Return-visit marker for Plausible (GOU-3241). The browser keeps only the date of its last visit, `AAAA-MM-JJ` in
 * local time, under `nudger_derniere_visite`. The first pageview of a day carries `retour_28j`: `oui` when that date
 * is 1 to 28 days old, `non` otherwise. Later pageviews of the same day carry nothing.
 */
export const RETURN_VISIT_STORAGE_KEY = 'nudger_derniere_visite'
export const RETURN_VISIT_PROPERTY = 'retour_28j'

const RETURN_VISIT_WINDOW_DAYS = 28
const DAY_MS = 86_400_000
const LOCAL_DATE_PATTERN = /^(\d{4})-(\d{2})-(\d{2})$/

export type ReturnVisitValue = 'oui' | 'non'

const pad = (value: number): string => String(value).padStart(2, '0')

export const formatLocalDate = (date: Date): string =>
  `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`

/** Day number of a `AAAA-MM-JJ` date, or `null` when it is not a real calendar date. */
const toDayNumber = (value: string): number | null => {
  const match = LOCAL_DATE_PATTERN.exec(value)
  if (!match) {
    return null
  }

  const [year, month, day] = match.slice(1).map(Number) as [
    number,
    number,
    number,
  ]
  const time = Date.UTC(year, month - 1, day)
  const parsed = new Date(time)
  if (
    parsed.getUTCFullYear() !== year ||
    parsed.getUTCMonth() !== month - 1 ||
    parsed.getUTCDate() !== day
  ) {
    return null
  }

  return time / DAY_MS
}

/** `oui` when `lastVisit` is 1 to 28 days before `today`; `non` when absent, unreadable, future or older. */
export const returnVisitValue = (
  lastVisit: string | null,
  today: string
): ReturnVisitValue => {
  const last = lastVisit === null ? null : toDayNumber(lastVisit)
  const current = toDayNumber(today)
  if (last === null || current === null) {
    return 'non'
  }

  const elapsed = current - last
  return elapsed >= 1 && elapsed <= RETURN_VISIT_WINDOW_DAYS ? 'oui' : 'non'
}

/**
 * Reads then rewrites the stored date. Returns the property value on the first pageview of the day, `null` on later
 * ones or when the storage fails (private mode, quota): without a stored date, every pageview would carry it.
 */
export const consumeReturnVisitMarker = (
  storage: Pick<Storage, 'getItem' | 'setItem'> | null,
  now: Date
): ReturnVisitValue | null => {
  if (!storage) {
    return null
  }

  try {
    const today = formatLocalDate(now)
    const lastVisit = storage.getItem(RETURN_VISIT_STORAGE_KEY)
    if (lastVisit === today) {
      return null
    }

    storage.setItem(RETURN_VISIT_STORAGE_KEY, today)
    return returnVisitValue(lastVisit, today)
  } catch {
    return null
  }
}

/** Adds `retour_28j` to a Plausible pageview body; any other body is returned unchanged. */
export const addReturnVisitProperty = (
  body: string,
  resolveMarker: () => ReturnVisitValue | null
): string => {
  let payload: unknown
  try {
    payload = JSON.parse(body)
  } catch {
    return body
  }

  if (
    !payload ||
    typeof payload !== 'object' ||
    (payload as { n?: unknown }).n !== 'pageview'
  ) {
    return body
  }

  const marker = resolveMarker()
  if (!marker) {
    return body
  }

  const event = payload as { p?: Record<string, string> }
  event.p = { ...event.p, [RETURN_VISIT_PROPERTY]: marker }
  return JSON.stringify(event)
}
