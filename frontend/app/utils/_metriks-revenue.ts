import type {
  MetriksLiveNetworkDay,
  MetriksLiveResponse,
  MetriksLiveSource,
} from '~~/shared/types/metriks-live'
import {
  buildOverviewCards,
  generatedCommission,
  inSpan,
  periodSpans,
  ratio,
  sumOverSpan,
  type MetriksCardId,
  type MetriksCardModel,
  type MetriksPeriod,
  type MetriksPeriodSpans,
} from '~/utils/_metriks-overview'

/**
 * Revenue sub-page of /metriks (GOU-4576, maquette of GOU-4553), computed from `GET /api/metriks/live` for the
 * period of the URL: the four cards, then the tables per network, per merchant and per page of origin.
 *
 * - The cards and the total of the network table come from `buildOverviewCards`, the function of the overview
 *   cards: same figures on both pages. api rounds the sum of each day (`days[]`) and each network day
 *   (`networks[]`) to the cent, so the rows may differ from the total by a cent.
 * - A network in error has `null` revenue, and so has every day of `days[]`: its row reads « Indisponible »
 *   and the total is then the sum of the networks read, without it. A `disabled` network is not an error.
 * - `merchantDays`, `sales` and `originClicks` only carry non-empty rows: a missing day is 0, a `null` value
 *   is unknown, and a `null` list is unavailable (never an empty table).
 */

export type MetriksNetworkRowKind =
  'revenue' | 'error' | 'activating' | 'disabled' | 'clicksOnly'

export interface MetriksNetworkFigures {
  generated: number | null
  validated: number | null
  sales: number | null
  clicks: number | null
  revenuePerClick: number | null
  previousGenerated: number | null
}

export interface MetriksNetworkRow extends MetriksNetworkFigures {
  /** Network id of the response, or {@link MERGED_ROW_ID}. */
  id: string
  kind: MetriksNetworkRowKind
}

export interface MetriksNetworkTable {
  rows: MetriksNetworkRow[]
  total: MetriksNetworkFigures
  /** Revenue networks in error, left out of the total. */
  excluded: string[]
  /** The outbound clicks are in error: a `null` click count is unavailable, not « not measured ». */
  clicksFailed: boolean
}

/** Revenue network shown with the other networks, clicks only, while its revenue is not read (maquette). */
const MERGED_NETWORK = 'materielnet'
const OTHER_NETWORKS = 'other'
export const MERGED_ROW_ID = 'materielnetAndOthers'
/** Revenue network being activated (GOU-4378, GOU-4518). */
const ACTIVATING_NETWORK = 'timeone'

const KIND_ORDER: Record<MetriksNetworkRowKind, number> = {
  revenue: 0,
  error: 0,
  activating: 1,
  disabled: 1,
  clicksOnly: 2,
}

const roundCents = (value: number): number => Math.round(value * 100) / 100

/** Sum of known values, `null` as soon as one is unknown. */
const addAll = (values: Array<number | null>): number | null =>
  values.some(value => value === null)
    ? null
    : values.reduce<number>((total, value) => total + (value ?? 0), 0)

const add = (a: number | null, b: number | null): number | null =>
  a === null || b === null ? null : a + b

/** Largest first, unknown last. */
const descending = (a: number | null, b: number | null): number =>
  (b ?? Number.NEGATIVE_INFINITY) - (a ?? Number.NEGATIVE_INFINITY) || 0

const networkFigures = (
  days: MetriksLiveNetworkDay[] | undefined,
  spans: MetriksPeriodSpans
): MetriksNetworkFigures => {
  const sum = (
    span: keyof MetriksPeriodSpans,
    pick: (day: MetriksLiveNetworkDay) => number | null
  ) => (days ? sumOverSpan(days, spans[span], pick) : null)
  const generated = sum('current', generatedCommission)
  const clicks = sum('current', day => day.clicks)
  return {
    generated,
    validated: sum('current', day => day.commissionValidated),
    sales: sum('current', day => day.sales),
    clicks,
    revenuePerClick: ratio(generated, clicks),
    previousGenerated: sum('previous', generatedCommission),
  }
}

const revenueKind = (source: MetriksLiveSource): MetriksNetworkRowKind =>
  source.status === 'ok'
    ? 'revenue'
    : source.status === 'error'
      ? 'error'
      : source.id === ACTIVATING_NETWORK
        ? 'activating'
        : 'disabled'

/**
 * Revenue networks in error, and whether any revenue network was read: api builds `sales[]` and the amounts
 * of `merchantDays` from the networks read only, so the three tables name the same excluded networks.
 */
export const revenueReading = (live: MetriksLiveResponse) => ({
  excluded: live.sources
    .filter(source => source.kind === 'revenue' && source.status === 'error')
    .map(source => source.id),
  read: live.sources.some(
    source => source.kind === 'revenue' && source.status === 'ok'
  ),
})

