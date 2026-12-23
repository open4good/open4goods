import type { FetchError } from 'ofetch'

/**
 * True for an error thrown by `$fetch`. Read by name, never with `instanceof FetchError`: the production build holds
 * two copies of ofetch, Nitro's and the one of the Vue server bundle, whose client `app/plugins/csrf-fetch.ts` gives to
 * each page render (GOU-4888).
 */
export const isOfetchError = (error: unknown): error is FetchError =>
  error instanceof Error && error.name === 'FetchError'
