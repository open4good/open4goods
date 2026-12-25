import { describe, expect, it } from 'vitest'

import type {
  MetriksLiveDay,
  MetriksLiveResponse,
  MetriksLiveSource,
  MetriksLiveWindow,
} from '~~/shared/types/metriks-live'
import {
  buildOverviewCards,
  dailySeries,
  excludedVisits,
  failedSourcesOfMeasure,
  parseMetriksPeriod,
  periodSpans,
  relativeChange,
  shiftDay,
  sumOverSpan,
} from '~/utils/_metriks-overview'
import {
  formatCount,
  formatDelta,
  formatMoney,
  formatShare,
  minutesSince,
} from '~/utils/_metriks-format'

const LAST_DAY = '2026-12-20'

const OK_SOURCES: MetriksLiveSource[] = [
  { id: 'plausible', kind: 'traffic', status: 'ok', message: null },
  { id: 'clicks', kind: 'clicks', status: 'ok', message: null },
  { id: 'awin', kind: 'revenue', status: 'ok', message: null },
  {
    id: 'timeone',
    kind: 'revenue',
    status: 'disabled',
    message: 'Réseau non activé',
  },
  { id: 'amazon', kind: 'clicks_only', status: 'ok', message: null },
]

/** 56 days ending on LAST_DAY; day `i` (0 = yesterday) gets the figures of `figures(i)`. */
const live = (
  figures: (age: number) => Partial<MetriksLiveDay> = () => ({}),
  overrides: Partial<MetriksLiveResponse> = {}
): MetriksLiveResponse => {
  const days: MetriksLiveDay[] = []
  for (let age = 55; age >= 0; age--) {
    days.push({
      date: shiftDay(LAST_DAY, -age),
      visitors: 100,
      visits: 120,
      pageviews: 300,
      clicks: 10,
      commissionPending: 1,
      commissionValidated: 0.5,
      sales: 0,
      raw: { visitors: 130, visits: 160, pageviews: 340 },
      ...figures(age),
    })
  }
  const window = (start: string, end: string, visitors: number | null) => ({
    start,
    end,
    visitors,
    visits: null,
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
    sources: OK_SOURCES,
    days,
    networks: [],
    windows: {
      '1d': window(LAST_DAY, LAST_DAY, 100),
      prev1d: window('2026-12-19', '2026-12-19', 80),
      '7d': window('2026-12-14', LAST_DAY, 1078),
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

const card = (
  response: MetriksLiveResponse,
  period: '1j' | '7j' | '28j',
  id: string
) => {
  const found = buildOverviewCards(response, period).find(c => c.id === id)
  if (!found) throw new Error(`no card ${id}`)
  return found
}

describe('excluded visits', () => {
  const response = (
    visits: number | null,
    raw: MetriksLiveWindow['raw'] | undefined
  ) => {
    const base = live()
    const window = { ...base.windows['28d']!, visits, raw }
    return {
      ...base,
      windows: { ...base.windows, '28d': window },
    } as MetriksLiveResponse
  }
  const raw = { visitors: 900, visits: 1938, pageviews: 4000 }

  it('is the raw visits minus the counted ones, for the chosen period only', () => {
    expect(excludedVisits(response(1000, raw), '28j')).toBe(938)
    expect(excludedVisits(response(1938, raw), '28j')).toBe(0)
    expect(excludedVisits(response(1000, raw), '7j')).toBeNull()
  })

  it('is unavailable, never 0, when a figure is missing', () => {
    expect(excludedVisits(response(null, raw), '28j')).toBeNull()
    expect(excludedVisits(response(1000, null), '28j')).toBeNull()
    // An api older than the page sends no `raw`.
    expect(excludedVisits(response(1000, undefined), '28j')).toBeNull()
  })
})

describe('metriks period', () => {
  it('reads the period of the URL and defaults to 7 days', () => {
    expect(parseMetriksPeriod('28j')).toBe('28j')
    expect(parseMetriksPeriod(['1j'])).toBe('1j')
    expect(parseMetriksPeriod('latest')).toBe('7j')
    expect(parseMetriksPeriod(undefined)).toBe('7j')
  })

  it('ends every window yesterday and compares with the window just before', () => {
    expect(periodSpans(LAST_DAY, '1j')).toEqual({
      current: { start: LAST_DAY, end: LAST_DAY },
      previous: { start: '2026-12-19', end: '2026-12-19' },
    })
    expect(periodSpans(LAST_DAY, '7j')).toEqual({
      current: { start: '2026-12-14', end: LAST_DAY },
      previous: { start: '2026-12-07', end: '2026-12-13' },
    })
    // Same windows as the api (plan of GOU-4553): 28d = [J−28, J−1], prev28d = [J−56, J−29].
    expect(periodSpans(LAST_DAY, '28j')).toEqual({
      current: { start: '2026-11-23', end: LAST_DAY },
      previous: { start: '2026-10-26', end: '2026-11-22' },
    })
  })

  it('crosses month and year boundaries', () => {
    expect(periodSpans('2027-01-03', '7j').current.start).toBe('2026-12-28')
  })
})

describe('sumOverSpan', () => {
  const days = live().days

  it('adds the days of the span only', () => {
    expect(
      sumOverSpan(days, { start: '2026-12-14', end: LAST_DAY }, d => d.clicks)
    ).toBe(70)
  })

  it('is null when one day of the span is null', () => {
    const withHole = live(age => (age === 3 ? { clicks: null } : {})).days
    expect(
      sumOverSpan(
        withHole,
        { start: '2026-12-14', end: LAST_DAY },
        d => d.clicks
      )
    ).toBeNull()
  })

  it('is null when the span is not fully covered by the response', () => {
    expect(
      sumOverSpan(
        days,
        { start: '2026-10-01', end: '2026-10-30' },
        d => d.clicks
      )
    ).toBeNull()
  })

  it('keeps a real 0', () => {
    expect(
      sumOverSpan(days, { start: '2026-12-14', end: LAST_DAY }, d => d.sales)
    ).toBe(0)
  })
})

describe('buildOverviewCards', () => {
  it('sums commissions générées (pending + validated) and gives the change in euros', () => {
    // 28 days: 1.5 €/day; the 28 days before: 0.5 €/day.
    const response = live(age =>
      age >= 28 ? { commissionPending: 0.25, commissionValidated: 0.25 } : {}
    )
    const commissions = card(response, '28j', 'commissions')
    expect(commissions.value).toBeCloseTo(42)
    expect(commissions.previous).toBeCloseTo(14)
    expect(commissions.delta).toBeCloseTo(28)
    expect(commissions.deltaKind).toBe('money')
    expect(commissions.details.validated).toBeCloseTo(14)
    expect(commissions.details.pending).toBeCloseTo(28)
    expect(commissions.provisional).toBe(false)
  })

  it('gives the change of sales in units and the click to sale conversion', () => {
    const response = live(age =>
      age === 0 ? { sales: 2 } : age === 9 ? { sales: 3 } : {}
    )
    const sales = card(response, '7j', 'sales')
    expect(sales.value).toBe(2)
    expect(sales.previous).toBe(3)
    expect(sales.delta).toBe(-1)
    expect(sales.deltaKind).toBe('count')
    expect(sales.details.conversion).toBeCloseTo(2 / 70)
  })

  it('gives the change of clicks and visitors in percent', () => {
    const response = live(age => (age >= 7 && age < 14 ? { clicks: 20 } : {}))
    const clicks = card(response, '7j', 'clicks')
    expect(clicks.value).toBe(70)
    expect(clicks.previous).toBe(140)
    expect(clicks.delta).toBeCloseTo(-0.5)
    expect(clicks.deltaKind).toBe('percent')
    expect(clicks.details.revenuePerClick).toBeCloseTo(10.5 / 70)

    const visitors = card(response, '7j', 'visitors')
    // Unique visitors come from the window aggregate, not from the sum of the days (700).
    expect(visitors.value).toBe(1078)
    expect(visitors.previous).toBe(678)
    expect(visitors.delta).toBeCloseTo(400 / 678)
    expect(visitors.details.pageviews).toBe(3234)
    expect(visitors.details.clicksPerVisitor).toBeCloseTo(70 / 1078)
  })

  it('compares yesterday with the day before and marks revenue figures provisional', () => {
    const response = live(age => (age === 0 ? { sales: 1 } : {}))
    const cards = buildOverviewCards(response, '1j')
    const sales = cards.find(c => c.id === 'sales')
    expect(sales?.value).toBe(1)
    expect(sales?.previous).toBe(0)
    expect(sales?.delta).toBe(1)
    expect(cards.filter(c => c.provisional).map(c => c.id)).toEqual([
      'commissions',
      'sales',
    ])
    expect(cards.find(c => c.id === 'visitors')?.value).toBe(100)
    expect(cards.find(c => c.id === 'visitors')?.previous).toBe(80)
  })

  it('names the failing networks instead of showing 0 for the revenue', () => {
    const sources: MetriksLiveSource[] = [
      ...OK_SOURCES.filter(s => s.id !== 'awin'),
      {
        id: 'awin',
        kind: 'revenue',
        status: 'error',
        message: 'Credential manquant',
      },
      {
        id: 'kwanko',
        kind: 'revenue',
        status: 'error',
        message: 'délai dépassé (30 s)',
      },
    ]
    const response = live(
      () => ({
        commissionPending: null,
        commissionValidated: null,
        sales: null,
      }),
      { sources }
    )
    for (const id of ['commissions', 'sales']) {
      const revenue = card(response, '7j', id)
      expect(revenue.value).toBeNull()
      expect(revenue.delta).toBeNull()
      expect(revenue.failedSources).toEqual(['awin', 'kwanko'])
    }
    // A disabled network is not in error.
    expect(card(response, '7j', 'commissions').failedSources).not.toContain(
      'timeone'
    )
    // Clicks still read: their card stays available, the revenue per click is not.
    const clicks = card(response, '7j', 'clicks')
    expect(clicks.value).toBe(70)
    expect(clicks.failedSources).toEqual([])
    expect(clicks.details.revenuePerClick).toBeNull()
  })

  it('names Plausible when the traffic is unavailable', () => {
    const response = live(
      () => ({ visitors: null, visits: null, pageviews: null }),
      {
        sources: OK_SOURCES.map(s =>
          s.id === 'plausible'
            ? { ...s, status: 'error', message: 'HTTP 401' }
            : s
        ),
        windows: {},
      }
    )
    const visitors = card(response, '28j', 'visitors')
    expect(visitors.value).toBeNull()
    expect(visitors.previous).toBeNull()
    expect(visitors.failedSources).toEqual(['plausible'])
    expect(visitors.details.clicksPerVisitor).toBeNull()
    expect(failedSourcesOfMeasure(response, 'visitors')).toEqual(['plausible'])
    expect(failedSourcesOfMeasure(response, 'clicks')).toEqual([])
  })

  it('gives no percent change against a previous 0', () => {
    expect(relativeChange(5, 0)).toBeNull()
    expect(relativeChange(0, 0)).toBeNull()
    expect(relativeChange(null, 3)).toBeNull()
    expect(relativeChange(3, 2)).toBeCloseTo(0.5)
  })
})

describe('dailySeries', () => {
  it('covers the days of the period', () => {
    const points = dailySeries(live(), '28j', 'visitors')
    expect(points).toHaveLength(28)
    expect(points[0]?.date).toBe('2026-11-23')
    expect(points.at(-1)?.date).toBe(LAST_DAY)
    expect(points.every(p => p.highlighted)).toBe(true)
  })

  it('shows the week ending yesterday on « Hier », yesterday highlighted', () => {
    const points = dailySeries(live(), '1j', 'commissions')
    expect(points).toHaveLength(7)
    expect(points.filter(p => p.highlighted).map(p => p.date)).toEqual([
      LAST_DAY,
    ])
    expect(points[0]?.value).toBeCloseTo(1.5)
  })

  it('keeps null days as null', () => {
    const points = dailySeries(
      live(age => (age === 1 ? { clicks: null } : {})),
      '7j',
      'clicks'
    )
    expect(points.at(-2)?.value).toBeNull()
    expect(points.at(-1)?.value).toBe(10)
  })
})

describe('metriks formats', () => {
  // Intl writes French numbers with narrow no-break spaces: compare on plain spaces.
  const plain = (text: string) => text.replace(/[\u202f\u00a0]/g, ' ')

  it('writes numbers the French way', () => {
    expect(plain(formatMoney(220.96, 'fr-FR'))).toBe('220,96 €')
    expect(plain(formatCount(1078, 'fr-FR'))).toBe('1 078')
    expect(plain(formatCount(12_345, 'fr-FR'))).toBe('12,3 k')
    expect(plain(formatShare(0.019, 'fr-FR'))).toBe('1,9 %')
  })

  it('signs the changes', () => {
    expect(plain(formatDelta(165.36, 'money', 'fr-FR'))).toBe('+165 €')
    expect(plain(formatDelta(-82.4, 'money', 'fr-FR'))).toMatch(/^[-−]82 €$/)
    expect(plain(formatDelta(0.4, 'money', 'fr-FR'))).toBe('+0,40 €')
    // Cents under 10 € before rounding, none from 10 €.
    expect(plain(formatDelta(9.999, 'money', 'fr-FR'))).toBe('+10,00 €')
    expect(plain(formatDelta(10, 'money', 'fr-FR'))).toBe('+10 €')
    // The raw value is formatted: 0.145 * 100 is 14.499… in floating point.
    expect(plain(formatDelta(0.145, 'money', 'fr-FR'))).toBe('+0,15 €')
    expect(plain(formatDelta(0.145, 'percent', 'fr-FR'))).toBe('+15 %')
    expect(plain(formatDelta(9, 'count', 'fr-FR'))).toBe('+9')
    expect(plain(formatDelta(0.08, 'percent', 'fr-FR'))).toBe('+8 %')
    expect(plain(formatDelta(0, 'percent', 'fr-FR'))).toBe('0 %')
  })

  it('counts whole minutes since the computation', () => {
    const at = Date.parse('2026-12-21T07:00:00Z')
    expect(minutesSince('2026-12-21T07:00:00Z', at + 59_000)).toBe(0)
    expect(minutesSince('2026-12-21T07:00:00Z', at + 12 * 60_000)).toBe(12)
    expect(minutesSince('2026-12-21T07:00:00Z', at - 60_000)).toBe(0)
  })
})
