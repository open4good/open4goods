import type { H3Event } from 'h3'
import { setResponseHeader } from 'h3'

/**
 * Request headers the edition is read from. A `cachedEventHandler` that calls `setEditionCacheHeaders` passes them as
 * `varies`: Nitro never stores a response whose `Vary` names a header it was not told about (GOU-5160).
 */
export const EDITION_VARY_HEADERS = ['Host', 'X-Forwarded-Host']

/**
 * Ensures CDN caches keep separate entries per hostname by varying on host headers.
 */
export const setEditionCacheHeaders = (
  event: H3Event,
  cacheControl: string
) => {
  setResponseHeader(event, 'Cache-Control', cacheControl)
  setResponseHeader(event, 'Vary', EDITION_VARY_HEADERS.join(', '))
}
