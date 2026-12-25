import type {
  MetriksLiveDay,
  MetriksLiveResponse,
  MetriksLiveSource,
  MetriksWindowKey,
} from '~~/shared/types/metriks-live'

/**
 * Overview of /metriks (GOU-4575): the four cards and the daily series, computed from the response of
 * `GET /api/metriks/live` for the period of the URL (`?periode=1j|7j|28j`, plan of GOU-4553).
 *
 * - Windows end on `lastDay` (yesterday in Europe/Paris): 1j = yesterday vs the day before; 7j = the last
 *   7 days vs the 7 before; 28j = the last 28 days vs the 28 before.
 * - Commissions générées = pending + validated, at the sale date, refused excluded (api).
 * - A measure of a source in error is `null`: a sum over a window with one `null` day is `null`, shown as
 *   unavailable with the name of the source, never as 0.
 */

export const METRIKS_PERIODS = ['1j', '7j', '28j'] as const

export type MetriksPeriod = (typeof METRIKS_PERIODS)[number]

export const DEFAULT_METRIKS_PERIOD: MetriksPeriod = '7j'

/** Query parameter that carries the period on every /metriks page. */
export const METRIKS_PERIOD_QUERY = 'periode'

export const parseMetriksPeriod = (value: unknown): MetriksPeriod => {
  const raw = Array.isArray(value) ? value[0] : value
  return METRIKS_PERIODS.includes(raw as MetriksPeriod)
    ? (raw as MetriksPeriod)
    : DEFAULT_METRIKS_PERIOD
}

const PERIOD_DAYS: Record<MetriksPeriod, number> = {
  '1j': 1,
  '7j': 7,
  '28j': 28,
}

/** Window keys of the period in `windows` of the response (Plausible aggregates). */
export const PERIOD_WINDOWS: Record<
  MetriksPeriod,
  { current: MetriksWindowKey; previous: MetriksWindowKey }
> = {
  '1j': { current: '1d', previous: 'prev1d' },
  '7j': { current: '7d', previous: 'prev7d' },
  '28j': { current: '28d', previous: 'prev28d' },
}

/** Days shown by the charts on « Hier »: the week that ends yesterday, yesterday highlighted. */
const ONE_DAY_CHART_DAYS = 7

export interface MetriksSpan {
  /** First day, `YYYY-MM-DD`. */
  start: string
  /** Last day, included. */
  end: string
}

export interface MetriksPeriodSpans {
  current: MetriksSpan
  previous: MetriksSpan
}

const DAY_MS = 86_400_000

/** `YYYY-MM-DD` shifted by `offset` days (calendar days, UTC arithmetic: no time zone involved). */
export const shiftDay = (day: string, offset: number): string =>
  new Date(Date.parse(`${day}T00:00:00Z`) + offset * DAY_MS)
    .toISOString()
    .slice(0, 10)

export const periodSpans = (
  lastDay: string,
  period: MetriksPeriod
): MetriksPeriodSpans => {
  const length = PERIOD_DAYS[period]
  return {
    current: { start: shiftDay(lastDay, 1 - length), end: lastDay },
    previous: {
      start: shiftDay(lastDay, 1 - 2 * length),
      end: shiftDay(lastDay, -length),
    },
  }
}

export const inSpan = (date: string, span: MetriksSpan): boolean =>
  date >= span.start && date <= span.end

/** Commissions générées of a day (all networks or one): pending + validated, `null` when either is unknown. */
export const generatedCommission = (
  day: Pick<MetriksLiveDay, 'commissionPending' | 'commissionValidated'>
): number | null =>
  day.commissionPending === null || day.commissionValidated === null
    ? null
    : day.commissionPending + day.commissionValidated

/**
 * Sum of a measure over a span. `null` when one day of the span is `null` or missing: a partial sum would
 * look like a real (lower) figure.
 */
