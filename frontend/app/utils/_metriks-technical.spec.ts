import { describe, expect, it } from 'vitest'
import type { MetriksEvent } from '~~/shared/types/metriks-events'
import { buildPsiTable } from './_metriks-technical'

// Shapes of api PageSpeedInsightsService#parse and #error (GOU-2703).
const MEASURED_AT = '2026-12-21T03:15:00Z'

const psi = (
  key: string,
  metric: string,
  value: number,
  unit: string
): MetriksEvent => ({
  id: `psi.${key}.${metric}`,
  name: `${metric} https://nudger.fr/${key}`,
  value,
  unit,
  status: 'ok',
  url: key === 'home' ? 'https://nudger.fr/' : `https://nudger.fr/${key}`,
  params: {
    provider: 'open4goods-api',
    strategy: 'mobile',
    measuredAt: MEASURED_AT,
    fieldData: true,
  },
})

const response = (events: MetriksEvent[]) => ({
  schemaVersion: '2.0',
  events,
})

describe('buildPsiTable', () => {
  it('puts one URL per row, with values in the unit of their column', () => {
    const table = buildPsiTable(
      response([
        psi('home', 'performance', 72, 'percent'),
        psi('home', 'lcp', 2450, 'ms'),
        psi('home', 'cls', 0.05, 'ratio'),
        psi('home', 'tbt', 310, 'ms'),
        psi('home', 'field_inp', 180, 'ms'),
        psi('televiseurs', 'performance', 55, 'percent'),
      ])
    )

    expect(table.measuredAt).toBe(MEASURED_AT)
    expect(table.hasFieldData).toBe(true)
    expect(table.snapshotError).toBeNull()
    expect(table.rows.map(row => row.path)).toEqual(['/', '/televiseurs'])
    expect(table.rows[0]!.values).toMatchObject({
      performance: 72,
      lcp: 2.45,
      cls: 0.05,
      tbt: 310,
      field_inp: 180,
      field_lcp: null,
    })
  })

  it('marks a failed URL and a missing snapshot, never 0', () => {
    const table = buildPsiTable(
      response([
        {
          id: 'psi.blog.performance',
          name: 'PSI /blog',
          value: null,
          unit: 'unknown',
          status: 'error',
          errorMessage: 'PSI API HTTP 500',
        },
      ])
    )
    expect(table.rows[0]).toMatchObject({
      // No URL in the event: the key, not a path rebuilt from it.
      path: 'blog',
      url: null,
      error: 'PSI API HTTP 500',
    })
    expect(table.rows[0]!.values.performance).toBeNull()

    const none = buildPsiTable(
      response([
        {
          id: 'psi.snapshot',
          name: 'Relevé PageSpeed Insights',
          value: null,
          unit: 'unknown',
          status: 'error',
          errorMessage: 'metriks.psi.api-key is not set',
        },
      ])
    )
    expect(none.snapshotError).toBe('metriks.psi.api-key is not set')
    expect(none.rows).toEqual([])
  })

  it('reads the path of a failed URL from the event when it has one', () => {
    const table = buildPsiTable(
      response([
        {
          ...psi('televiseurs', 'performance', 0, 'percent'),
          value: null,
          status: 'error',
          errorMessage: 'PSI API HTTP 500',
        },
      ])
    )
    expect(table.rows[0]).toMatchObject({
      path: '/televiseurs',
      // The page links the row to it (GOU-4836).
      url: 'https://nudger.fr/televiseurs',
      error: 'PSI API HTTP 500',
    })
  })

  it('leaves the cell of another metric in error empty, and the row readable (GOU-4828)', () => {
    const table = buildPsiTable(
      response([
        psi('home', 'performance', 72, 'percent'),
        {
          ...psi('home', 'lcp', 0, 'ms'),
          value: null,
          status: 'error',
          errorMessage: 'metric absent from the PSI response',
        },
      ])
    )
    expect(table.rows).toHaveLength(1)
    expect(table.rows[0]!.error).toBeNull()
    expect(table.rows[0]!.values).toMatchObject({ performance: 72, lcp: null })
  })
})
