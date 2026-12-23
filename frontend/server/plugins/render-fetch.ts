import { createRenderFetch } from '../utils/render-fetch'

/**
 * One `globalThis.$fetch` for the life of the process, which finds the client of the current render (GOU-4961).
 * Replaced on each render, it sent the calls of a page through the client of the last render started: the failure of
 * one page then kept another one out of the shared cache, and the incomplete page went in.
 */
export default defineNitroPlugin(({ h3App }) => {
  const { renderFetch, withRenderSlot } = createRenderFetch(globalThis.$fetch)
  globalThis.$fetch = renderFetch
  h3App.handler = withRenderSlot(h3App.handler) as typeof h3App.handler
})
