import {
  LOCALIZED_ROUTE_PATHS,
  isParameterizedRoute,
  resolveLocalizedRoutePath,
} from './localized-routes'
import { isRouteInEdition } from './edition-indexing'
import type { Edition } from './editions'

const parseRouteNames = (value: unknown): string[] => {
  if (Array.isArray(value)) {
    return value.filter(
      (entry): entry is string => typeof entry === 'string' && entry.length > 0
    )
  }

  if (typeof value === 'string') {
    try {
      const parsed = JSON.parse(value)

      return Array.isArray(parsed)
        ? parsed.filter(
            (entry): entry is string =>
              typeof entry === 'string' && entry.length > 0
          )
        : []
    } catch {
      return []
    }
  }

  return []
}

const getRuntimeConfiguredRouteNames = (): string[] => {
  try {
    const { staticMainPageRoutes, public: publicConfig } = useRuntimeConfig()
    const configured =
      staticMainPageRoutes ?? publicConfig?.staticMainPageRoutes
    const parsed = parseRouteNames(configured)

    if (parsed.length > 0) {
      return parsed
    }
  } catch {
    // Ignore runtime config lookup failures when executed outside a Nuxt context
  }

  if (
    typeof process !== 'undefined' &&
    process.env?.NUXT_STATIC_MAIN_PAGE_ROUTES
  ) {
    return parseRouteNames(process.env.NUXT_STATIC_MAIN_PAGE_ROUTES)
  }

  return []
}

let staticRouteNamesCache: string[] | null = null

const resolveStaticRouteNames = (): string[] => {
  if (staticRouteNamesCache) {
    return staticRouteNamesCache
  }

  const routeNames = new Set<string>()

  for (const routeName of getRuntimeConfiguredRouteNames()) {
    routeNames.add(routeName)
  }

  for (const routeName of Object.keys(LOCALIZED_ROUTE_PATHS)) {
    routeNames.add(routeName)
  }

  staticRouteNamesCache = Array.from(routeNames)
    .filter(routeName => !isParameterizedRoute(routeName))
    .sort((a, b) => a.localeCompare(b))

  return staticRouteNamesCache
}

export type StaticMainPageRouteName = string

const buildRoutePathsForLocale = (locale: Edition): string[] => {
  const seenPaths = new Set<string>()

  resolveStaticRouteNames().forEach(routeName => {
    if (!isRouteInEdition(routeName, locale)) {
      return
    }

    const path = resolveLocalizedRoutePath(routeName, locale)

    if (!path) {
      return
    }

    seenPaths.add(path)
  })

  return Array.from(seenPaths)
}

export const getMainPagePathsForEdition = (edition: Edition): string[] =>
  buildRoutePathsForLocale(edition)