export const sumOverSpan = <T extends { date: string }>(
  days: T[],
  span: MetriksSpan,
  pick: (day: T) => number | null
): number | null => {
  const expected = Math.round(
    (Date.parse(`${span.end}T00:00:00Z`) -
      Date.parse(`${span.start}T00:00:00Z`)) /
      DAY_MS +
      1
  )
  let total = 0
  let seen = 0
  for (const day of days) {
    if (!inSpan(day.date, span)) continue
    const value = pick(day)
    if (value === null || value === undefined) return null
    total += value
    seen += 1
  }
  return seen === expected ? total : null
}

export const ratio = (numerator: number | null, denominator: number | null) =>
  numerator === null || denominator === null || denominator === 0
    ? null
    : numerator / denominator

/** Relative change (0.08 = +8 %); `null` without a base to compare with. */
export const relativeChange = (
  value: number | null,
  previous: number | null
): number | null =>
  value === null || previous === null || previous === 0
    ? null
    : (value - previous) / previous

const difference = (value: number | null, previous: number | null) =>
  value === null || previous === null ? null : value - previous

export type MetriksCardId =
  | 'commissions'
  | 'sales'
  | 'clicks'
  | 'visitors'
  | 'validated'
  | 'pending'
  | 'visits'
  | 'pageviews'

/**
 * How the change is shown: in euros for the commissions and in units for the sales (decision 5 of Goulven:
 * with 2 sales a week, a percentage means nothing), in % for the visitors and the clicks.
 */
export type MetriksDeltaKind = 'money' | 'count' | 'percent'

export type MetriksCardDetail =
  | 'validated'
  | 'pending'
  | 'conversion'
  | 'revenuePerClick'
  | 'pageviews'
  | 'clicksPerVisitor'
  | 'share'
  | 'averageCommission'
  | 'visitsPerVisitor'
  | 'pagesPerVisit'

export interface MetriksCardModel {
  id: MetriksCardId
  value: number | null
  valueKind: 'money' | 'count'
  previous: number | null
  /** `false`: no comparison line (validated and pending revenue, whose validation takes weeks). */
  comparable?: boolean
  /** i18n key of the detail line, `metriks.overview.details.<id>` by default. */
  detailKey?: string
  /** Difference (money, count) or relative change (percent); `null` when it cannot be computed. */
  delta: number | null
  deltaKind: MetriksDeltaKind
  /** « Provisoire »: revenue figures of yesterday, still being reported by the networks. */
  provisional: boolean
  /** Ids of the sources in error behind this card, named when a figure is unavailable. */
  failedSources: string[]
  details: Partial<Record<MetriksCardDetail, number | null>>
}

export const failedSourcesOf = (
  sources: MetriksLiveSource[],
  match: (source: MetriksLiveSource) => boolean
): string[] =>
  sources
    .filter(source => source.status === 'error' && match(source))
    .map(source => source.id)

