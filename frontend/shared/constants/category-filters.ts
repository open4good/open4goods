/**
 * Cookie the category page reads and writes, in the SSR and in the HTML cache policy alike. Never rename it: the
 * Cloudflare rule bypasses the cache on `category-page-filters-collapsed=true` wherever it is in the cookies
 * (docs/operations/html-edge-cache.md). The `refine-` prefix dates from the « Affiner votre choix » column (GOU-5128):
 * a column collapsed before it existed opened again.
 */
export const FILTERS_COLLAPSED_COOKIE_NAME =
  'refine-category-page-filters-collapsed'

/**
 * Single rule for the collapsed state of the category filters: collapsed if
 * and only if the raw cookie value is exactly `true`. The cookie is written raw
 * (no JSON), so a legacy `%22true%22` reads as the default (expanded) render,
 * in the SSR and in the HTML cache policy alike.
 */
export const isFiltersCollapsedCookie = (value: unknown): boolean =>
  value === 'true'

/** Buttons that take the focus when the filters open or close (GOU-5128). */
export const FILTERS_COLLAPSE_BUTTON_ID = 'category-filters-collapse'
export const FILTERS_CLOSE_BUTTON_ID = 'category-filters-close'
export const FILTERS_REOPEN_BUTTON_ID = 'category-filters-reopen'
export const FILTERS_DRAWER_BUTTON_ID = 'category-filters-drawer'
