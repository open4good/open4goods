import { describe, expect, it } from 'vitest'

import type {
  MetriksLiveDay,
  MetriksLiveNetworkDay,
  MetriksLiveResponse,
  MetriksLiveSource,
  MetriksSourceStatus,
} from '~~/shared/types/metriks-live'
import {
  buildOverviewCards,
  METRIKS_PERIODS,
  shiftDay,
  type MetriksPeriod,
} from '~/utils/_metriks-overview'
import {
  buildMerchantTable,
  buildNetworkTable,
  buildOriginTable,
  buildRevenueCards,
  MERGED_ROW_ID,
} from '~/utils/_metriks-revenue'
import { buildTrafficCards, trafficTops } from '~/utils/_metriks-traffic'
import { sitePath } from '~/utils/_metriks-format'

const LAST_DAY = '2026-12-20'

type Figures = Omit<MetriksLiveNetworkDay, 'date'>

/** Figures of each network for a day of age `age` (0 = yesterday); cents as the networks report them. */
const NETWORK_FIGURES: Record<string, (age: number) => Figures> = {
  awin: age => ({
    clicks: 12,
    commissionPending: 1.19,
    commissionValidated: age >= 28 ? 0.35 : 0.07,
    sales: age % 3 === 0 ? 1 : 0,
  }),
  effiliation: age => ({
    clicks: 1,
    commissionPending: age % 5 === 0 ? 3.33 : 0,
    commissionValidated: 0,
    sales: age % 5 === 0 ? 1 : 0,
  }),
  kwanko: () => ({
    clicks: 2,
    commissionPending: 0.1,
    commissionValidated: 0.2,
    sales: 0,
  }),
  tradetracker: () => ({
    clicks: 0,
    commissionPending: 0,
    commissionValidated: 0,
    sales: 0,
  }),
  // No click key, revenue not read while disabled.
  timeone: () => ({
    clicks: null,
    commissionPending: null,
    commissionValidated: null,
    sales: null,
  }),
  materielnet: () => ({
    clicks: 1,
    commissionPending: null,
    commissionValidated: null,
    sales: null,
  }),
  amazon: () => ({
    clicks: 3,
    commissionPending: null,
    commissionValidated: null,
    sales: null,
  }),
  other: () => ({
    clicks: 1,
    commissionPending: null,
    commissionValidated: null,
    sales: null,
  }),
}

const REVENUE = ['awin', 'effiliation', 'kwanko', 'tradetracker']

const cents = (value: number) => Math.round(value * 100) / 100

const ALL_REVENUE_IN_ERROR: Partial<Record<string, MetriksSourceStatus>> = {
  awin: 'error',
  effiliation: 'error',
  kwanko: 'error',
  tradetracker: 'error',
}

/**
 * Response built as api does (GOU-4573): `days[]` = the networks read, each day rounded to the cent; any
 * revenue network in error leaves the revenue of every day `null`; a network in error has `null` revenue.
 */
