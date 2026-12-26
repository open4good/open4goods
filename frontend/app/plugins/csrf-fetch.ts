import { CSRF_COOKIE_NAME } from '~~/shared/utils/csrf'
import {
  RENDER_FETCH_CONTEXT_KEY,
  type RenderFetchSlot,
} from '~~/shared/utils/render-fetch'
import {
  buildCsrfCookie,
  createCsrfFetch,
  readCookieValue,
} from '~/utils/_csrf-fetch'

export default defineNuxtPlugin(nuxtApp => {
  // Server: the incoming request cookie, read-only so the render never emits
  // Set-Cookie and anonymous HTML stays cacheable (GOU-2700).
  const requestCookie = import.meta.server
    ? useCookie(CSRF_COOKIE_NAME, { readonly: true })
    : undefined

  const csrfFetch = createCsrfFetch({
    isServer: import.meta.server,
    readCookie: () =>
      import.meta.server
        ? requestCookie?.value
        : readCookieValue(document.cookie, CSRF_COOKIE_NAME),
    writeCookie: token => {
      // Written synchronously (useCookie defers its write to a watcher), so the
      // request that created the token already carries the cookie.
      document.cookie = buildCsrfCookie(
        token,
        window.location.protocol === 'https:'
      )
    },
    // Bound to this request's nuxtApp: useRequestEvent() would need the
    // ambient Nuxt context, lost after the caller's first await (GOU-1226).
    getServerContext: () => nuxtApp.ssrContext?.event.context,
    getServerHost: () => {
      const headers = nuxtApp.ssrContext?.event.node.req.headers
      const host = headers?.['x-forwarded-host'] ?? headers?.host
      return Array.isArray(host) ? host[0] : host
    },
  })

  // An ofetch instance, like Nuxt's own $fetch: Nitro's type only adds the
  // response types of the server routes.
  const typedCsrfFetch = csrfFetch as typeof globalThis.$fetch
  if (import.meta.server) {
    // Never `globalThis.$fetch`, which other renders use at the same time: `server/plugins/render-fetch.ts` sends
    // the bare `$fetch` calls of this render to this client (GOU-4961).
    const slot = nuxtApp.ssrContext?.event.context[RENDER_FETCH_CONTEXT_KEY] as
      RenderFetchSlot | undefined
    if (slot) {
      slot.client = typedCsrfFetch
    }
  } else {
    globalThis.$fetch = typedCsrfFetch
  }
  nuxtApp.$fetch = typedCsrfFetch
})

declare module '#app' {
  interface NuxtApp {
    /** Replaced above by the CSRF-aware fetch; read as `useNuxtApp().$fetch`. */
    $fetch: typeof globalThis.$fetch
  }
}
