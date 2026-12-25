import { AsyncLocalStorage } from 'node:async_hooks'
import type { H3Event } from 'h3'

type Fetch = typeof globalThis.fetch
type Handler = (event: H3Event) => unknown

interface RequestTiming {
  startedAt: number
  /** front-api calls of the request, those of the server routes it called included. */
  apiCalls: number
  /** Sum of the durations of these calls. */
  apiTotal: number
  /** Time with at least one HTTP call in progress: parallel calls count once. */
  waiting: number
  inProgress: number
  waitingSince: number
}

/** Methods of a `Response` that read its body. */
const BODY_READERS = ['json', 'text', 'blob', 'arrayBuffer'] as const

const API_METRIC = /(?:^|, )api;dur=([\d.]+);desc="(\d+) calls"/

/**
 * Durations of a request for the `Server-Timing` header (GOU-5143). A page calls its `/api` routes over HTTP
 * (`app/plugins/api-token.server.ts`), possibly in another worker: each route gives its front-api figures in its own
 * header, and the page adds them up.
 */
export const createServerTiming = (
  apiUrl: string,
  now = () => performance.now()
) => {
  const timings = new AsyncLocalStorage<RequestTiming>()

  const measure = async <T>(
    timing: RequestTiming,
    isApiCall: boolean,
    run: () => Promise<T>
  ) => {
    const startedAt = now()
    if (timing.inProgress++ === 0) {
      timing.waitingSince = startedAt
    }
    try {
      return await run()
    } finally {
      const endedAt = now()
      if (isApiCall) {
        timing.apiTotal += endedAt - startedAt
      }
      if (--timing.inProgress === 0) {
        timing.waiting += endedAt - timing.waitingSince
      }
    }
  }

  /** Measures a call up to its headers, then the read of its body. */
  const withFetchTiming =
    (base: Fetch): Fetch =>
    async (input, init) => {
      const timing = timings.getStore()
      if (!timing) {
        return base(input, init)
      }
      const url = input instanceof Request ? input.url : String(input)
      const isApiCall = url.startsWith(apiUrl)
      if (isApiCall) {
        timing.apiCalls++
      }
      const response = await measure(timing, isApiCall, () => base(input, init))
      const route = isApiCall
        ? null
        : API_METRIC.exec(response.headers.get('server-timing') ?? '')
      if (route) {
        timing.apiTotal += Number(route[1])
        timing.apiCalls += Number(route[2])
      }
      for (const reader of BODY_READERS) {
        const read = response[reader].bind(response) as () => Promise<never>
        response[reader] = () => measure(timing, isApiCall, read)
      }
      return response
    }

  /** Starts the timing of an incoming request; a route called in process keeps the one of its caller. */
  const withRequestTiming =
    (handler: Handler): Handler =>
    event =>
      timings.getStore()
        ? handler(event)
        : timings.run(
            {
              startedAt: now(),
              apiCalls: 0,
              apiTotal: 0,
              waiting: 0,
              inProgress: 0,
              waitingSince: 0,
            },
            () => handler(event)
          )

  /** Durations and generic names only: the header is public. */
  const serverTimingHeader = () => {
    const timing = timings.getStore()
    if (!timing) {
      return undefined
    }
    return [
      `render;dur=${(now() - timing.startedAt).toFixed(1)}`,
      `wait;dur=${timing.waiting.toFixed(1)}`,
      `api;dur=${timing.apiTotal.toFixed(1)};desc="${timing.apiCalls} calls"`,
    ].join(', ')
  }

  return { withFetchTiming, withRequestTiming, serverTimingHeader }
}
