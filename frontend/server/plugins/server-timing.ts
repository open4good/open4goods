import { setResponseHeader } from 'h3'

import { isHtmlResponse } from '../utils/html-cache-control'
import { createServerTiming } from '../utils/server-timing'

/** `Server-Timing` of the HTML pages and of the `/api` routes they call (GOU-5143, docs/operations/frontend-server-timing.md). */
export default defineNitroPlugin(({ h3App, hooks }) => {
  const { withFetchTiming, withRequestTiming, serverTimingHeader } =
    createServerTiming(useRuntimeConfig().apiUrl)
  globalThis.fetch = withFetchTiming(globalThis.fetch)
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
