import { defineNuxtPlugin, useRouter } from '#imports'
import {
  isBlogOrGuideArticlePath,
  sanitizeAffiliationContentPath,
} from '~~/shared/utils/affiliation-content-path'

/**
 * Remembers the last article (/blog/<slug>, /guides/…) shown in this tab so
 * offer links can attribute the click to it (GOU-1829). Memory only.
 *
 * Written once hydration is over (GOU-3785): offer links rendered by the
 * server have no `from`, and Vue does not patch an `href` that differs during
 * hydration. Set afterwards, the state re-renders them with their `from`.
 */
export default defineNuxtPlugin({
  name: 'affiliation-content',
  setup(nuxtApp) {
    const contentPath = useAffiliationContentPath()
    const router = useRouter()

    const remember = () => {
      const { path } = router.currentRoute.value
      if (isBlogOrGuideArticlePath(path)) {
        contentPath.value = sanitizeAffiliationContentPath(path)
      }
    }

    if (nuxtApp.isHydrating) {
      nuxtApp.hooks.hookOnce('app:suspense:resolve', remember)
    } else {
      remember()
    }
    nuxtApp.hook('page:finish', () => {
      if (!nuxtApp.isHydrating) {
        remember()
      }
    })
  },
})
