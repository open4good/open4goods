import { describe, expect, it } from 'vitest'
import type { MetriksEvent } from '~~/shared/types/metriks-events'
import {
  buildGscTemplates,
  buildGscView,
  gscChangeIsGood,
  shortPageUrl,
  topClicksDelta,
} from './_metriks-gsc'

// Shapes of api MetriksController#getSeoMetrics and #getSeoTemplateMetrics (GOU-1075, GOU-2580).
const WINDOW = {
  provider: 'open4goods-api',
  windowStartDate: '2026-11-21',
  windowEndDate: '2026-12-18',
  previousWindowStartDate: '2026-10-24',
  previousWindowEndDate: '2026-11-20',
}

const ok = (
  id: string,
  value: number,
  params: Record<string, unknown> = {}
): MetriksEvent => ({
  id,
  name: id,
  value,
  unit: 'count',
  status: 'ok',
  params: { ...WINDOW, ...params },
})

const error = (id: string, message: string): MetriksEvent => ({
  id,
  name: id,
  value: null,
  unit: 'count',
  status: 'error',
  errorMessage: message,
  params: { provider: 'open4goods-api' },
})

const seo = (events: MetriksEvent[]) => ({
  schemaVersion: '2.0',
  period: { dateFrom: '2026-12-21', dateTo: '2026-12-21' },
  events,
})

describe('buildGscView', () => {
  it('reads the totals with their previous values, the windows and the lag of Search Console', () => {
    const view = buildGscView(
      seo([
        ok('seo.gsc.clicks', 568, { previousValue: 526 }),
        ok('seo.gsc.ctr', 1.23, { previousValue: 1.5 }),
        ok('seo.gsc.position', 18.4, { previousValue: 20.1 }),
        error('seo.gsc.impressions', 'quota exceeded'),
      ])
    )

    expect(view.totals.find(total => total.key === 'clicks')).toEqual({
      key: 'clicks',
      value: 568,
      previous: 526,
      error: null,
    })
    // A measure in error is null, never 0; a measure the response lacks is in error too.
    expect(view.totals.find(total => total.key === 'impressions')).toEqual({
      key: 'impressions',
      value: null,
      previous: null,
      error: 'quota exceeded',
    })
    expect(view.totals.find(total => total.key === 'pages')?.error).toBe('')
    expect(view.window).toEqual({
      start: '2026-11-21',
      end: '2026-12-18',
      previousStart: '2026-10-24',
      previousEnd: '2026-11-20',
      lagDays: 3,
    })
  })

  it('keeps the tops and the daily series, and marks a failed top', () => {
    const daily = [
      {
        date: '2026-11-20',
        clicks: 10,
        impressions: 400,
        window: 'previous',
      },
      { date: '2026-11-21', clicks: 12, impressions: 410, window: 'current' },
    ]
    const top = {
      rank: 1,
      key: 'https://nudger.fr/televiseurs/123456-tv',
      clicks: 40,
      impressions: 900,
      ctr: 4.44,
      position: 6.2,
      previousClicks: null,
      previousImpressions: null,
      previousPosition: null,
    }
    const view = buildGscView(
      seo([
        ok('seo.gsc.daily', 2, { rows: daily }),
        ok('seo.gsc.top_pages', 1, { rows: [top] }),
        error('seo.gsc.top_queries', 'HTTP 500'),
      ])
    )

    expect(view.daily).toEqual({ rows: daily, error: null })
    expect(view.tops.pages).toEqual({ rows: [top], error: null })
    expect(view.tops.queries).toEqual({ rows: [], error: 'HTTP 500' })
  })

  it('has no window when every total failed', () => {
    const view = buildGscView(seo([error('seo.gsc.clicks', 'no credential')]))
    expect(view.window).toBeNull()
  })
})

describe('gscChangeIsGood', () => {
  it('reads a lower position as good news', () => {
    expect(gscChangeIsGood('position', -1.7)).toBe(true)
    expect(gscChangeIsGood('clicks', -3)).toBe(false)
    expect(gscChangeIsGood('ctr', 0.2)).toBe(true)
  })
})

describe('topClicksDelta', () => {
  const row = {
    rank: 1,
    key: '/x',
    clicks: 40,
    impressions: 900,
    ctr: 4,
    position: 6,
    previousClicks: 30,
    previousPosition: 5,
  }

  it('subtracts the previous clicks, or takes the delta of a losing top', () => {
    expect(topClicksDelta(row)).toBe(10)
    expect(topClicksDelta({ ...row, clicksDelta: -7 })).toBe(-7)
  })

  it('is null, never NaN, when the previous value is null or missing', () => {
    expect(topClicksDelta({ ...row, previousClicks: null })).toBeNull()
    const missing: Partial<typeof row> = { ...row }
    delete missing.previousClicks
    expect(topClicksDelta(missing as typeof row)).toBeNull()
  })
})

describe('shortPageUrl', () => {
  it('keeps the path of a page and leaves anything else unchanged', () => {
    expect(shortPageUrl('https://nudger.fr/blog/quelle-taille-tv?x=1')).toBe(
      '/blog/quelle-taille-tv?x=1'
    )
    expect(shortPageUrl('https://nudger.fr/')).toBe('/')
    expect(shortPageUrl('not a url')).toBe('not a url')
  })
})

describe('buildGscTemplates', () => {
  const template = (
    id: string,
    impressions: number,
    baseline: number,
    alert: boolean
  ): MetriksEvent[] => [
    ok(`seo.gsc.template.${id}.impressions_7d`, impressions, {
      template: id,
      alert,
      lossRatio: alert ? 0.62 : 0.1,
      previousValue: baseline,
    }),
    ok(`seo.gsc.template.${id}.clicks_7d`, 12, {
      template: id,
      previousValue: 14.5,
    }),
  ]

  it('lists the templates in the order of api, with their baseline and alert', () => {
    const result = buildGscTemplates(
      seo([
        ok('seo.gsc.templates.daily', 0, { rows: [] }),
        ...template('blog', 380, 1000, true),
        ...template('fiche', 5000, 4800, false),
        ok('seo.gsc.template.alerts', 1, {
          windowStartDate: '2026-11-14',
          windowEndDate: '2026-12-18',
        }),
      ])
    )

    expect(result.error).toBeNull()
    expect(result.start).toBe('2026-11-14')
    expect(result.rows.map(row => row.template)).toEqual(['fiche', 'blog'])
    expect(result.rows[1]).toEqual({
      template: 'blog',
      impressions: 380,
      baselineImpressions: 1000,
      clicks: 12,
      baselineClicks: 14.5,
      alert: true,
      lossRatio: 0.62,
    })
  })

  it('is unavailable when Search Console failed', () => {
    const result = buildGscTemplates(
      seo([error('seo.gsc.templates.daily', 'HTTP 403')])
    )
    expect(result).toEqual({
      rows: [],
      start: null,
      end: null,
      error: 'HTTP 403',
    })
  })
})
