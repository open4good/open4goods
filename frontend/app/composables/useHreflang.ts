import { getEditionFromHostname } from '~~/shared/utils/editions'
import { buildHreflangLinks, type EditionPaths } from '~~/shared/utils/hreflang'

/** hreflang links of a page whose paths come from its data; the static pages have theirs from `plugins/hreflang.ts`. */
export const useHreflang = (paths: () => EditionPaths): void => {
  const { edition } = getEditionFromHostname(useRequestURL().hostname)

  useHead(() => ({ link: buildHreflangLinks(paths(), edition) }))
}