export const buildOverviewCards = (
  live: MetriksLiveResponse,
  period: MetriksPeriod
): MetriksCardModel[] => {
  const spans = periodSpans(live.lastDay, period)
  const windows = PERIOD_WINDOWS[period]
  const sum = (
    span: MetriksSpan,
    pick: (day: MetriksLiveDay) => number | null
  ) => sumOverSpan(live.days, span, pick)

  const commissions = sum(spans.current, generatedCommission)
  const commissionsBefore = sum(spans.previous, generatedCommission)
  const sales = sum(spans.current, day => day.sales)
  const salesBefore = sum(spans.previous, day => day.sales)
  const clicks = sum(spans.current, day => day.clicks)
  const clicksBefore = sum(spans.previous, day => day.clicks)
  // Unique visitors do not add up day by day: they come from the Plausible aggregate of the window.
  const current = live.windows[windows.current]
  const previous = live.windows[windows.previous]
  const visitors = current?.visitors ?? null
  const visitorsBefore = previous?.visitors ?? null

  const revenueFailures = failedSourcesOf(
    live.sources,
    source => source.kind === 'revenue'
  )
  const clickFailures = failedSourcesOf(
    live.sources,
    source => source.id === 'clicks'
  )
  const trafficFailures = failedSourcesOf(
    live.sources,
    source => source.kind === 'traffic'
  )
  const provisional = period === '1j'

  return [
    {
      id: 'commissions',
      value: commissions,
      previous: commissionsBefore,
      delta: difference(commissions, commissionsBefore),
      deltaKind: 'money',
      valueKind: 'money',
      provisional,
      failedSources: revenueFailures,
      details: {
        validated: sum(spans.current, day => day.commissionValidated),
        pending: sum(spans.current, day => day.commissionPending),
      },
    },
    {
      id: 'sales',
      value: sales,
      previous: salesBefore,
      delta: difference(sales, salesBefore),
      deltaKind: 'count',
      valueKind: 'count',
      provisional,
      failedSources: revenueFailures,
      details: { conversion: ratio(sales, clicks) },
    },
    {
      id: 'clicks',
      value: clicks,
      previous: clicksBefore,
      delta: relativeChange(clicks, clicksBefore),
      deltaKind: 'percent',
      valueKind: 'count',
      provisional: false,
      failedSources: clickFailures,
      details: { revenuePerClick: ratio(commissions, clicks) },
    },
    {
      id: 'visitors',
      value: visitors,
      previous: visitorsBefore,
      delta: relativeChange(visitors, visitorsBefore),
      deltaKind: 'percent',
      valueKind: 'count',
      provisional: false,
      failedSources: trafficFailures,
      details: {
        pageviews: current?.pageviews ?? null,
        clicksPerVisitor: ratio(clicks, visitors),
      },
    },
  ]
}

/**
 * Visits left out of the traffic of the period (robot and other hosts, GOU-5230): raw minus counted, `null` when
 * either cannot be read (or with an api that does not send `raw` yet).
 */
export const excludedVisits = (
  live: MetriksLiveResponse,
  period: MetriksPeriod
): number | null => {
  const window = live.windows[PERIOD_WINDOWS[period].current]
  const raw = window?.raw?.visits ?? null
  const counted = window?.visits ?? null
  return raw === null || counted === null ? null : Math.max(0, raw - counted)
}

export interface MetriksDailyPoint {
  date: string
  value: number | null
  /** Day of the period; on « Hier », only yesterday is, the 6 days before give context. */
  highlighted: boolean
}

export type MetriksDailyMeasure = 'visitors' | 'commissions' | 'clicks'

const DAILY_PICK: Record<
  MetriksDailyMeasure,
  (day: MetriksLiveDay) => number | null
> = {
  visitors: day => day.visitors,
  commissions: generatedCommission,
  clicks: day => day.clicks,
}

export const dailySeries = (
  live: MetriksLiveResponse,
  period: MetriksPeriod,
  measure: MetriksDailyMeasure
): MetriksDailyPoint[] => {
  const { current } = periodSpans(live.lastDay, period)
  const shown: MetriksSpan =
    period === '1j'
      ? {
          start: shiftDay(live.lastDay, 1 - ONE_DAY_CHART_DAYS),
          end: live.lastDay,
        }
      : current
  const pick = DAILY_PICK[measure]
  return live.days
    .filter(day => inSpan(day.date, shown))
    .map(day => ({
      date: day.date,
      value: pick(day),
      highlighted: inSpan(day.date, current),
    }))
}

/** Sources in error behind a daily measure. */
export const failedSourcesOfMeasure = (
  live: MetriksLiveResponse,
  measure: MetriksDailyMeasure
): string[] =>
  failedSourcesOf(live.sources, source =>
    measure === 'visitors'
      ? source.kind === 'traffic'
      : measure === 'clicks'
        ? source.id === 'clicks'
        : source.kind === 'revenue'
  )