const live = (
  status: Partial<Record<string, MetriksSourceStatus>> = {},
  overrides: Partial<MetriksLiveResponse> = {}
): MetriksLiveResponse => {
  const statusOf = (id: string): MetriksSourceStatus =>
    status[id] ?? (id === 'timeone' || id === 'materielnet' ? 'disabled' : 'ok')
  const sources: MetriksLiveSource[] = [
    { id: 'plausible', kind: 'traffic', status: 'ok', message: null },
    {
      id: 'clicks',
      kind: 'clicks',
      status: statusOf('clicks'),
      message: null,
    },
    ...[...REVENUE, 'timeone', 'materielnet'].map(id => ({
      id,
      kind: 'revenue' as const,
      status: statusOf(id),
      message: statusOf(id) === 'error' ? 'Credential manquant' : null,
    })),
    ...['amazon', 'other'].map(id => ({
      id,
      kind: 'clicks_only' as const,
      status: statusOf('clicks'),
      message: null,
    })),
  ]
  const read = (id: string) =>
    sources.find(source => source.id === id)?.status === 'ok'
  const clicksRead = statusOf('clicks') === 'ok'
  const complete = !sources.some(
    source => source.kind === 'revenue' && source.status === 'error'
  )
  const ages = Array.from({ length: 56 }, (_, i) => 55 - i)
  const networks = Object.entries(NETWORK_FIGURES).map(([network, of]) => ({
    network,
    days: ages.map(age => {
      const figures = of(age)
      return {
        date: shiftDay(LAST_DAY, -age),
        clicks: clicksRead ? figures.clicks : null,
        commissionPending: read(network) ? figures.commissionPending : null,
        commissionValidated: read(network) ? figures.commissionValidated : null,
        sales: read(network) ? figures.sales : null,
      }
    }),
  }))
  const days: MetriksLiveDay[] = ages.map(age => {
    const of = (pick: (f: Figures) => number | null, ids: string[]) =>
      ids.reduce(
        (total, id) => total + (pick(NETWORK_FIGURES[id]!(age)) ?? 0),
        0
      )
    const revenue = REVENUE.filter(read)
    return {
      date: shiftDay(LAST_DAY, -age),
      visitors: 100,
      visits: 120,
      pageviews: 300,
      clicks: clicksRead
        ? of(f => f.clicks, Object.keys(NETWORK_FIGURES))
        : null,
      commissionPending: complete
        ? cents(of(f => f.commissionPending, revenue))
        : null,
      commissionValidated: complete
        ? cents(of(f => f.commissionValidated, revenue))
        : null,
      sales: complete ? of(f => f.sales, revenue) : null,
      raw: null,
    }
  })
  const window = (start: string, end: string, visitors: number | null) => ({
    start,
    end,
    visitors,
    visits: visitors === null ? null : visitors + 200,
    pageviews: visitors === null ? null : visitors * 3,
    topSources: null,
    topPages: null,
    raw: null,
  })
  return {
    generatedAt: '2026-12-21T07:00:00Z',
    zone: 'Europe/Paris',
    firstDay: shiftDay(LAST_DAY, -55),
    lastDay: LAST_DAY,
    sources,
    days,
    networks,
    windows: {
      '1d': window(LAST_DAY, LAST_DAY, 100),
      prev1d: window('2026-12-19', '2026-12-19', 80),
      '7d': {
        ...window('2026-12-14', LAST_DAY, 1078),
        topSources: [
          { key: 'Google', visitors: 600, visits: 700, pageviews: 2000 },
        ],
        topPages: [
          { key: '/televiseurs', visitors: 300, visits: 320, pageviews: 900 },
        ],
      },
      prev7d: window('2026-12-07', '2026-12-13', 678),
      '28d': window('2026-11-23', LAST_DAY, 5900),
      prev28d: window('2026-10-26', '2026-11-22', 3000),
    },
    merchantDays: [],
    sales: [],
    originClicks: [],
    ...overrides,
  }
}

const overviewCard = (
  response: MetriksLiveResponse,
  period: MetriksPeriod,
  id: string
) => buildOverviewCards(response, period).find(card => card.id === id)

const row = (table: ReturnType<typeof buildNetworkTable>, id: string) => {
  const found = table.rows.find(candidate => candidate.id === id)
  if (!found) throw new Error(`no row ${id}`)
  return found
}

