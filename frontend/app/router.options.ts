import type { RouterConfig } from '@nuxt/schema'
import { START_LOCATION, type RouteLocationNormalized } from 'vue-router'

import { filterRoutesByEdition } from '~/utils/edition-routes'
import { normalizeLocale } from '~~/shared/utils/localized-routes'
import { KEEP_SCROLL_STATE, SECTION_SCROLL_OFFSET_PX } from '~/constants/scroll'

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
  // Only the routes of the edition of the host (ADR 0025), which `server/plugins/edition-hosts.ts` writes in this
  // config for the server and the browser: the path of another edition is a 404.
  routes: routes =>
    filterRoutesByEdition(
      routes,
      normalizeLocale(useRuntimeConfig().public.i18n.defaultLocale)
    ),
  scrollBehavior(to, from, savedPosition) {
    if (savedPosition) {
      return savedPosition
    }

    const isSamePath = to.path === from.path
    if (isSamePath && window.history.state?.[KEEP_SCROLL_STATE]) {
      return false
    }

    if (to.hash?.startsWith(HASH_STATE_PREFIX)) {
      // Checked first: the path of START_LOCATION is `/`, not the loaded page.
      if (from === START_LOCATION) {
        return false
      }

      // A filtered link to another page opens at the top, and a pagination
      // link shows the top of its list. A filter or a sort stays in place.
      return !isSamePath || to.query.page !== from.query.page
        ? { left: 0, top: 0 }
        : false
    }

    if (to.hash) {
      const position = hashPosition(to.hash)
      const rendered = waitForPageRender(to, from)

      return rendered ? rendered.then(() => position) : position
    }

    return { left: 0, top: 0 }
  },
}
