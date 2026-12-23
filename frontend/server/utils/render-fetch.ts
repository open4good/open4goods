import { AsyncLocalStorage } from 'node:async_hooks'
import type { H3Event } from 'h3'

import {
  RENDER_FETCH_CONTEXT_KEY,
  type RenderFetchSlot,
} from '~~/shared/utils/render-fetch'

type Fetch = typeof globalThis.$fetch
type Handler = (event: H3Event) => unknown

/**
 * `$fetch` that sends each call through the client of the render it comes from, however many renders run at once
 * and after any `await` (GOU-4961). Outside a page render (server routes, plugins), it is `base`, Nitro's own client.
 */
export const createRenderFetch = (base: Fetch) => {
  const slots = new AsyncLocalStorage<RenderFetchSlot>()
  const current = () => slots.getStore()?.client ?? base

  const renderFetch = Object.assign(
    ((request, options) => current()(request, options)) as Fetch,
    base,
    {
      raw: ((request, options) =>
        current().raw(request, options)) as Fetch['raw'],
    }
  )

  /** Runs each request with its own slot, which `app/plugins/csrf-fetch.ts` fills during a page render. */
  const withRenderSlot =
    (handler: Handler): Handler =>
    event => {
      const slot: RenderFetchSlot = {}
      event.context[RENDER_FETCH_CONTEXT_KEY] = slot
      return slots.run(slot, async () => {
        try {
          return await handler(event)
        } finally {
          // A timer or a socket opened during the render keeps the slot: it must not keep the Nuxt app (GOU-2093).
          slot.client = undefined
        }
      })
    }

  return { renderFetch, withRenderSlot }
}
