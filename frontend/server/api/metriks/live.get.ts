import { createError, setResponseHeader } from 'h3'
import type { MetriksLiveResponse } from '~~/shared/types/metriks-live'

/**
 * Live figures of /metriks (GOU-4575): relays api `GET /api/metriks/live`, which reads Plausible, the
 * affiliation networks and the outbound clicks and caches the result one hour (plan of GOU-4553).
 *
 * - Admin only: `server/middleware/metriks-auth.ts` guards every `/api/metriks/**` route.
 * - The Metriks key (`metriksApiKey`, `NUXT_METRIKS_API_KEY`) goes raw in `Authorization`, server to server;
 *   it never reaches the browser, which only receives the aggregated response.
 * - No cache here: api holds the single cache (the SSR workers each have their own memory).
 */
export default defineEventHandler(async event => {
  const { metriksApiUrl, metriksApiKey } = useRuntimeConfig(event)
  setResponseHeader(event, 'Cache-Control', 'private, no-store')

  if (!metriksApiKey) {
    console.error(
      '[metriks] NUXT_METRIKS_API_KEY is not set: cannot read /api/metriks/live'
    )
    throw createError({
      statusCode: 503,
      statusMessage: 'Metriks API key not configured',
    })
  }

  let upstream: Response
  try {
    upstream = await fetch(`${metriksApiUrl}/api/metriks/live`, {
      method: 'GET',
      headers: { Accept: 'application/json', Authorization: metriksApiKey },
      redirect: 'manual',
    })
  } catch (error: unknown) {
    console.error('[metriks] api unreachable for /api/metriks/live', error)
    throw createError({ statusCode: 502, statusMessage: 'Bad Gateway' })
  }

  if (!upstream.ok) {
    console.error(
      `[metriks] api answered ${upstream.status} to /api/metriks/live`
    )
    throw createError({ statusCode: 502, statusMessage: 'Bad Gateway' })
  }

  return (await upstream.json()) as MetriksLiveResponse
})
