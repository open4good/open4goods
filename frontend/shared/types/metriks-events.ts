/**
 * Metriks schema 2.0 responses of api (`/api/metriks/seo`, `seo-templates`, `functional`, `system`, `psi`) and
 * front-api (`/api/metriks/css`), relayed as is by the Nuxt routes of the same name (GOU-4577). Neither endpoint is
 * in the generated `front` client, so the contract is written here. A measure in error has `status: 'error'` and
 * a `null` value, never 0; `params` carries the windows, the previous values and the `rows` of a table.
 */
export interface MetriksEvent {
  id: string
  name: string
  description?: string | null
  value: number | null
  unit?: string | null
  status: 'ok' | 'error'
  errorMessage?: string | null
  url?: string | null
  params?: Record<string, unknown> | null
  groups?: string[] | null
  tags?: string[] | null
}

export interface MetriksEventsResponse {
  schemaVersion: string
  /** Day of the collect (`YYYY-MM-DD`); api computes the Search Console windows from it. */
  period?: { dateFrom?: string | null; dateTo?: string | null } | null
  events: MetriksEvent[]
}

/** Sources of the /metriks sub-pages, one Nuxt route each (`/api/metriks/<id>`). */
export const METRIKS_EVENT_SOURCES = {
  seo: { upstream: 'api', path: '/api/metriks/seo' },
  'seo-templates': { upstream: 'api', path: '/api/metriks/seo-templates' },
  functional: { upstream: 'api', path: '/api/metriks/functional' },
  system: { upstream: 'api', path: '/api/metriks/system' },
  psi: { upstream: 'api', path: '/api/metriks/psi' },
  css: { upstream: 'front-api', path: '/api/metriks/css' },
} as const

export type MetriksEventSource = keyof typeof METRIKS_EVENT_SOURCES
