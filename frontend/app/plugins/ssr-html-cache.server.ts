import type { ComponentInternalInstance } from 'vue'
import { ssrRenderSlot } from 'vue/server-renderer'

import SsrHtmlCache, {
  ssrHtmlCacheContextOf,
  ssrIdsOf,
} from '~/components/shared/SsrHtmlCache'
import { ssrRenderCachedFragment, type SsrPush } from '~/utils/_ssr-html-cache'

type SsrRender = (
  ctx: unknown,
  push: SsrPush,
  instance: ComponentInternalInstance
) => void

/**
 * Server render of `SsrHtmlCache` (GOU-5559): its slot, rendered once then served from memory. Kept out of the
 * component so that `vue/server-renderer` stays out of the client bundle. Vue prefers the `ssrRender` option
 * to the render function of `setup`.
 */
const ssrRender: SsrRender = (_ctx, push, instance) => {
  const renderSlot = (target: SsrPush) =>
    ssrRenderSlot(
      instance.slots,
      'default',
      {},
      null,
      target as Parameters<typeof ssrRenderSlot>[4],
      instance
    )
  const context = ssrHtmlCacheContextOf(instance)
  if (!context) {
    renderSlot(push)
    return
  }
  ssrRenderCachedFragment(renderSlot, push, ssrIdsOf(instance), context)
}

;(SsrHtmlCache as { ssrRender?: SsrRender }).ssrRender = ssrRender

export default defineNuxtPlugin({
  name: 'ssr-html-cache',
})