describe('buildNetworkTable', () => {
  it.each(METRIKS_PERIODS)(
    'gives the same total as the overview cards over %s',
    period => {
      const response = live()
      const { total, excluded } = buildNetworkTable(response, period)
      const commissions = overviewCard(response, period, 'commissions')
      const clicks = overviewCard(response, period, 'clicks')
      expect(excluded).toEqual([])
      expect(total.generated).not.toBeNull()
      expect(total.generated).toBe(commissions?.value)
      expect(total.validated).toBe(commissions?.details.validated)
      expect(total.previousGenerated).toBe(commissions?.previous)
      expect(total.sales).toBe(overviewCard(response, period, 'sales')?.value)
      expect(total.clicks).toBe(clicks?.value)
      expect(total.revenuePerClick).toBe(clicks?.details.revenuePerClick)
      // The rows add up to the total (to the cent: api rounds days and networks apart).
      const rows = buildNetworkTable(response, period).rows
      expect(rows.reduce((sum, r) => sum + (r.generated ?? 0), 0)).toBeCloseTo(
        total.generated ?? Number.NaN,
        2
      )
      expect(rows.reduce((sum, r) => sum + (r.clicks ?? 0), 0)).toBe(
        total.clicks
      )
    }
  )

  it('sums each network over the period and orders the rows as the maquette', () => {
    const table = buildNetworkTable(live(), '28j')
    expect(table.rows.map(r => [r.id, r.kind])).toEqual([
      ['awin', 'revenue'],
      ['effiliation', 'revenue'],
      ['kwanko', 'revenue'],
      ['tradetracker', 'revenue'],
      ['timeone', 'activating'],
      ['amazon', 'clicksOnly'],
      [MERGED_ROW_ID, 'clicksOnly'],
    ])
    const awin = row(table, 'awin')
    expect(awin.generated).toBeCloseTo(28 * 1.26, 2)
    expect(awin.validated).toBeCloseTo(28 * 0.07, 2)
    expect(awin.sales).toBe(10)
    expect(awin.clicks).toBe(28 * 12)
    expect(awin.revenuePerClick).toBeCloseTo(1.26 / 12)
    expect(awin.previousGenerated).toBeCloseTo(28 * 1.54, 2)
    // A real 0 stays 0.
    expect(row(table, 'tradetracker').generated).toBe(0)
  })

  it('shows TimeOne, Amazon and Materiel.net with the others without revenue, never as 0', () => {
    const table = buildNetworkTable(live(), '7j')
    const timeone = row(table, 'timeone')
    expect(timeone.generated).toBeNull()
    expect(timeone.clicks).toBeNull()
    const amazon = row(table, 'amazon')
    expect(amazon.clicks).toBe(21)
    expect(amazon.generated).toBeNull()
    // Materiel.net disabled: merged with the other networks, clicks only.
    const merged = row(table, MERGED_ROW_ID)
    expect(merged.clicks).toBe(14)
    expect(merged.generated).toBeNull()
    expect(table.rows.some(r => r.id === 'materielnet')).toBe(false)
  })

  it('gives Materiel.net its own revenue row once read, inside the total', () => {
    const table = buildNetworkTable(live({ materielnet: 'ok' }), '7j')
    expect(row(table, 'materielnet').kind).toBe('revenue')
    expect(row(table, 'other').kind).toBe('clicksOnly')
    expect(table.rows.some(r => r.id === MERGED_ROW_ID)).toBe(false)
  })

  it('reads a network in error as unavailable, out of the total, never 0', () => {
    const response = live({ awin: 'error' })
    // The overview card is unavailable: api has no daily revenue while a network is in error.
    expect(overviewCard(response, '7j', 'commissions')?.value).toBeNull()

    const table = buildNetworkTable(response, '7j')
    const awin = row(table, 'awin')
    expect(awin.kind).toBe('error')
    expect(awin.generated).toBeNull()
    expect(awin.sales).toBeNull()
    // Its clicks come from the click index, still read.
    expect(awin.clicks).toBe(84)
    expect(table.excluded).toEqual(['awin'])

    const others = ['effiliation', 'kwanko', 'tradetracker'].map(id =>
      row(table, id)
    )
    const sum = (pick: (r: (typeof others)[number]) => number | null) =>
      cents(others.reduce((total, r) => total + (pick(r) ?? 0), 0))
    expect(table.total.generated).toBe(sum(r => r.generated))
    expect(table.total.validated).toBe(sum(r => r.validated))
    expect(table.total.sales).toBe(sum(r => r.sales))
    expect(table.total.previousGenerated).toBe(sum(r => r.previousGenerated))
    // Clicks of the total without Awin's.
    expect(table.total.clicks).toBe(7 * 20 - 84)
    expect(table.total.revenuePerClick).toBeCloseTo(
      (table.total.generated ?? 0) / (7 * 20 - 84)
    )
  })

  it('gives no revenue total, never 0, when no revenue network is read', () => {
    const table = buildNetworkTable(live(ALL_REVENUE_IN_ERROR), '7j')
    expect(table.excluded).toEqual([
      'awin',
      'effiliation',
      'kwanko',
      'tradetracker',
    ])
    expect(table.total.generated).toBeNull()
    expect(table.total.validated).toBeNull()
    expect(table.total.sales).toBeNull()
    expect(table.total.previousGenerated).toBeNull()
    expect(table.total.revenuePerClick).toBeNull()
    // Clicks still read: those of the rows left (Amazon 21, Materiel.net and others 14).
    expect(table.total.clicks).toBe(35)
  })

  it('reads the fallback response of api, every source in error, as unavailable', () => {
    const table = buildNetworkTable(
      live({ ...ALL_REVENUE_IN_ERROR, clicks: 'error' }),
      '28j'
    )
    expect(Object.values(table.total).every(value => value === null)).toBe(true)
    expect(table.rows.every(r => r.generated === null)).toBe(true)
    expect(table.clicksFailed).toBe(true)
  })

  it('reads unavailable clicks when the outbound clicks are in error', () => {
    const table = buildNetworkTable(live({ clicks: 'error' }), '7j')
    expect(table.clicksFailed).toBe(true)
    expect(table.total.clicks).toBeNull()
    expect(row(table, 'amazon').clicks).toBeNull()
    expect(table.total.generated).not.toBeNull()
  })

  it('lists a network api adds without knowing its name', () => {
    const response = live()
    response.sources.push({
      id: 'newnet',
      kind: 'revenue',
      status: 'ok',
      message: null,
    })
    const table = buildNetworkTable(response, '7j')
    expect(row(table, 'newnet').kind).toBe('revenue')
    expect(row(table, 'newnet').generated).toBeNull()
  })
})

