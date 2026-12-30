import { defineNuxtPlugin, useRuntimeConfig } from '#imports'
import {
  addReturnVisitProperty,
  consumeReturnVisitMarker,
} from '~/utils/return-visit'
import { getEditionFromHostname } from '~~/shared/utils/editions'

const localStorageOrNull = (): Storage | null => {
  try {
    return window.localStorage
  } catch {
    return null
  }
}

/**
 * Adds `retour_28j` to the first Plausible pageview of the day (GOU-3241). `@nuxtjs/plausible` 3.0.2 does not pass
 * `customProperties` to the tracker and a manual `trackPageview` would double the automatic one, so the body of the
 * automatic pageview is completed before it leaves the browser, like `plausible-question-token.client.ts`.
 *
 * Runs after `plausible-privacy-guard` (order -20): when the guard disables Plausible (Do Not Track, automated
 * browser, `/contrib/`, local referrer), the stored date is neither read nor written. The date is only written when
 * the tracker really sends a pageview.
 *
 * Off on `de-AT`, which stores no date in the browser (GOU-5304); its pageviews leave unchanged.
 */
export default defineNuxtPlugin({
  name: 'plausible-return-visit',
  order: -15,
  setup() {
    if (!useRuntimeConfig().public.plausible?.enabled) {
      return
    }

    if (getEditionFromHostname(window.location.hostname).edition === 'de-AT') {
      return
    }

    const nativeFetch = window.fetch.bind(window)

    window.fetch = ((input: RequestInfo | URL, init?: RequestInit) => {
      const url =
        typeof input === 'string'
          ? input
          : input instanceof URL
            ? input.href
            : input.url

      if (url.endsWith('/api/event') && typeof init?.body === 'string') {
        return nativeFetch(input, {
          ...init,
          body: addReturnVisitProperty(init.body, () =>
            consumeReturnVisitMarker(localStorageOrNull(), new Date())
          ),
        })
      }

      return nativeFetch(input, init)
    }) as typeof window.fetch
  },
})
