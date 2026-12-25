import { resolveFiltersCollapsedCookieName } from '~~/shared/constants/category-filters'

import {
  applyErrorCacheHeaders,
  applyHtmlCacheHeaders,
} from '../utils/html-cache-control'

/**
 * Cache-Control of server-rendered pages (GOU-2700): public for anonymous
 * visitors, `private, no-store` for signed-in ones. The edge rule that uses
 * it is described in docs/operations/html-edge-cache.md.
 */
export default defineNitroPlugin(nitroApp => {
  const config = useRuntimeConfig()
  const settings = {
    sMaxAge: Number(config.htmlCache.sMaxAge),
    staleWhileRevalidate: Number(config.htmlCache.staleWhileRevalidate),
    authCookieNames: [
      config.public.tokenCookieName,
      config.public.refreshCookieName,
    ].filter((name): name is string => Boolean(name)),
    filtersCollapsedCookieName: resolveFiltersCollapsedCookieName(
      config.public.categoryRefineColumnEnabled
    ),
  }

  nitroApp.hooks.hook('render:response', (response, { event }) => {
    applyHtmlCacheHeaders(event, response, settings)
  })

  // The Nuxt error handler sends its HTML itself: neither `render:response`
  // nor `beforeResponse` sees the final headers. Last chance: the moment the
  // headers are flushed (GOU-2806).
  nitroApp.hooks.hook('request', event => {
    const res = event.node.res
    const writeHead = res.writeHead.bind(res) as typeof res.writeHead
    res.writeHead = ((...args: Parameters<typeof res.writeHead>) => {
      if (!res.headersSent) {
        applyErrorCacheHeaders(event)
      }
      return writeHead(...args)
    }) as typeof res.writeHead
  })
})
