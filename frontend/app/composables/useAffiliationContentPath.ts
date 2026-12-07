/**
 * Last blog article or guide displayed in this tab during this SPA session
 * (GOU-1829). In-memory Nuxt state only: no cookie, no web storage. Written
 * by `middleware/affiliation-content.global.ts`, also on the server for the
 * article page itself, so its SSR offer links already carry `from` (GOU-3795).
 */
export const useAffiliationContentPath = () =>
  useState<string | null>('affiliation-content-path', () => null)
