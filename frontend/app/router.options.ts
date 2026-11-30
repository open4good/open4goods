import type { RouterConfig } from '@nuxt/schema'
import { START_LOCATION, type RouteLocationNormalized } from 'vue-router'

import { SECTION_SCROLL_OFFSET_PX } from '~/constants/scroll'

const HASH_STATE_PREFIX = '#state-'

type HashPosition = { el: string; top: number }

const hashPosition = (hash: string): HashPosition => ({
  el: hash,
  // vue-router ignores `scroll-margin-top`: the offset keeps the title below
  // the fixed application bar.
  top: SECTION_SCROLL_OFFSET_PX,
})

/**
 * The target of a hash only exists once the page is rendered: after hydration
 * on a direct load, after the new page has loaded on a navigation to another
 * page.
 */
const waitForPageRender = (
  to: RouteLocationNormalized,
  from: RouteLocationNormalized
): Promise<void> | null => {
  const nuxtApp = useNuxtApp()

  if (from === START_LOCATION) {
    if (!nuxtApp.isHydrating) {
      return null
    }

    return new Promise(resolve => {
      nuxtApp.hooks.hookOnce('app:suspense:resolve', () => {
        requestAnimationFrame(() => resolve())
      })
    })
  }

  if (to.path === from.path) {
    return null
  }

  return new Promise(resolve => {
    nuxtApp.hooks.hookOnce('page:loading:end', () => {
      requestAnimationFrame(() => resolve())
    })
  })
}

export default <RouterConfig>{
  scrollBehavior(to, from, savedPosition) {
    if (savedPosition) {
      return savedPosition
    }

    if (
      typeof window !== 'undefined' &&
      to.hash?.startsWith(HASH_STATE_PREFIX)
    ) {
      return false
    }

    if (to.hash) {
      const position = hashPosition(to.hash)
      const rendered = waitForPageRender(to, from)

      return rendered ? rendered.then(() => position) : position
    }

    return { left: 0, top: 0 }
  },
}