describe('buildRevenueCards', () => {
  it('reuses the overview cards and adds validated, pending and the average commission', () => {
    const response = live()
    const cards = buildRevenueCards(response, '28j')
    expect(cards.map(c => c.id)).toEqual([
      'commissions',
      'validated',
      'pending',
      'sales',
    ])
    const commissions = overviewCard(response, '28j', 'commissions')
    expect(cards[0]).toEqual(commissions)
    const [, validated, pending, sales] = cards
    expect(validated?.value).toBe(commissions?.details.validated)
    expect(validated?.comparable).toBe(false)
    expect(validated?.details.share).toBeCloseTo(
      (commissions?.details.validated ?? 0) / (commissions?.value ?? 1)
    )
    expect(pending?.value).toBe(commissions?.details.pending)
    expect(sales?.value).toBe(overviewCard(response, '28j', 'sales')?.value)
    expect(sales?.details.averageCommission).toBeCloseTo(
      (commissions?.value ?? 0) / (sales?.value ?? 1)
    )
  })

  it('stays unavailable with a network in error', () => {
    const cards = buildRevenueCards(live({ kwanko: 'error' }), '7j')
    expect(cards.every(c => c.value === null)).toBe(true)
    expect(cards[1]?.failedSources).toEqual(['kwanko'])
  })
})

