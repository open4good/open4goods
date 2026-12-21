import { createError, setResponseHeader, type H3Event } from 'h3'
import {
  METRIKS_EVENT_SOURCES,
  type MetriksEventSource,
  type MetriksEventsResponse,
} from '~~/shared/types/metriks-events'

/**
 * Relay of the Metriks events of the /metriks sub-pages (GOU-4577, plan of GOU-4553), server to server:
 * - api (`metriksApiUrl`, `metriksApiKey`): Search Console, templates, catalogue, system, PageSpeed Insights;
 * - front-api (`apiUrl`, `metriksFrontApiKey`): Google CSS.
 *
 * The key goes raw in `Authorization` and never reaches the browser. A response is kept one hour in the Nitro cache
 * (`cache` mount, per worker); a failure throws, so it is never cached and the next load asks again. Admin only:
 * `server/middleware/metriks-auth.ts` guards every `/api/metriks/**` route, cached or not.
 */
export const METRIKS_EVENTS_CACHE_SECONDS = 3600

const upstreamOf = (event: H3Event, source: MetriksEventSource) => {
  const config = useRuntimeConfig(event)
  return METRIKS_EVENT_SOURCES[source].upstream === 'api'
    ? { baseUrl: config.metriksApiUrl, key: config.metriksApiKey }
    : { baseUrl: config.apiUrl, key: config.metriksFrontApiKey }
}

const fetchEvents = defineCachedFunction(
  async (
    event: H3Event,
    source: MetriksEventSource
  ): Promise<MetriksEventsResponse> => {
    const { baseUrl, key } = upstreamOf(event, source)
    const { path } = METRIKS_EVENT_SOURCES[source]

    let upstream: Response
    try {
      upstream = await fetch(`${baseUrl}${path}`, {
        method: 'GET',
        headers: { Accept: 'application/json', Authorization: key },
        redirect: 'manual',
      })
    } catch (error: unknown) {
      console.error(`[metriks] upstream unreachable for ${path}`, error)
      throw createError({ statusCode: 502, statusMessage: 'Bad Gateway' })
    }
    if (!upstream.ok) {
      console.error(`[metriks] upstream answered ${upstream.status} to ${path}`)
      throw createError({ statusCode: 502, statusMessage: 'Bad Gateway' })
    }
    let body: MetriksEventsResponse
    try {
      body = (await upstream.json()) as MetriksEventsResponse
    } catch (error: unknown) {
      console.error(`[metriks] ${path} answered a body that is not JSON`, error)
      throw createError({ statusCode: 502, statusMessage: 'Bad Gateway' })
    }
    if (!Array.isArray(body?.events)) {
      console.error(`[metriks] ${path} answered without events`)
      throw createError({ statusCode: 502, statusMessage: 'Bad Gateway' })
    }
    return body
  },
  {
    name: 'metriks-events',
    maxAge: METRIKS_EVENTS_CACHE_SECONDS,
    // A stale response is never served while the next one is read: the page says when it was read.
    swr: false,
    getKey: (_event: H3Event, source: MetriksEventSource) => source,
  }
)

/** Events of one source; 503 when its key is not configured, 502 when the upstream fails. */
export const relayMetriksEvents = async (
  event: H3Event,
  source: MetriksEventSource
): Promise<MetriksEventsResponse> => {
  setResponseHeader(event, 'Cache-Control', 'private, no-store')
  if (!upstreamOf(event, source).key) {
    const variable =
      METRIKS_EVENT_SOURCES[source].upstream === 'api'
        ? 'NUXT_METRIKS_API_KEY'
        : 'NUXT_METRIKS_FRONT_API_KEY'
    console.error(`[metriks] ${variable} is not set: cannot read ${source}`)
    throw createError({
      statusCode: 503,
      statusMessage: 'Metriks key not configured',
    })
  }
  return fetchEvents(event, source)
}
