import type { MetriksEventsResponse } from '~~/shared/types/metriks-events'
import { eventError, eventStringParam } from '~/utils/_metriks-events'

/**
 * PageSpeed Insights table of /metriks/technique (GOU-4577), from api `GET /api/metriks/psi`: one event per URL and
 * metric (`psi.<url-id>.<metric>`), lab values always, field values (CrUX p75) when Google has some for the URL.
 * Each column carries its unit once (`LCP (s)`), so a cell is a bare number.
 */
export const PSI_METRICS = [
  'performance',
  'lcp',
  'cls',
  'tbt',
  'field_lcp',
  'field_inp',
  'field_cls',
] as const

export type PsiMetric = (typeof PSI_METRICS)[number]

/** Field metrics: their columns are shown only when one URL has field data. */
export const PSI_FIELD_METRICS: readonly PsiMetric[] = [
  'field_lcp',
  'field_inp',
  'field_cls',
]

/** Conversion of the api value (ms, ratio, percent) to the unit of the column, and its decimals. */
export const PSI_DISPLAY: Record<
  PsiMetric,
  { factor: number; digits: number }
> = {
  performance: { factor: 1, digits: 0 },
  lcp: { factor: 0.001, digits: 1 },
  cls: { factor: 1, digits: 2 },
  tbt: { factor: 1, digits: 0 },
  field_lcp: { factor: 0.001, digits: 1 },
  field_inp: { factor: 1, digits: 0 },
  field_cls: { factor: 1, digits: 2 },
}

export interface PsiRow {
  key: string
  /** Path of the measured URL (`/televiseurs`), the full URL in `url`; the key as is when api sent no URL. */
  path: string
  url: string | null
  values: Record<PsiMetric, number | null>
  /** The measure of this URL failed (message of api). */
  error: string | null
}

export interface PsiTable {
  rows: PsiRow[]
  /** Date of the snapshot (weekly schedule of api). */
  measuredAt: string | null
  /** No snapshot at all (no key, never measured): the whole table is unavailable. */
  snapshotError: string | null
  hasFieldData: boolean
}

const isMetric = (value: string): value is PsiMetric =>
  (PSI_METRICS as readonly string[]).includes(value)

const pathOf = (url: string | null, key: string): string => {
  // A path rebuilt from the key could name a page that was not measured (GOU-4828).
  if (!url) return key
  try {
    return new URL(url).pathname
  } catch {
    return url
  }
}

export const buildPsiTable = (
  response: MetriksEventsResponse | null | undefined
): PsiTable => {
  const rows = new Map<string, PsiRow>()
  let measuredAt: string | null = null
  let snapshotError: string | null = null

  for (const event of response?.events ?? []) {
    if (event.id === 'psi.snapshot') {
      snapshotError = eventError(event) ?? snapshotError
      continue
    }
    const [prefix, key, metric] = event.id.split('.')
    if (prefix !== 'psi' || !key || !metric || !isMetric(metric)) continue

    let row = rows.get(key)
    if (!row) {
      row = {
        key,
        path: pathOf(event.url ?? null, key),
        url: event.url ?? null,
        values: Object.fromEntries(
          PSI_METRICS.map(name => [name, null])
        ) as PsiRow['values'],
        error: null,
      }
      rows.set(key, row)
    }
    if (event.status === 'error') {
      // A failed URL has one event, its performance score; another metric in error leaves its own cell empty.
      if (metric === 'performance') row.error = event.errorMessage ?? ''
      continue
    }
    if (typeof event.value === 'number') {
      const { factor } = PSI_DISPLAY[metric]
      row.values[metric] = event.value * factor
    }
    measuredAt = eventStringParam(event, 'measuredAt') ?? measuredAt
  }

  const list = [...rows.values()]
  return {
    rows: list,
    measuredAt,
    snapshotError,
    hasFieldData: list.some(row =>
      PSI_FIELD_METRICS.some(metric => row.values[metric] !== null)
    ),
  }
}
