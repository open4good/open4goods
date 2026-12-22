import type { FetchError } from 'ofetch'

/**
 * True for an error thrown by `$fetch`. Read by name, never with `instanceof FetchError`: the production build holds
 * two copies of ofetch, Nitro's and the one of the Vue server bundle, and `app/plugins/csrf-fetch.ts` puts a client
 * of the second one on `globalThis.$fetch` at the first page render (GOU-4888).
 */
export const isOfetchError = (error: unknown): error is FetchError =>
  error instanceof Error && error.name === 'FetchError'
