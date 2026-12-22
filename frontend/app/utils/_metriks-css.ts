import type {
  MetriksEvent,
  MetriksEventsResponse,
} from '~~/shared/types/metriks-events'
import type { VerticalConfigDto } from '~~/shared/api-client'
import {
  eventError,
  eventRows,
  eventStringParam,
  eventValue,
  findEvent,
} from '~/utils/_metriks-events'

/**
 * Google CSS view of /metriks/google-css (GOU-4577), from front-api `GET /api/metriks/css` (GOU-4498, GOU-4497,
 * GOU-4496): eligibility of the last dry run per vertical, synchronisation of the last 24 h and the verdict of
 * Google for France. Totals only, never a GTIN. `params.state` says what an empty value means: a disabled module
 * or a verdict never read is « pas encore lu », a file that cannot be read is « indisponible ».
 */

/** The names of front-api are French and start with `CSS : `; the page already says it is about CSS. */
export const cssLabel = (event: MetriksEvent): string =>
  event.name.replace(/^CSS : /, '')

export interface CssVerticalRow {
  vertical: string
  examined: number | null
  eligible: number | null
  held: number | null
}

export interface CssReason {
  id: string
  /** Enum name of front-api (`params.reason`), the key of the translation. */
  reason: string
  label: string
  count: number
}

export interface CssEligibility {
  state: string | null
  generatedAt: string | null
  eligible: number | null
  examined: number | null
  verticals: CssVerticalRow[]
  /** Exclusion reasons with at least one product, most frequent first. */
  reasons: CssReason[]
  error: string | null
}

export interface CssSyncLine {
  id: string
  label: string
  value: number | null
  /** Aborted, capped or failed runs, products skipped: shown as a warning when above 0. */
  warning: boolean
}

export interface CssSync {
  state: string | null
  lastRunAt: string | null
  lines: CssSyncLine[]
  error: string | null
}

export interface CssIssue {
  code: string
  attribute: string | null
  servability: string | null
  count: number
}

export interface CssVerdict {
  /** `ok`, or why there are no figures: `no_verdict`, `verdict_disabled`, `css_disabled`, `absent` (older front-api). */
  state: string
  readAt: string | null
  country: string | null
  products: number | null
  approved: number | null
  pending: number | null
  disapproved: number | null
  noStatus: number | null
  approvedPer100: number | null
  quotaMax: number | null
  issues: CssIssue[]
  /** Cause of a failed read (`params.failure`), e.g. `PERMISSION_DENIED`; `null` when the read did not fail. */
  failure: string | null
  error: string | null
}

export interface CssView {
  eligibility: CssEligibility
  sync: CssSync
  verdict: CssVerdict
}

const SYNC_IDS = [
  'css.sync.held',
  'css.sync.expiring_24h',
  'css.sync.runs_24h',
  'css.sync.inserted_24h',
  'css.sync.renewed_24h',
  'css.sync.deleted_24h',
  'css.sync.rejected_24h',
  'css.sync.aborted_24h',
  'css.sync.capped_24h',
  'css.sync.errors_24h',
  'css.sync.deletes_withheld_24h',
  'css.sync.offer_deletes_alert_24h',
]

const SYNC_WARNINGS = new Set([
  'css.sync.rejected_24h',
  'css.sync.aborted_24h',
  'css.sync.capped_24h',
  'css.sync.errors_24h',
  'css.sync.deletes_withheld_24h',
  'css.sync.offer_deletes_alert_24h',
])

const stateOf = (event: MetriksEvent | null): string | null =>
  eventStringParam(event, 'state')

const buildEligibility = (
  response: MetriksEventsResponse | null | undefined
): CssEligibility => {
  const eligible = findEvent(response, 'css.eligibility.eligible')
  const examined = findEvent(response, 'css.eligibility.examined')
  const held = findEvent(response, 'css.sync.held')
  const heldByVertical = new Map(
    eventRows<{ vertical: string; held: number }>(held).map(row => [
      row.vertical,
      row.held,
    ])
  )
  const verticals = eventRows<{
    vertical: string
    examined: number
    eligible: number
  }>(eligible).map(row => ({
    vertical: row.vertical,
    examined: row.examined ?? null,
    eligible: row.eligible ?? null,
    held: heldByVertical.get(row.vertical) ?? null,
  }))
  const reasons = (response?.events ?? [])
    .filter(
      event =>
        event.id.startsWith('css.eligibility.excluded.') &&
        (eventValue(event) ?? 0) > 0
    )
    .map(event => ({
      id: event.id,
      reason:
        eventStringParam(event, 'reason') ??
        event.id.slice('css.eligibility.excluded.'.length).toUpperCase(),
      label: cssLabel(event).replace(/^fiches exclues, /, ''),
      count: eventValue(event) ?? 0,
    }))
    .sort((a, b) => b.count - a.count)
  return {
    state: stateOf(eligible),
    generatedAt: eventStringParam(eligible, 'generatedAt'),
    eligible: eventValue(eligible),
    examined: eventValue(examined),
    verticals,
    reasons,
    error: eligible === null ? '' : eventError(eligible),
  }
}

