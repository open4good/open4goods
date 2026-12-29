import { setResponseHeader } from 'h3'

import { isHtmlResponse } from '../utils/html-cache-control'
import { createServerTiming } from '../utils/server-timing'

/** `Server-Timing` of the HTML pages and of the `/api` routes they call (GOU-5143, docs/operations/frontend-server-timing.md). */
export default defineNitroPlugin(({ h3App, hooks, localFetch }) => {
  const { withFetchTiming, withRequestTiming, serverTimingHeader } =
    createServerTiming(useRuntimeConfig().apiUrl)
  const timedFetch = withFetchTiming(globalThis.fetch)
  // Trial (GOU-5560): the /api calls of a render stay in the process.
  globalThis.fetch = (input, init) =>
    typeof input === 'string' && input.startsWith('/api/')
      ? localFetch(input, init as Parameters<typeof localFetch>[1])
      : timedFetch(input, init)
  h3App.handler = withRequestTiming(h3App.handler) as typeof h3App.handler

  hooks.hook('render:response', (response, { event }) => {
    const header = serverTimingHeader()
    if (header && isHtmlResponse(response.headers)) {
      setResponseHeader(event, 'Server-Timing', header)
    }
  })
  hooks.hook('beforeResponse', event => {
    const header = event.path.startsWith('/api/') && serverTimingHeader()
    if (header) {
      setResponseHeader(event, 'Server-Timing', header)
    }
  })
})