describe('buildMerchantTable', () => {
  const merchantDays = [
    {
      date: LAST_DAY,
      merchant: 'fnac.com',
      network: 'awin',
      clicks: 30,
      commission: 40.1,
      sales: 1,
    },
    {
      date: '2026-12-15',
      merchant: 'fnac.com',
      network: 'awin',
      clicks: 60,
      commission: 22.35,
      sales: 0,
    },
    {
      date: '2026-12-16',
      merchant: 'cdiscount.com',
      network: 'effiliation',
      clicks: 114,
      commission: 5.41,
      sales: 5,
    },
    {
      date: '2026-12-16',
      merchant: 'darty.com',
      network: 'kwanko',
      clicks: 8,
      commission: 0,
      sales: 0,
    },
    {
      date: '2026-12-17',
      merchant: 'boulanger.com',
      network: 'amazon',
      clicks: 4,
      commission: null,
      sales: null,
    },
    // Merchant not matched to its datasource: clicks unknown.
    {
      date: '2026-12-17',
      merchant: 'ubaldi.com',
      network: 'awin',
      clicks: null,
      commission: 3,
      sales: 1,
    },
    // Out of the 7 days.
    {
      date: '2026-12-01',
      merchant: 'fnac.com',
      network: 'awin',
      clicks: 99,
      commission: 99,
      sales: 9,
    },
  ]

  it('adds the days of the period per merchant, best sellers first', () => {
    const table = buildMerchantTable(live({}, { merchantDays }), '7j')
    expect(table?.rows.map(r => r.merchant)).toEqual([
      'fnac.com',
      'cdiscount.com',
      'ubaldi.com',
    ])
    const fnac = table?.rows[0]
    expect(fnac?.commission).toBe(62.45)
    expect(fnac?.sales).toBe(1)
    expect(fnac?.clicks).toBe(90)
    expect(fnac?.conversion).toBeCloseTo(1 / 90)
    expect(table?.rows[2]?.clicks).toBeNull()
    expect(table?.rows[2]?.conversion).toBeNull()
    // darty (no sale) and boulanger (sales not measured) are clicked without a sale measured.
    expect(table?.withoutSale).toBe(2)
  })

  it('keeps the period: yesterday only on « Hier »', () => {
    const table = buildMerchantTable(live({}, { merchantDays }), '1j')
    expect(table?.rows.map(r => r.merchant)).toEqual(['fnac.com'])
    expect(table?.rows[0]?.clicks).toBe(30)
    expect(table?.withoutSale).toBe(0)
  })

  it('names a network in error, whose sales api cannot list', () => {
    // api sends the clicks of a merchant of a network in error, without commission nor sales.
    const withKwankoInError = merchantDays.map(day =>
      day.network === 'kwanko' ? { ...day, commission: null, sales: null } : day
    )
    const table = buildMerchantTable(
      live({ kwanko: 'error' }, { merchantDays: withKwankoInError }),
      '7j'
    )
    expect(table?.excluded).toEqual(['kwanko'])
    expect(table?.unavailable).toBe(false)
    expect(table?.rows.map(r => r.merchant)).toEqual([
      'fnac.com',
      'cdiscount.com',
      'ubaldi.com',
    ])
  })

  it('is unavailable, not « no sale », when no revenue network is read', () => {
    const clicksOnly = merchantDays.map(day => ({
      ...day,
      commission: null,
      sales: null,
    }))
    const table = buildMerchantTable(
      live(ALL_REVENUE_IN_ERROR, { merchantDays: clicksOnly }),
      '7j'
    )
    expect(table?.unavailable).toBe(true)
    expect(table?.excluded).toEqual([
      'awin',
      'effiliation',
      'kwanko',
      'tradetracker',
    ])
    expect(table?.rows).toEqual([])
  })

  it('is unavailable without the merchant list', () => {
    expect(
      buildMerchantTable(live({}, { merchantDays: null }), '7j')
    ).toBeNull()
  })
})

