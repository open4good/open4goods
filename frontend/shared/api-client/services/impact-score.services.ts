import { ImpactScoreApi } from '..'
import type { ImpactScoreHistory } from '..'
import { createBackendApiConfig } from './createBackendApiConfig'

/** Time limit of the history call: the product page renders without the block rather than waiting for it. */
export const IMPACT_SCORE_HISTORY_TIMEOUT_MS = 1000

/**
 * ImpactScore history of a product (GOU-5827). Server only, like every backend client. The history is the same in
 * every edition: the call carries none.
 */
export const getImpactScoreHistory = (
  gtin: number
): Promise<ImpactScoreHistory> => {
  const isVitest =
    typeof process !== 'undefined' && process.env?.VITEST === 'true'
  if (!import.meta.server && !isVitest) {
    throw new Error(
      'getImpactScoreHistory() is only available on the server runtime.'
    )
  }
  return new ImpactScoreApi(createBackendApiConfig()).impactScoreHistory(
    { gtin },
    { signal: AbortSignal.timeout(IMPACT_SCORE_HISTORY_TIMEOUT_MS) }
  )
}
