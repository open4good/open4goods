import { getLocalizedPathPrefixes } from './localized-routes'

/** Kept out of the index, links followed. */
export const NOINDEX_ROBOTS = 'noindex, follow'

export const SITEMAP_PATH_PREFIX = '/sitemap'
export const APP_ROUTES_SITEMAP_KEY = 'main-pages'
export const BLOG_POSTS_SITEMAP_KEY = 'blog-posts'
export const QUESTIONS_SITEMAP_KEY = 'question-pages'
export const BRANDS_SITEMAP_KEY = 'brand-pages'

/**
 * Internal tools and developer docs: kept out of the index (`noindex, follow`)
 * and out of the main-pages sitemap. Matches the path itself and its sub-paths.
 * The pages with a translated slug are covered in every edition.
 */
export const NOINDEX_PATH_PREFIXES: readonly string[] = [
  '/metriks',
  '/docs-browser',
  '/docs',
  '/auth',
  '/share',
  '/admin',
  '/offline',
  ...getLocalizedPathPrefixes('compare'),
  ...getLocalizedPathPrefixes('questions-suivi-token'),
]

/**
 * Visitor questions hub and its sub-pages: listed by the question-pages sitemap only, and only
 * when `questionsEnabled` is on (ADR 0023). The pages answer 404 while the flag is off (GOU-3463).
 */
const QUESTIONS_PATH_PREFIXES = getLocalizedPathPrefixes('questions-hub')

/** Search results: `/rechercher` is indexable bare, never with a query (infinite URL space). */
const SEARCH_PATHS = getLocalizedPathPrefixes('search')

const matchesPrefix = (path: string, prefix: string): boolean =>
  path === prefix || path.startsWith(`${prefix}/`)

export const isQuestionsPath = (path: string): boolean =>
  QUESTIONS_PATH_PREFIXES.some(prefix => matchesPrefix(path, prefix))

export const isNoindexPath = (path: string): boolean =>
  NOINDEX_PATH_PREFIXES.some(prefix => matchesPrefix(path, prefix))

/** Robots directive for a request, or `null` when the page may be indexed. */
export const resolveNoindexRobots = (
  path: string,
  query: Record<string, unknown> = {}
): string | null => {
  if (isNoindexPath(path)) {
    return NOINDEX_ROBOTS
  }

  if (SEARCH_PATHS.includes(path) && Object.keys(query).length > 0) {
    return NOINDEX_ROBOTS
  }

  return null
}
