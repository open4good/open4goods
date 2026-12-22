import { describe, expect, it } from 'vitest'
import type { MetriksEvent } from '~~/shared/types/metriks-events'
import frFR from '../../i18n/locales/fr-FR.json'
import enUS from '../../i18n/locales/en-US.json'
import {
  CSS_FAILURES,
  buildCssView,
  cssFailureKey,
  cssVerdictReadAt,
  cssVerticalLabel,
} from './_metriks-css'

// Shapes of front-api CssMetriksService (GOU-4498, GOU-4497, GOU-4496): French names starting with `CSS : `.
const event = (
  id: string,
  name: string,
  value: number | null,
  params: Record<string, unknown> = {},
  status: 'ok' | 'error' = 'ok',
  errorMessage: string | null = null
): MetriksEvent => ({
  id,
  name: `CSS : ${name}`,
  value,
  unit: 'count',
  status,
  errorMessage,
  params,
  groups: ['css'],
})

const response = (events: MetriksEvent[]) => ({
  schemaVersion: '2.0',
  period: { dateFrom: '2026-12-21', dateTo: '2026-12-21' },
  events,
})

const VERDICT_IDS = [
  'products',
  'approved',
  'pending',
  'disapproved',
  'no_status',
  'approved_per_100',
  'with_issues',
  'quota_usage_max',
]

const eligibility = [
  event('css.eligibility.eligible', 'fiches éligibles', 900, {
    state: 'ok',
    generatedAt: '2026-12-21T03:00:00Z',
    rows: [
      { vertical: 'tv', examined: 1000, eligible: 700, exclusions: {} },
      { vertical: 'oven', examined: 400, eligible: 200, exclusions: {} },
    ],
  }),
  event('css.eligibility.examined', 'fiches examinées', 1400, {
    state: 'ok',
  }),
  event('css.eligibility.excluded.no_image', 'fiches exclues, sans image', 50),
  event(
    'css.eligibility.excluded.invalid_gtin',
    'fiches exclues, GTIN invalide',
    0
  ),
  event(
    'css.eligibility.excluded.no_fresh_offer',
    'fiches exclues, aucune offre fraîche',
    300
  ),
]

const sync = [
  event('css.sync.held', 'fiches détenues par Google', 850, {
    state: 'ok',
    rows: [
      { vertical: 'tv', held: 650 },
      { vertical: 'oven', held: 200 },
    ],
  }),
  event('css.sync.runs_24h', 'passages de synchro (24 h)', 4, {
    state: 'ok',
    lastRunAt: '2026-12-21T06:00:00Z',
  }),
  event('css.sync.aborted_24h', 'passages interrompus ou en échec (24 h)', 1),
  event('css.sync.capped_24h', 'passages plafonnés (24 h)', 0),
]

