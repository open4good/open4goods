import {
  DEFAULT_EDITION,
  EDITIONS,
  isEditionLive,
  type Edition,
} from './editions'
import type { EditionPaths } from './hreflang'
import {
  LOCALIZED_ROUTE_PATHS,
  resolveLocalizedRoutePath,
} from './localized-routes'
import { NOINDEX_ROBOTS, resolveNoindexRobots } from './sitemap-config'

/**
 * Pages whose content is written in French only, by route name. The other editions answer `noindex`, leave them out of
 * the sitemap and emit no hreflang (ADR 0025, section 5). Remove a page once its content exists in every edition.
 */
const FRENCH_ONLY_ROUTES: ReadonlySet<string> = new Set([
  'blog',
  'blog-slug',
  'data-privacy',
  'guides-slug',
  'legal-notice',
  'marques-slug',
  'question-page',
  'questions',
  'questions-hub',
  'questions-vertical-hub',
  'releases',
])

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
): boolean => edition === DEFAULT_EDITION || !FRENCH_ONLY_ROUTES.has(routeName)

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
