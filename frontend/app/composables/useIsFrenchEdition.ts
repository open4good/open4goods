import { getEditionFromHostname } from '~~/shared/utils/editions'

/**
 * Whether the site is served in French. The brand pages `/marques/<slug>` have a
 * French path only, not a localised route: a page links to them only when this is
 * true (GOU-4664).
 */
export const useIsFrenchEdition = (): boolean =>
  getEditionFromHostname(useRequestURL().hostname).edition === 'fr-FR'
