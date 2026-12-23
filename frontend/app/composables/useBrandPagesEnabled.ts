import { getDomainLanguageFromHostname } from '~~/shared/utils/domain-language'

/**
 * Whether the page may link to the brand pages `/marques/<slug>` (GOU-4664):
 * `brandPagesEnabled` is on and the site is served in French. These pages have a
 * French path only, not a localised route.
 */
export const useBrandPagesEnabled = (): boolean =>
  Boolean(useRuntimeConfig().public.brandPagesEnabled) &&
  getDomainLanguageFromHostname(useRequestURL().hostname).domainLanguage ===
    'fr'