describe('buildCssView', () => {
  it('joins eligibility and held products per vertical, and sorts the exclusion reasons', () => {
    const view = buildCssView(response([...eligibility, ...sync]))

    expect(view.eligibility.verticals).toEqual([
      { vertical: 'tv', examined: 1000, eligible: 700, held: 650 },
      { vertical: 'oven', examined: 400, eligible: 200, held: 200 },
    ])
    expect(view.eligibility.reasons).toEqual([
      {
        id: 'css.eligibility.excluded.no_fresh_offer',
        reason: 'NO_FRESH_OFFER',
        label: 'aucune offre fraîche',
        count: 300,
      },
      {
        id: 'css.eligibility.excluded.no_image',
        reason: 'NO_IMAGE',
        label: 'sans image',
        count: 50,
      },
    ])
    expect(view.eligibility.generatedAt).toBe('2026-12-21T03:00:00Z')
  })

  it('lists the 24 h runs, aborted ones as a warning', () => {
    const view = buildCssView(response(sync))

    expect(view.sync.lastRunAt).toBe('2026-12-21T06:00:00Z')
    expect(view.sync.error).toBeNull()
    expect(
      view.sync.lines.map(line => [line.label, line.value, line.warning])
    ).toEqual([
      ['fiches détenues par Google', 850, false],
      ['passages de synchro (24 h)', 4, false],
      ['passages interrompus ou en échec (24 h)', 1, true],
      ['passages plafonnés (24 h)', 0, false],
    ])
  })

  it('reads the verdict of Google with its top issues', () => {
    const values: Record<string, number> = {
      products: 850,
      approved: 600,
      pending: 150,
      disapproved: 100,
      no_status: 0,
      approved_per_100: 70.6,
      with_issues: 120,
      quota_usage_max: 3.2,
    }
    const issues = [
      { code: 'image_too_small', attribute: 'image_link', count: 80 },
    ]
    const view = buildCssView(
      response(
        VERDICT_IDS.map(id =>
          event(`css.verdict.${id}`, id, values[id] ?? null, {
            state: 'ok',
            readAt: '2026-12-21T05:00:00Z',
            country: 'FR',
            ...(id === 'with_issues' ? { rows: issues } : {}),
          })
        )
      )
    )

    expect(view.verdict).toMatchObject({
      state: 'ok',
      country: 'FR',
      approved: 600,
      pending: 150,
      disapproved: 100,
      approvedPer100: 70.6,
      quotaMax: 3.2,
      issues,
      error: null,
    })
  })

  it('tells a verdict never read from a verdict that cannot be read, never 0', () => {
    const notRead = buildCssView(
      response(
        VERDICT_IDS.map(id =>
          event(`css.verdict.${id}`, `${id} (aucune lecture)`, null, {
            state: 'no_verdict',
          })
        )
      )
    )
    expect(notRead.verdict).toMatchObject({
      state: 'no_verdict',
      approved: null,
      error: null,
    })

    const failed = buildCssView(
      response(
        VERDICT_IDS.map(id =>
          event(
            `css.verdict.${id}`,
            id,
            null,
            { state: 'failed', failure: 'PERMISSION_DENIED' },
            'error',
            'Dernière lecture du verdict Google CSS en échec'
          )
        )
      )
    )
    expect(failed.verdict).toMatchObject({
      state: 'failed',
      failure: 'PERMISSION_DENIED',
      approved: null,
      error: 'Dernière lecture du verdict Google CSS en échec',
    })

    // front-api before GOU-4496: no verdict event at all.
    expect(buildCssView(response(eligibility)).verdict.state).toBe('absent')
  })

  it('has no cause when the read did not fail, or came without one', () => {
    const verdict = (params: Record<string, unknown>) =>
      buildCssView(
        response([
          event('css.verdict.products', 'x', null, params, 'error', 'y'),
        ])
      ).verdict

    expect(verdict({ state: 'stale' }).failure).toBeNull()
    expect(verdict({ state: 'failed', failure: ' ' }).failure).toBeNull()
  })

  it('marks eligibility and sync unavailable when their files cannot be read', () => {
    const view = buildCssView(
      response([
        event(
          'css.eligibility.eligible',
          'fiches éligibles',
          null,
          { state: 'unreadable' },
          'error',
          "Rapport d'éligibilité CSS illisible"
        ),
        event(
          'css.sync.runs_24h',
          'passages de synchro (24 h)',
          null,
          { state: 'unreadable' },
          'error',
          'Historique de la synchro CSS illisible'
        ),
      ])
    )

    expect(view.eligibility.error).toBe("Rapport d'éligibilité CSS illisible")
    expect(view.eligibility.eligible).toBeNull()
    expect(view.sync.error).toBe('Historique de la synchro CSS illisible')
  })
})

