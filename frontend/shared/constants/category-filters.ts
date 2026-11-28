export const FILTERS_COLLAPSED_COOKIE_NAME = 'category-page-filters-collapsed'

/**
 * Single rule for the collapsed state of the category filters: collapsed if
 * and only if the raw cookie value is exactly `true`. The cookie is written raw
 * (no JSON), so a legacy `%22true%22` reads as the default (expanded) render,
 * in the SSR and in the HTML cache policy alike.
 */
export const isFiltersCollapsedCookie = (value: unknown): boolean =>
  value === 'true'
