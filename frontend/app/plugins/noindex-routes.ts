import { resolveRouteRobots } from '~~/shared/utils/edition-indexing'
import { getEditionFromHostname, isEditionLive } from '~~/shared/utils/editions'

/**
 * Internal tools, developer docs and search results are rendered but kept out of
 * the index (GOU-2696), as the pages an edition has no text for and every page of
 * a closed edition (ADR 0025). Done in one place so a new tool page is covered by
 * adding its prefix to NOINDEX_PATH_PREFIXES, which also drops it from the sitemap.
 */
export default defineNuxtPlugin(() => {
  const route = useRoute()
  const { edition } = getEditionFromHostname(useRequestURL().hostname)

  useHead(
    () => {
      const robots = resolveRouteRobots(route, edition)

      return { meta: robots ? [{ name: 'robots', content: robots }] : [] }
    },
    // The switch of the edition wins over the directive of a page.
    isEditionLive(edition) ? {} : { tagPriority: 'high' }
  )
})