const overviewCard = (cards: MetriksCardModel[], id: MetriksCardId) => {
  const card = cards.find(candidate => candidate.id === id)
  if (!card) throw new Error(`metriks: no overview card ${id}`)
  return card
}

export const buildNetworkTable = (
  live: MetriksLiveResponse,
  period: MetriksPeriod
): MetriksNetworkTable => {
  const spans = periodSpans(live.lastDay, period)
  const daysOf = new Map(live.networks.map(n => [n.network, n.days]))
  const figuresOf = (id: string) => networkFigures(daysOf.get(id), spans)
  const merged =
    live.sources.find(source => source.id === MERGED_NETWORK)?.status ===
    'disabled'

  const rows: MetriksNetworkRow[] = []
  for (const source of live.sources) {
    if (source.kind === 'revenue' && !(merged && source.id === MERGED_NETWORK))
      rows.push({
        id: source.id,
        kind: revenueKind(source),
        ...figuresOf(source.id),
      })
    if (source.kind !== 'clicks_only') continue
    const members =
      merged && source.id === OTHER_NETWORKS
        ? [MERGED_NETWORK, OTHER_NETWORKS]
        : [source.id]
    rows.push({
      id: members.length > 1 ? MERGED_ROW_ID : source.id,
      kind: 'clicksOnly',
      generated: null,
      validated: null,
      sales: null,
      clicks: addAll(members.map(id => figuresOf(id).clicks)),
      revenuePerClick: null,
      previousGenerated: null,
    })
  }
  rows.sort(
    (a, b) =>
      KIND_ORDER[a.kind] - KIND_ORDER[b.kind] ||
      descending(a.generated, b.generated)
  )

  const cards = buildOverviewCards(live, period)
  const commissions = overviewCard(cards, 'commissions')
  const clicks = overviewCard(cards, 'clicks')
  const excludedRows = rows.filter(row => row.kind === 'error')
  let total: MetriksNetworkFigures
  if (excludedRows.length === 0) {
    total = {
      generated: commissions.value,
      validated: commissions.details.validated ?? null,
      sales: overviewCard(cards, 'sales').value,
      clicks: clicks.value,
      revenuePerClick: clicks.details.revenuePerClick ?? null,
      previousGenerated: commissions.previous,
    }
  } else {
    // `days[]` has no revenue while a network is in error: the total adds the networks read, and is unknown
    // (never 0) when none is read, e.g. the fallback response of api where every source is in error.
    const read = rows.filter(row => row.kind === 'revenue')
    const sum = (pick: (row: MetriksNetworkRow) => number | null) => {
      const value = read.length === 0 ? null : addAll(read.map(pick))
      return value === null ? null : roundCents(value)
    }
    const generated = sum(row => row.generated)
    const clicksRead =
      clicks.value === null
        ? null
        : clicks.value -
          excludedRows.reduce((total, row) => total + (row.clicks ?? 0), 0)
    total = {
      generated,
      validated: sum(row => row.validated),
      sales: sum(row => row.sales),
      clicks: clicksRead,
      revenuePerClick: ratio(generated, clicksRead),
      previousGenerated: sum(row => row.previousGenerated),
    }
  }

  return {
    rows,
    total,
    excluded: excludedRows.map(row => row.id),
    clicksFailed: live.sources.some(
      source => source.id === 'clicks' && source.status === 'error'
    ),
  }
}

/**
 * The four cards of the revenue page: commissions générées and sales are the overview cards (same figures),
 * validated and pending give their share of the commissions générées, without comparison (validation takes
 * weeks: a drop against the period before says nothing).
 */
export const buildRevenueCards = (
  live: MetriksLiveResponse,
  period: MetriksPeriod
): MetriksCardModel[] => {
  const cards = buildOverviewCards(live, period)
  const commissions = overviewCard(cards, 'commissions')
  const sales = overviewCard(cards, 'sales')
  const part = (id: 'validated' | 'pending'): MetriksCardModel => {
    const value = commissions.details[id] ?? null
    return {
      ...commissions,
      id,
      value,
      previous: null,
      delta: null,
      comparable: false,
      detailKey: 'metriks.revenue.details.share',
      details: { share: ratio(value, commissions.value) },
    }
  }
  return [
    commissions,
    part('validated'),
    part('pending'),
    {
      ...sales,
      detailKey: 'metriks.revenue.details.sales',
      details: { averageCommission: ratio(commissions.value, sales.value) },
    },
  ]
}

export interface MetriksMerchantRow {
  merchant: string
  network: string
  commission: number | null
  sales: number | null
  clicks: number | null
  conversion: number | null
}

export interface MetriksMerchantTable {
  /** Merchants with a sale or a commission over the period, best first. */
  rows: MetriksMerchantRow[]
  /** Other merchants clicked over the period, without a sale measured. */
  withoutSale: number
  /** Revenue networks in error: their sales and commissions are missing from the table. */
  excluded: string[]
  /** No revenue network read while some are in error: the sales are unknown, not « none ». */
  unavailable: boolean
}