describe('translations of the front-api labels (GOU-4793)', () => {
  const SYNC_IDS = [
    'held',
    'expiring_24h',
    'runs_24h',
    'inserted_24h',
    'renewed_24h',
    'deleted_24h',
    'rejected_24h',
    'aborted_24h',
    'capped_24h',
    'errors_24h',
    'deletes_withheld_24h',
    'offer_deletes_alert_24h',
  ]

  it('reads the reason from params.reason, then from the id', () => {
    const view = buildCssView(
      response([
        event('css.eligibility.excluded.no_image', 'x', 5, {
          reason: 'PLACEHOLDER_IMAGE',
        }),
        event('css.eligibility.excluded.invalid_gtin', 'y', 2),
      ])
    )

    expect(view.eligibility.reasons.map(reason => reason.reason)).toEqual([
      'PLACEHOLDER_IMAGE',
      'INVALID_GTIN',
    ])
  })

  it('warns of the runs with many deletions for the headline offer (GOU-4907)', () => {
    const line = (runs: number) =>
      buildCssView(
        response([event('css.sync.offer_deletes_alert_24h', 'x', runs)])
      ).sync.lines

    expect(line(1)).toMatchObject([{ value: 1, warning: true }])
    expect(line(0)).toMatchObject([{ value: 0, warning: false }])
  })

  it.each([
    ['fr-FR', frFR],
    ['en-US', enUS],
  ])(
    'has a label per sync line and per exclusion reason in %s',
    (_l, messages) => {
      const css = messages.metriks.googleCss
      expect(Object.keys(css.sync.lines).sort()).toEqual([...SYNC_IDS].sort())
      expect(Object.keys(css.eligibility.excluded)).toHaveLength(17)
      expect(Object.values(css.sync.lines).every(Boolean)).toBe(true)
    }
  )

  // Causes of front-api CssVerdictService: gRPC status of Google, or the class of any exception.
  it.each([
    ['fr-FR', frFR],
    ['en-US', enUS],
  ])('has a text per cause of a failed read in %s', (_l, messages) => {
    const { failures } = messages.metriks.googleCss.verdict
    expect(Object.keys(failures)).toEqual([...CSS_FAILURES, 'other'])
    expect(Object.values(failures).every(Boolean)).toBe(true)
  })

  it('reads a cause without text of its own as an unexpected error', () => {
    const base = 'metriks.googleCss.verdict.failures'
    expect(cssFailureKey('PERMISSION_DENIED')).toBe(`${base}.PERMISSION_DENIED`)
    expect(cssFailureKey('UncheckedIOException')).toBe(`${base}.other`)
    expect(cssFailureKey('DATA_LOSS')).toBe(`${base}.other`)
  })

  it('starts the French exclusion reasons with a capital', () => {
    for (const label of Object.values(
      frFR.metriks.googleCss.eligibility.excluded
    )) {
      expect(label).toMatch(/^\p{Lu}/u)
    }
  })

  it('keeps the same reasons in both languages', () => {
    expect(Object.keys(enUS.metriks.googleCss.eligibility.excluded)).toEqual(
      Object.keys(frFR.metriks.googleCss.eligibility.excluded)
    )
  })
})

describe('cssVerdictReadAt (GOU-4836)', () => {
  const readAt = '2026-12-21T05:00:00Z'
  const verdict = (
    status: 'ok' | 'error',
    errorMessage: string | null,
    params: Record<string, unknown> = { readAt }
  ) =>
    buildCssView(
      response([
        event('css.verdict.products', 'x', 850, params, status, errorMessage),
      ])
    ).verdict

  it('dates the verdict that was read', () => {
    expect(cssVerdictReadAt(verdict('ok', null))).toBe(readAt)
    expect(cssVerdictReadAt(verdict('ok', null, {}))).toBeNull()
  })

  it('leaves the failure message alone, even when api sent a date', () => {
    expect(cssVerdictReadAt(verdict('error', 'Lecture en échec'))).toBeNull()
    // An error without message is still an error.
    expect(cssVerdictReadAt(verdict('error', null))).toBeNull()
  })
})

describe('cssVerticalLabel (GOU-4828)', () => {
  const categories = [
    { id: 'tv', verticalHomeTitle: ' Téléviseurs ' },
    { id: 'oven', verticalHomeTitle: '' },
  ]

  it('names a vertical like the categories of the site, its id as fallback', () => {
    expect(cssVerticalLabel('tv', categories)).toBe('Téléviseurs')
    expect(cssVerticalLabel('oven', categories)).toBe('oven')
    expect(cssVerticalLabel('laptop', categories)).toBe('laptop')
    expect(cssVerticalLabel('tv', [])).toBe('tv')
  })
})
