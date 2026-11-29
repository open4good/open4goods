/**
 * Keeps the server-rendered HTML of a draft under review (`draft: true`, served on beta) out of
 * shared caches: the render hook then sends `Cache-Control: private, no-store`
 * (server/utils/html-cache-control.ts, the same flag as `definePageMeta({ htmlCache: false })`).
 * Call it at setup, before the first `await` that follows the document load.
 */
export const useDraftHtmlCacheOptOut = (isDraft: boolean) => {
  if (!import.meta.server || !isDraft) {
    return
  }

  const event = useRequestEvent()
  if (event) {
    event.context.htmlCachePrivate = true
  }
}
