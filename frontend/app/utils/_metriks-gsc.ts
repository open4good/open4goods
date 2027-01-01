import { pluralChoice } from './_plural-choice'
import type {
  MetriksEvent,
  MetriksEventsResponse,
} from '~~/shared/types/metriks-events'
import {
  eventError,
  eventNumberParam,
  eventParam,
  eventRows,
  eventStringParam,
  eventValue,
  findEvent,
} from '~/utils/_metriks-events'
import { formatDelta, roundAsShown } from '~/utils/_metriks-format'
import { relativeChange } from '~/utils/_metriks-overview'

/**
 * Search Console view of /metriks/search-console (GOU-4577), from api `GET /api/metriks/seo` and
 * `GET /api/metriks/seo-templates`: 28 days ending `metriks.gsc.lag-days` days before the collect (Search Console
 * publishes late), compared with the 28 days before; daily series, tops and the templates of the last 7 days.
 */
export const GSC_TOTALS = [
  { key: 'clicks', id: 'seo.gsc.clicks' },
  { key: 'impressions', id: 'seo.gsc.impressions' },
  { key: 'ctr', id: 'seo.gsc.ctr' },
  { key: 'position', id: 'seo.gsc.position' },
  { key: 'pages', id: 'seo.gsc.pages_with_impressions' },
] as const

export type GscTotalKey = (typeof GSC_TOTALS)[number]['key']

export interface GscTotal {
  key: GscTotalKey
  value: number | null
  previous: number | null
  error: string | null
}

export interface GscWindow {
  start: string
  end: string
  previousStart: string
  previousEnd: string
  /** Days between the collect and the end of the window, `null` when the collect day is unknown. */
  lagDays: number | null
}

export interface GscTopRow {
  rank: number
  key: string
  clicks: number
  impressions: number
  ctr: number | null
  position: number | null
  previousClicks: number | null
  previousPosition: number | null
  /** Losing tops only: current minus previous clicks, negative. */
  clicksDelta?: number | null
}

export interface GscDailyRow {
  date: string
  clicks: number
  impressions: number
  window: 'current' | 'previous'
}

export interface GscTable<T> {
  rows: T[]
  error: string | null
}

export const GSC_TOPS = [
  { key: 'queries', id: 'seo.gsc.top_queries', kind: 'query' },
  { key: 'pages', id: 'seo.gsc.top_pages', kind: 'page' },
  { key: 'losingQueries', id: 'seo.gsc.top_losing_queries', kind: 'query' },
  { key: 'losingPages', id: 'seo.gsc.top_losing_pages', kind: 'page' },
] as const

export type GscTopKey = (typeof GSC_TOPS)[number]['key']

export interface GscView {
  totals: GscTotal[]
  window: GscWindow | null
  daily: GscTable<GscDailyRow>
  tops: Record<GscTopKey, GscTable<GscTopRow>>
}

const DAY_MS = 86_400_000

const daysBetween = (from: string, to: string): number | null => {
  const days =
    (Date.parse(`${to}T00:00:00Z`) - Date.parse(`${from}T00:00:00Z`)) / DAY_MS
  return Number.isFinite(days) ? Math.round(days) : null
}

const windowOf = (
  event: MetriksEvent | null,
  collectDay: string | null
): GscWindow | null => {
  const start = eventStringParam(event, 'windowStartDate')
  const end = eventStringParam(event, 'windowEndDate')
  const previousStart = eventStringParam(event, 'previousWindowStartDate')
  const previousEnd = eventStringParam(event, 'previousWindowEndDate')
  if (!start || !end || !previousStart || !previousEnd) return null
  return {
    start,
    end,
    previousStart,
    previousEnd,
    lagDays: collectDay ? daysBetween(end, collectDay) : null,
  }
}

const tableOf = <T extends object>(event: MetriksEvent | null): GscTable<T> =>
  event === null
    ? { rows: [], error: '' }
    : { rows: eventRows<T>(event), error: eventError(event) }

export const buildGscView = (
  response: MetriksEventsResponse | null | undefined
): GscView => {
  const totals = GSC_TOTALS.map(({ key, id }) => {
    const event = findEvent(response, id)
    return {
      key,
      value: eventValue(event),
      previous: eventNumberParam(event, 'previousValue'),
      error: event === null ? '' : eventError(event),
    }
  })

  // The first total that answered carries the windows of all of them.
  const collectDay = response?.period?.dateTo ?? null
  const window =
    GSC_TOTALS.map(({ id }) =>
      windowOf(findEvent(response, id), collectDay)
    ).find(Boolean) ?? null

  const daily = tableOf<GscDailyRow>(findEvent(response, 'seo.gsc.daily'))

  const tops = Object.fromEntries(
    GSC_TOPS.map(({ key, id }) => [
      key,
      tableOf<GscTopRow>(findEvent(response, id)),
    ])
  ) as Record<GscTopKey, GscTable<GscTopRow>>

  return { totals, window, daily, tops }
}