describe('buildOriginTable', () => {
  const sale = (date: string, origin: string | null, commission: number) => ({
    date,
    network: 'awin',
    merchant: 'fnac.com',
    status: 'pending',
    commission,
    origin,
    gtins: [],
  })
  const sales = [
    sale(LAST_DAY, '/televiseurs/123-tv', 20),
    sale('2026-12-18', '/televiseurs/123-tv', 1.1),
    sale('2026-12-18', '/blog/guide-tv', 50),
    sale('2026-12-17', '(none)', 2),
    sale('2026-12-16', null, 100),
    sale('2026-12-15', null, 53.1),
    sale('2026-12-01', '/televiseurs/123-tv', 99),
  ]
  const originClicks = [
    { date: LAST_DAY, origin: '/televiseurs/123-tv', clicks: 10 },
    { date: '2026-12-15', origin: '/televiseurs/123-tv', clicks: 5 },
    { date: '2026-12-15', origin: '/lave-linge/9-ll', clicks: 7 },
    { date: '2026-12-01', origin: '/blog/guide-tv', clicks: 40 },
  ]

  it('groups the sales of the period by page of origin, unattached apart', () => {
    const table = buildOriginTable(live({}, { sales, originClicks }), '7j')
    expect(table?.rows).toEqual([
      { origin: '/televiseurs/123-tv', sales: 2, commission: 21.1, clicks: 15 },
      { origin: '/blog/guide-tv', sales: 1, commission: 50, clicks: 0 },
      { origin: '(none)', sales: 1, commission: 2, clicks: 0 },
    ])
    expect(table?.unattached).toEqual({
      origin: null,
      sales: 2,
      commission: 153.1,
      clicks: null,
    })
    expect(table?.total).toEqual({ sales: 6, commission: 226.2, clicks: 22 })
    expect(table?.withoutSale).toBe(1)
  })

  it.each([
    ['1j', 10],
    ['7j', 22],
    ['28j', 62],
  ] as const)(
    'totals the clicks of every page of origin over %s, with or without a sale',
    (period, clicks) => {
      const withSales = live({}, { sales, originClicks })
      const withoutSales = live({}, { sales: [], originClicks })
      expect(buildOriginTable(withSales, period)?.total.clicks).toBe(clicks)
      const table = buildOriginTable(withoutSales, period)
      expect(table?.rows).toEqual([])
      expect(table?.total).toEqual({ sales: 0, commission: 0, clicks })
    }
  )

  it('gives unknown clicks without the origin clicks, unavailable without the sales', () => {
    const table = buildOriginTable(
      live({}, { sales, originClicks: null }),
      '7j'
    )
    expect(table?.rows[0]?.clicks).toBeNull()
    expect(table?.total.clicks).toBeNull()
    expect(buildOriginTable(live({}, { sales: null }), '7j')).toBeNull()
  })

  it('names a network in error, whose sales are missing from the total', () => {
    const table = buildOriginTable(
      live({ kwanko: 'error' }, { sales, originClicks }),
      '7j'
    )
    expect(table?.excluded).toEqual(['kwanko'])
    expect(table?.unavailable).toBe(false)
    expect(table?.total).toEqual({ sales: 6, commission: 226.2, clicks: 22 })
  })

  it('gives unknown sales and commissions, never 0, when no revenue network is read', () => {
    // api lists the sales of the networks read only: none here.
    const table = buildOriginTable(
      live(ALL_REVENUE_IN_ERROR, { sales: [], originClicks }),
      '7j'
    )
    expect(table?.unavailable).toBe(true)
    expect(table?.rows).toEqual([])
    expect(table?.unattached.sales).toBeNull()
    expect(table?.unattached.commission).toBeNull()
    expect(table?.total.sales).toBeNull()
    expect(table?.total.commission).toBeNull()
  })

  it('keeps an empty unattached row as a real 0', () => {
    const table = buildOriginTable(live(), '1j')
    expect(table?.rows).toEqual([])
    expect(table?.unattached).toEqual({
      origin: null,
      sales: 0,
      commission: 0,
      clicks: null,
    })
  })
})

describe('traffic', () => {
  it('compares visitors, visits and page views of the window with the window before, in %', () => {
    const cards = buildTrafficCards(live(), '7j')
    expect(cards.map(c => [c.id, c.value, c.previous])).toEqual([
      ['visitors', 1078, 678],
      ['visits', 1278, 878],
      ['pageviews', 3234, 2034],
    ])
    expect(cards.every(c => c.deltaKind === 'percent')).toBe(true)
    expect(cards[1]?.delta).toBeCloseTo(400 / 878)
    expect(cards[1]?.details.visitsPerVisitor).toBeCloseTo(1278 / 1078)
    expect(cards[2]?.details.pagesPerVisit).toBeCloseTo(3234 / 1278)
  })

  it('names Plausible instead of 0 when the traffic is unavailable', () => {
    const response = live({}, { windows: {} })
    response.sources[0] = { ...response.sources[0]!, status: 'error' }
    const cards = buildTrafficCards(response, '28j')
    expect(cards.every(c => c.value === null && c.delta === null)).toBe(true)
    expect(cards.every(c => c.failedSources.includes('plausible'))).toBe(true)
    expect(trafficTops(response, '28j')).toEqual({ sources: null, pages: null })
  })

  it('reads the best sources and pages of the period window', () => {
    const tops = trafficTops(live(), '7j')
    expect(tops.sources?.[0]?.key).toBe('Google')
    expect(tops.pages?.[0]?.key).toBe('/televiseurs')
    expect(trafficTops(live(), '28j').pages).toBeNull()
  })
})

describe('sitePath', () => {
  it('links site paths only', () => {
    expect(sitePath('/televiseurs/123-tv')).toBe('/televiseurs/123-tv')
    expect(sitePath('(none)')).toBeNull()
    expect(sitePath('//evil.example')).toBeNull()
    expect(sitePath('javascript:alert(1)')).toBeNull()
    expect(sitePath(null)).toBeNull()
    // Browsers read `/\\host` and `/<tab>/host` as `//host`, another site.
    expect(sitePath('/\\evil.com')).toBeNull()
    expect(sitePath('/\t/evil.com')).toBeNull()
    expect(sitePath('/a b')).toBeNull()
  })
})
