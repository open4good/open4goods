/** Calls `$fetch` as a page does, without importing it; read by `dollar-fetch-global.spec.ts`. */
export const postThroughDollarFetch = (): Promise<unknown> =>
  $fetch('/api/contact', { method: 'POST' })