/** Lower is better for the average position: its change is good news when negative. */
export const gscChangeIsGood = (key: GscTotalKey, delta: number): boolean =>
  key === 'position' ? delta < 0 : delta > 0

/** Decimals of the changes written in points (CTR) and in places (position). */
const DELTA_DIGITS = { ctr: 2, position: 1 } as const

export interface GscDelta {
  /** Signed change: `+14 %`, or the bare number of the changes in points and places. */
  value: string
  /** Choice of the plural message of the changes in points and places. */
  choice: 1 | 2
  tone: 'up' | 'down' | 'neutral'
}

/**
 * Change of a total: clicks, impressions and pages in %, CTR in points, position in places (lower is better).
 * Each change is judged on the rounded number shown: less than 0.05 place (GOU-4828) or 0.5 % (GOU-4836) is neutral.
 */
export const gscDelta = (total: GscTotal, locale: string): GscDelta | null => {
  if (total.value === null || total.previous === null) return null
  let difference = total.value - total.previous
  let value: string
  if (total.key === 'ctr' || total.key === 'position') {
    const digits = DELTA_DIGITS[total.key]
    difference = roundAsShown(difference, digits)
    value = new Intl.NumberFormat(locale, {
      signDisplay: 'exceptZero',
      maximumFractionDigits: digits,
    }).format(difference)
  } else {
    const change = relativeChange(total.value, total.previous)
    if (change === null) return null
    difference = roundAsShown(change * 100, 0)
    value = formatDelta(change, 'percent', locale)
  }
  return {
    value,
    choice: pluralChoice(difference, locale),
    tone:
      difference === 0
        ? 'neutral'
        : gscChangeIsGood(total.key, difference)
          ? 'up'
          : 'down',
  }
}

/** Change of clicks of a top row; `null` when the previous value is null or missing (never `NaN`). */
export const topClicksDelta = (row: GscTopRow): number | null => {
  if (row.clicksDelta != null) return row.clicksDelta
  return row.previousClicks == null ? null : row.clicks - row.previousClicks
}

/** `https://nudger.fr/televiseurs/123-x` → `/televiseurs/123-x`; anything else unchanged. */
export const shortPageUrl = (url: string): string => {
  try {
    const parsed = new URL(url)
    return `${parsed.pathname}${parsed.search}` || '/'
  } catch {
    return url
  }
}

export const GSC_TEMPLATES = [
  'fiche',
  'categorie',
  'sous-categorie',
  'blog',
  'guide',
  'opendata',
  'pdf',
  'autre',
] as const

export interface GscTemplateRow {
  template: string
  impressions: number | null
  baselineImpressions: number | null
  clicks: number | null
  baselineClicks: number | null
  alert: boolean
  lossRatio: number | null
}

export interface GscTemplates {
  rows: GscTemplateRow[]
  start: string | null
  end: string | null
  error: string | null
}

/** Templates over the last 7 days against the 28 days before (scaled to 7 days), in the order of api. */
export const buildGscTemplates = (
  response: MetriksEventsResponse | null | undefined
): GscTemplates => {
  const alerts = findEvent(response, 'seo.gsc.template.alerts')
  const failed = response?.events.find(event => event.status === 'error')
  if (failed) {
    return {
      rows: [],
      start: null,
      end: null,
      error: failed.errorMessage ?? '',
    }
  }
  const templates = new Set<string>(GSC_TEMPLATES)
  for (const event of response?.events ?? []) {
    const template = eventStringParam(event, 'template')
    if (template) templates.add(template)
  }
  const rows: GscTemplateRow[] = []
  for (const template of templates) {
    const impressions = findEvent(
      response,
      `seo.gsc.template.${template}.impressions_7d`
    )
    const clicks = findEvent(response, `seo.gsc.template.${template}.clicks_7d`)
    if (!impressions && !clicks) continue
    rows.push({
      template,
      impressions: eventValue(impressions),
      baselineImpressions: eventNumberParam(impressions, 'previousValue'),
      clicks: eventValue(clicks),
      baselineClicks: eventNumberParam(clicks, 'previousValue'),
      alert: eventParam(impressions, 'alert') === true,
      lossRatio: eventNumberParam(impressions, 'lossRatio'),
    })
  }
  return {
    rows,
    start: eventStringParam(alerts, 'windowStartDate'),
    end: eventStringParam(alerts, 'windowEndDate'),
    error: null,
  }
}