/** `null` when api could not list the merchants (`merchantDays` null). */
export const buildMerchantTable = (
  live: MetriksLiveResponse,
  period: MetriksPeriod
): MetriksMerchantTable | null => {
  if (!live.merchantDays) return null
  const { current } = periodSpans(live.lastDay, period)
  const { excluded, read } = revenueReading(live)
  const byMerchant = new Map<string, MetriksMerchantRow>()
  for (const day of live.merchantDays) {
    if (!inSpan(day.date, current)) continue
    const key = `${day.network}\u0000${day.merchant}`
    const row = byMerchant.get(key) ?? {
      merchant: day.merchant,
      network: day.network,
      commission: 0,
      sales: 0,
      clicks: 0,
      conversion: null,
    }
    row.commission = add(row.commission, day.commission)
    row.sales = add(row.sales, day.sales)
    row.clicks = add(row.clicks, day.clicks)
    byMerchant.set(key, row)
  }
  const merchants = [...byMerchant.values()].map(row => ({
    ...row,
    commission: row.commission === null ? null : roundCents(row.commission),
    conversion: ratio(row.sales, row.clicks),
  }))
  const sold = (row: MetriksMerchantRow) =>
    (row.sales ?? 0) > 0 || (row.commission ?? 0) > 0
  return {
    rows: merchants
      .filter(sold)
      .sort(
        (a, b) =>
          descending(a.commission, b.commission) ||
          descending(a.sales, b.sales) ||
          descending(a.clicks, b.clicks)
      ),
    withoutSale: merchants.filter(row => !sold(row) && (row.clicks ?? 0) > 0)
      .length,
    excluded,
    unavailable: excluded.length > 0 && !read,
  }
}

export interface MetriksOriginRow {
  /** `contentPath` or `originPath` of the click of the sales, `(none)` without path, `null` without click. */
  origin: string | null
  sales: number | null
  commission: number | null
  clicks: number | null
}

export interface MetriksOriginTable {
  /** Pages of origin with a sale over the period, best first. */
  rows: MetriksOriginRow[]
  /** Sales without a click (« Non rattachées »: network without click id). */
  unattached: MetriksOriginRow
  total: {
    sales: number | null
    commission: number | null
    /** Clicks of every page of origin, those without a sale ({@link withoutSale}) included. */
    clicks: number | null
  }
  /** Other pages of origin clicked over the period, without a sale. */
  withoutSale: number
  /** Revenue networks in error: their sales are missing from the table and its total. */
  excluded: string[]
  /** No revenue network read while some are in error: sales and commissions unknown, never 0. */
  unavailable: boolean
}

/** `null` when api could not attach the sales to their clicks (`sales` null). */
export const buildOriginTable = (
  live: MetriksLiveResponse,
  period: MetriksPeriod
): MetriksOriginTable | null => {
  if (!live.sales) return null
  const { current } = periodSpans(live.lastDay, period)
  const { excluded, read } = revenueReading(live)
  const unavailable = excluded.length > 0 && !read
  const clicksOf = new Map<string, number>()
  for (const day of live.originClicks ?? []) {
    if (inSpan(day.date, current))
      clicksOf.set(day.origin, (clicksOf.get(day.origin) ?? 0) + day.clicks)
  }
  const byOrigin = new Map<string | null, MetriksOriginRow>()
  for (const sale of live.sales) {
    if (!inSpan(sale.date, current)) continue
    const row = byOrigin.get(sale.origin) ?? {
      origin: sale.origin,
      sales: 0,
      commission: 0,
      clicks: null,
    }
    row.sales = (row.sales ?? 0) + 1
    row.commission = add(row.commission, sale.commission)
    byOrigin.set(sale.origin, row)
  }
  const rounded = (row: MetriksOriginRow): MetriksOriginRow => ({
    ...row,
    commission: row.commission === null ? null : roundCents(row.commission),
  })
  const rows = [...byOrigin.values()]
    .filter(row => row.origin !== null)
    .map(row => ({
      ...rounded(row),
      clicks: live.originClicks ? (clicksOf.get(row.origin ?? '') ?? 0) : null,
    }))
    .sort(
      (a, b) =>
        descending(a.sales, b.sales) || descending(a.commission, b.commission)
    )
  const unattached = rounded(
    byOrigin.get(null) ?? {
      origin: null,
      sales: unavailable ? null : 0,
      commission: unavailable ? null : 0,
      clicks: null,
    }
  )
  const commission = addAll([...rows, unattached].map(row => row.commission))
  return {
    rows,
    unattached,
    total: {
      sales: addAll([...rows, unattached].map(row => row.sales)),
      commission: commission === null ? null : roundCents(commission),
      clicks: live.originClicks ? addAll([...clicksOf.values()]) : null,
    },
    withoutSale: [...clicksOf.entries()].filter(
      ([origin, clicks]) => clicks > 0 && !byOrigin.has(origin)
    ).length,
    excluded,
    unavailable,
  }
}
