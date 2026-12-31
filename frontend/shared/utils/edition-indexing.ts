import { EDITIONS, isEditionLive, type Edition } from './editions'
import type { EditionPaths } from './hreflang'
import {
  LOCALIZED_ROUTE_PATHS,
  resolveLocalizedRoutePath,
} from './localized-routes'
import { NOINDEX_ROBOTS, resolveNoindexRobots } from './sitemap-config'

/**
 * Editions that have a page, by route name, for the pages whose content is written for one market: a page that is not
 * listed is in every edition. The other editions answer `noindex`, leave it out of the sitemap and emit no hreflang
 * (ADR 0025, sections 3 and 5). Add an edition once its own content exists.
 */
const PAGE_EDITIONS: Readonly<Record<string, readonly Edition[]>> = {
  blog: ['fr-FR'],
  'blog-slug': ['fr-FR'],
  'data-privacy': ['fr-FR', 'de-AT', 'fr-BE'],
  'guides-slug': ['fr-FR'],
  'legal-notice': ['fr-FR', 'de-AT', 'fr-BE'],
  'marques-slug': ['fr-FR'],
  press: ['fr-FR'],
  'question-page': ['fr-FR'],
  questions: ['fr-FR'],
  'questions-hub': ['fr-FR'],
  'questions-vertical-hub': ['fr-FR'],
  releases: ['fr-FR'],
}

/**
 * Paths of the pages of {@link PAGE_EDITIONS} with a parameter that `LOCALIZED_ROUTE_PATHS` does not translate. The
 * others without translation have their name as path (`/blog`).
 */
const PARAMETERIZED_PAGE_PATHS: Readonly<Record<string, string>> = {
  'blog-slug': '/blog/[slug]',
  'guides-slug': '/guides/[...slug]',
}

/** `[slug]` is one segment, `[...slug]` the rest of the path. */
const toPathPattern = (template: string): RegExp =>
  new RegExp(
    `^${template.replace(/\[(\.{3})?[^\]]+\]/gu, (_segment, rest) => (rest ? '.+' : '[^/]+'))}$`,
    'u'
  )

/** Pages of {@link PAGE_EDITIONS}, with their path in every edition. */
const PAGE_PATH_PATTERNS = Object.keys(PAGE_EDITIONS).map(routeName => ({
  routeName,
  patterns: Object.hasOwn(LOCALIZED_ROUTE_PATHS, routeName)
    ? Object.values(
        LOCALIZED_ROUTE_PATHS[routeName as keyof typeof LOCALIZED_ROUTE_PATHS]
      ).map(toPathPattern)
    : [toPathPattern(PARAMETERIZED_PAGE_PATHS[routeName] ?? `/${routeName}`)],
}))

/** Fields of a route of vue-router read here. */
export interface IndexedRoute {
  name?: unknown
  path: string
  params: Record<string, unknown>
  query: Record<string, unknown>
}

/** Name of the page of a route: `@nuxtjs/i18n` registers `search___de-AT` for `search`. */
const getRouteBaseName = (name: unknown): string =>
  String(name ?? '').split('___')[0] as string

export const isRouteInEdition = (
  routeName: string,
  edition: Edition
): boolean =>
  !Object.hasOwn(PAGE_EDITIONS, routeName) ||
  (PAGE_EDITIONS[routeName]?.includes(edition) ?? false)

/** {@link isRouteInEdition} for the path of an internal link, with or without query, anchor or trailing slash. */
export const isPathInEdition = (path: string, edition: Edition): boolean => {
  const pathname = (path.split(/[?#]/u)[0] as string).replace(/\/+$/u, '')

  return PAGE_PATH_PATTERNS.every(
    ({ routeName, patterns }) =>
      isRouteInEdition(routeName, edition) ||
      !patterns.some(pattern => pattern.test(pathname))
  )
}

/** Robots directive that the route alone decides, `null` when the page itself decides. */
export const resolveRouteRobots = (
  route: IndexedRoute,
  edition: Edition
): string | null =>
  isEditionLive(edition) &&
  isRouteInEdition(getRouteBaseName(route.name), edition)
    ? resolveNoindexRobots(route.path, route.query)
    : NOINDEX_ROBOTS

/** Path of a static page in each edition that has it. Empty for a page with a parameter, whose data gives the paths. */
export const resolveStaticPagePaths = (route: IndexedRoute): EditionPaths => {
  const name = getRouteBaseName(route.name)

  if (
    !name ||
    Object.keys(route.params).length > 0 ||
    resolveNoindexRobots(route.path, route.query)
  ) {
    return {}
  }

  return Object.fromEntries(
    (Object.keys(EDITIONS) as Edition[])
      .filter(edition => isRouteInEdition(name, edition))
      .map(edition => [
        edition,
        Object.hasOwn(LOCALIZED_ROUTE_PATHS, name)
          ? resolveLocalizedRoutePath(name, edition)
          : route.path,
      ])
  )
}
