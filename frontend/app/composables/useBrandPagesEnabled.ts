import { getDomainLanguageFromHostname } from '~~/shared/utils/domain-language'

/**
 * Whether the page may link to the brand pages `/marques/<slug>` (GOU-4664):
 * `brandPagesEnabled` is on and the edition is the French one, the only one
 * that has these pages (ADR 0025).
 */
export const useBrandPagesEnabled = (): boolean =>
  Boolean(useRuntimeConfig().public.brandPagesEnabled) &&
  getDomainLanguageFromHostname(useRequestURL().hostname).domainLanguage ===
    'fr'
