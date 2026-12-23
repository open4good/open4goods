/**
 * Key, on the SSR request context, of the `$fetch` client of the render (GOU-4961): the server plugin
 * `render-fetch.ts` creates the slot, `app/plugins/csrf-fetch.ts` fills it.
 */
export const RENDER_FETCH_CONTEXT_KEY = 'renderFetch'

export interface RenderFetchSlot {
  client?: typeof globalThis.$fetch
}
