import { defineNuxtPlugin } from '#imports'
import { redactPlausibleBody } from '~~/shared/utils/question-tracking-url'

/**
 * The tracking page of a question lives at `/questions/suivi/{token}` and the
 * token is a credential. Plausible reads `location.href` for page views, so the
 * event body is rewritten before it leaves the browser (GOU-2818): the page is
 * counted as `/questions/suivi/:token`.
 */
export default defineNuxtPlugin({
  name: 'plausible-question-token-redaction',
  order: -30,
  setup() {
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
          body: redactPlausibleBody(init.body),
        })
      }

      return nativeFetch(input, init)
    }) as typeof window.fetch
  },
})