const buildSync = (
  response: MetriksEventsResponse | null | undefined
): CssSync => {
  const runs = findEvent(response, 'css.sync.runs_24h')
  const lines = SYNC_IDS.map(id => findEvent(response, id))
    .filter((event): event is MetriksEvent => event !== null)
    .map(event => ({
      id: event.id,
      label: cssLabel(event),
      value: eventValue(event),
      warning: SYNC_WARNINGS.has(event.id) && (eventValue(event) ?? 0) > 0,
    }))
  const failed = SYNC_IDS.map(id => findEvent(response, id)).find(
    event => event?.status === 'error'
  )
  return {
    state: stateOf(findEvent(response, 'css.sync.held')),
    lastRunAt: eventStringParam(runs, 'lastRunAt'),
    lines,
    error: runs === null ? '' : (eventError(failed ?? null) ?? null),
  }
}

const buildVerdict = (
  response: MetriksEventsResponse | null | undefined
): CssVerdict => {
  const products = findEvent(response, 'css.verdict.products')
  const value = (id: string) => eventValue(findEvent(response, id))
  const issues = eventRows<CssIssue>(
    findEvent(response, 'css.verdict.with_issues')
  )
  return {
    state: products === null ? 'absent' : (stateOf(products) ?? 'ok'),
    readAt: eventStringParam(products, 'readAt'),
    country: eventStringParam(products, 'country'),
    products: eventValue(products),
    approved: value('css.verdict.approved'),
    pending: value('css.verdict.pending'),
    disapproved: value('css.verdict.disapproved'),
    noStatus: value('css.verdict.no_status'),
    approvedPer100: value('css.verdict.approved_per_100'),
    quotaMax: value('css.verdict.quota_usage_max'),
    issues,
    failure: eventStringParam(products, 'failure')?.trim() || null,
    error: eventError(products),
  }
}

export const buildCssView = (
  response: MetriksEventsResponse | null | undefined
): CssView => ({
  eligibility: buildEligibility(response),
  sync: buildSync(response),
  verdict: buildVerdict(response),
})

/**
 * Date of the read described above the figures of the verdict; `null` when the verdict is in error: the message of
 * the failure stands alone (GOU-4836).
 */
export const cssVerdictReadAt = (
  verdict: Pick<CssVerdict, 'readAt' | 'error'>
): string | null => (verdict.error === null ? verdict.readAt : null)

/** Causes with their own text, under `metriks.googleCss.verdict.failures`. */
export const CSS_FAILURES = [
  'PERMISSION_DENIED',
  'UNAUTHENTICATED',
  'RESOURCE_EXHAUSTED',
  'UNAVAILABLE',
  'DEADLINE_EXCEEDED',
  'INTERNAL',
  'INVALID_ARGUMENT',
  'NOT_FOUND',
  'SIMULATED_FAILURE',
] as const

/**
 * i18n key of the cause of a failed read. front-api sends an open set (gRPC status of Google, or the class of any
 * exception, `CssVerdictService`): a cause without text of its own reads as an unexpected error, with its code.
 */
export const cssFailureKey = (failure: string): string =>
  `metriks.googleCss.verdict.failures.${
    (CSS_FAILURES as readonly string[]).includes(failure) ? failure : 'other'
  }`

/** Name of a vertical in the categories of the site (`tv` → `Téléviseurs`), its id when they do not have it. */
export const cssVerticalLabel = (
  id: string,
  categories: ReadonlyArray<
    Readonly<Pick<VerticalConfigDto, 'id' | 'verticalHomeTitle'>>
  >
): string =>
  categories.find(category => category.id === id)?.verticalHomeTitle?.trim() ||
  id

/** States without figures that are not a failure: nothing has been read yet in this environment. */
export const CSS_NOT_READ_STATES = new Set([
  'no_report',
  'css_disabled',
  'no_verdict',
  'verdict_disabled',
  'absent',
])
