import { CATEGORY_SLUG_PATTERN, decodePath } from './slug-patterns'

const SINGLE_SEGMENT_TRAILING_SLASH_PATTERN = /^\/([^/]+)\/+$/u

// /contrib/ answers on its own (plain text, no redirect to a canonical page).
const RESERVED_SEGMENTS = new Set(['contrib'])

/**
 * Returns the canonical path (no trailing slash) of a category URL written
 * with one (`/televiseurs/` -> `/televiseurs`), or null for any other path.
 * Only the single-segment category shape is matched: the home page, the
 * static pages, `/contrib/…` and product URLs are never rewritten. The path may
 * be percent-encoded, as `route.path` is.
 */
export const resolveCategoryTrailingSlashTarget = (
  pathname: string
): string | null => {
  const segment = SINGLE_SEGMENT_TRAILING_SLASH_PATTERN.exec(pathname)?.[1]

  if (
    !segment ||
    !CATEGORY_SLUG_PATTERN.test(decodePath(segment)) ||
    RESERVED_SEGMENTS.has(segment)
  ) {
    return null
  }

  return `/${segment}`
}
