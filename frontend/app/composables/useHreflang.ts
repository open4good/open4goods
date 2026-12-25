import { getEditionFromHostname } from '~~/shared/utils/editions'
import { buildHreflangLinks, type EditionPaths } from '~~/shared/utils/hreflang'

/**
 * hreflang links of a page whose paths come from its data; the static pages have theirs from
 * `plugins/hreflang.server.ts`. In the server render only: crawlers read them there, and the browser does not load them.
 */
export const useHreflang = (paths: () => EditionPaths): void => {
  if (import.meta.client) {
    return
  }

  const { edition } = getEditionFromHostname(useRequestURL().hostname)

  useHead(() => ({ link: buildHreflangLinks(paths(), edition) }))
}
