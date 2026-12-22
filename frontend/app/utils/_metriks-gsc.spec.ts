import { createI18n } from 'vue-i18n'
import { describe, expect, it } from 'vitest'
import type { MetriksEvent } from '~~/shared/types/metriks-events'
import enUS from '../../i18n/locales/en-US.json'
import frFR from '../../i18n/locales/fr-FR.json'
import { pluralChoice } from './_metriks-format'
import {
  buildGscTemplates,
  buildGscView,
  gscChangeIsGood,
  gscDelta,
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

describe('changes of the totals (GOU-4828)', () => {
  const i18n = createI18n({
    legacy: false,
    locale: 'fr-FR',
    messages: { 'fr-FR': frFR, 'en-US': enUS },
  })
  const textIn = (locale: 'fr-FR' | 'en-US') => {
    // createI18n types the locale as the one it was created with.
    i18n.global.locale.value = locale as 'fr-FR'
    return i18n.global.t
  }
  const position = (difference: number) => ({
    key: 'position' as const,
    value: difference,
    previous: 0,
    error: null,
  })
  const placesText = (difference: number, locale: 'fr-FR' | 'en-US') => {
    const delta = gscDelta(position(difference), locale)!
    return String(
      textIn(locale)(
        'metriks.searchConsole.delta.position',
        { value: delta.value },
        delta.choice
      )
    ).replace('−', '-')
  }

  it.each([
    [-0.4, '-0,4 place', '-0.4 places'],
    [0, '0 place', '0 places'],
    [1, '+1 place', '+1 place'],
    [-1, '-1 place', '-1 place'],
    [1.5, '+1,5 place', '+1.5 places'],
    // Written « 2 »: the plural follows the number shown.
    [-1.96, '-2 places', '-2 places'],
    [2, '+2 places', '+2 places'],
  ])('writes a change of %s place in both languages', (value, fr, en) => {
    expect(placesText(value, 'fr-FR')).toBe(fr)
    expect(placesText(value, 'en-US')).toBe(en)
  })

  it.each([
    [0, '0 jour de retard', '0 days late'],
    [1, '1 jour de retard', '1 day late'],
    [3, '3 jours de retard', '3 days late'],
  ])('writes a delay of %s day in both languages', (days, fr, en) => {
    const lag = (locale: 'fr-FR' | 'en-US') =>
      textIn(locale)(
        'metriks.searchConsole.lag',
        { days },
        pluralChoice(days, locale)
      )
    expect(lag('fr-FR')).toContain(fr)
    expect(lag('en-US')).toContain(en)
  })

  it.each([0.04, -0.04, 0])(
    'is neutral, without sign, when a change of %s place reads 0',
    difference => {
      expect(gscDelta(position(difference), 'fr-FR')).toEqual({
        value: '0',
        choice: 1,
        tone: 'neutral',
      })
    }
  )

  it('keeps its tone from 0.05 place, a lower position being good news', () => {
    expect(gscDelta(position(-0.06), 'fr-FR')?.tone).toBe('up')
    expect(gscDelta(position(0.06), 'fr-FR')?.tone).toBe('down')
  })

  it('writes clicks in %, and nothing without a previous value', () => {
    const clicks = { key: 'clicks' as const, value: 114, error: null }
    expect(gscDelta({ ...clicks, previous: 100 }, 'en-US')).toMatchObject({
      value: '+14%',
      tone: 'up',
    })
    expect(gscDelta({ ...clicks, previous: null }, 'en-US')).toBeNull()
    expect(gscDelta({ ...clicks, previous: 0 }, 'en-US')).toBeNull()
  })

  // Tone and plural follow the percentage shown, not the raw difference (GOU-4836).
  it.each([
    // [value, previous, fr-FR, en-US, tone, choice in French]
    [98_100, 98_100, '0 %', '0%', 'neutral', 1],
    [98_200, 98_100, '0 %', '0%', 'neutral', 1],
    [98_100, 98_200, '0 %', '0%', 'neutral', 1],
    // One click under the rounding limit, then exactly on it.
    [10_049, 10_000, '0 %', '0%', 'neutral', 1],
    [9_951, 10_000, '0 %', '0%', 'neutral', 1],
    [10_050, 10_000, '+1 %', '+1%', 'up', 1],
    [9_950, 10_000, '-1 %', '-1%', 'down', 1],
    [114, 100, '+14 %', '+14%', 'up', 2],
    [80, 100, '-20 %', '-20%', 'down', 2],
    [0, 100, '-100 %', '-100%', 'down', 2],
  ] as const)(
    'reads a change of clicks, impressions and pages from its rounded percentage (%s against %s)',
    (value, previous, fr, en, tone, choice) => {
      for (const key of ['clicks', 'impressions', 'pages'] as const) {
        const total = { key, value, previous, error: null }
        const french = gscDelta(total, 'fr-FR')!
        expect({
          ...french,
          value: french.value.replace(/\s/g, ' ').replace('−', '-'),
        }).toEqual({ value: fr, choice, tone })
        expect(gscDelta(total, 'en-US')).toMatchObject({ value: en, tone })
      }
    }
  )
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

  it('has no row and no error when Search Console answered without template', () => {
    const result = buildGscTemplates(
      seo([ok('seo.gsc.templates.daily', 0, { rows: [] })])
    )
    expect(result.rows).toEqual([])
    expect(result.error).toBeNull()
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
