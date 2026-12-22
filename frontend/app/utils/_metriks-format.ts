import type { MetriksDeltaKind } from '~/utils/_metriks-overview'

/**
 * Number and date formats of /metriks (GOU-4575), in the locale of the page (French on nudger.fr): `220,96 €`,
 * `+165 €`, `+8 %`, `1 078`, `12,3 k`. Days are `YYYY-MM-DD` read as calendar days (UTC): the server renders in
 * UTC and the browser in its own zone, so an implicit zone would shift them and break hydration.
 */

/** Counts are written in full below this value, compact above (`12,3 k`). */
const COMPACT_FROM = 10_000

export const formatMoney = (value: number, locale: string): string =>
  new Intl.NumberFormat(locale, {
    style: 'currency',
    currency: 'EUR',
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  }).format(value)

export const formatCount = (value: number, locale: string): string =>
  Math.abs(value) >= COMPACT_FROM
    ? new Intl.NumberFormat(locale, {
        notation: 'compact',
        maximumFractionDigits: 1,
      }).format(value)
    : new Intl.NumberFormat(locale, { maximumFractionDigits: 0 }).format(value)

/** Share (0.019 → `1,9 %`). */
export const formatShare = (value: number, locale: string): string =>
  new Intl.NumberFormat(locale, {
    style: 'percent',
    minimumFractionDigits: 1,
    maximumFractionDigits: 1,
  }).format(value)

/** Ratio with one decimal (2.46 → `2,5`): pages per visit, visits per visitor. */
export const formatRatio = (value: number, locale: string): string =>
  new Intl.NumberFormat(locale, {
    minimumFractionDigits: 1,
    maximumFractionDigits: 1,
  }).format(value)

/** Decimals a change is rounded to: cents under 10 €, whole euros and units, whole percents of a ratio. */
const deltaDigits = (value: number, kind: MetriksDeltaKind): number => {
  if (kind === 'percent') return 2
  return kind === 'money' && Math.abs(value) < 10 ? 2 : 0
}

/**
 * Signed change: euros (`+165 €`, cents kept under 10 € so that a small change is not `+0 €`), units (`−1`)
 * or percent (`+8 %`).
 */
export const formatDelta = (
  value: number,
  kind: MetriksDeltaKind,
  locale: string
): string => {
  const digits = deltaDigits(value, kind)
  if (kind === 'money') {
    return new Intl.NumberFormat(locale, {
      style: 'currency',
      currency: 'EUR',
      signDisplay: 'exceptZero',
      minimumFractionDigits: digits,
      maximumFractionDigits: digits,
    }).format(value)
  }
  if (kind === 'percent') {
    return new Intl.NumberFormat(locale, {
      style: 'percent',
      signDisplay: 'exceptZero',
      maximumFractionDigits: digits - 2,
    }).format(value)
  }
  return new Intl.NumberFormat(locale, {
    signDisplay: 'exceptZero',
    maximumFractionDigits: digits,
  }).format(value)
}

/** Value rounded to its displayed decimals, never `-0`: its sign and its plural are those of the text shown. */
export const roundAsShown = (value: number, digits: number): number => {
  const factor = 10 ** digits
  return (Math.sign(value) * Math.round(Math.abs(value) * factor)) / factor || 0
}

/** Change rounded to the decimals of `formatDelta`: judge its tone on it, a change shown as 0 is neutral. */
export const roundDelta = (value: number, kind: MetriksDeltaKind): number =>
  roundAsShown(value, deltaDigits(value, kind))

/**
 * Choice to pass to `t(key, named, choice)` for a `singular | plural` message: 1 or 2 in the rules of the
 * language (French: singular below 2, « 0 jour », « −0,4 place »; English: 0 days, 1 day). The default rule of
 * vue-i18n 11 is the English one in every locale, and a global `pluralRules` would change the plurals of the
 * whole site (GOU-4828).
 */
export const pluralChoice = (value: number, locale: string): 1 | 2 =>
  new Intl.PluralRules(locale).select(Math.abs(value)) === 'one' ? 1 : 2

const dayFormat = (locale: string, options: Intl.DateTimeFormatOptions) =>
  new Intl.DateTimeFormat(locale, { ...options, timeZone: 'UTC' })

const asDate = (day: string): Date => new Date(`${day}T00:00:00Z`)

/** `13 décembre`. */
export const formatDay = (day: string, locale: string): string =>
  dayFormat(locale, { day: 'numeric', month: 'long' }).format(asDate(day))

/** `13 déc.`, for chart axes. */
export const formatShortDay = (day: string, locale: string): string =>
  dayFormat(locale, { day: 'numeric', month: 'short' }).format(asDate(day))

/** Whole minutes elapsed since an instant, never negative. */
export const minutesSince = (instant: string, now: number): number =>
  Math.max(0, Math.floor((now - Date.parse(instant)) / 60_000))

/** Column of a `MetriksTable`. */
export interface MetriksTableColumn {
  label: string
  /** Numbers are right-aligned and never wrap. */
  numeric?: boolean
}

/** Row of a `MetriksTable`: the label, then the formatted cells. */
export interface MetriksTableRow {
  key: string
  label: string
  /** Second line under the label (network of a merchant, note of a network). */
  sub?: string | null
  /** Site path the label links to. */
  href?: string | null
  cells: string[]
}

/**
 * A path of the site (`/televiseurs/…`) as a link target; anything else is not linked: full or protocol-relative
 * URL (`//host`, and `/\host`, which browsers read as `//host`), `(none)`, whitespace (`/\t/host`).
 */
export const sitePath = (value: string | null): string | null =>
  value && /^\/(?![/\\])[^\s\\]*$/.test(value) ? value : null
