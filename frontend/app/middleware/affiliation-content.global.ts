import { useAffiliationContentPath } from '~/composables/useAffiliationContentPath'
import {
  isBlogOrGuideArticlePath,
  sanitizeAffiliationContentPath,
} from '~~/shared/utils/affiliation-content-path'

/**
 * Remembers the article (/blog/<slug>, /guides/…) shown in this tab so offer
 * links can attribute the click to it (GOU-1829). Memory only.
 *
 * Runs on the server and before each client navigation, ahead of the page
 * render (GOU-3795): the server HTML and the hydration read the same value,
 * whatever the moment an async child hydrates. Other pages keep the last
 * article (article → product page in SPA).
 */
export default defineNuxtRouteMiddleware(to => {
  if (isBlogOrGuideArticlePath(to.path)) {
    useAffiliationContentPath().value = sanitizeAffiliationContentPath(to.path)
  }
})
