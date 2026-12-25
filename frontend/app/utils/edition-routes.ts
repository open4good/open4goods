import type { RouteRecordRaw } from 'vue-router'

import type { Edition } from '~~/shared/utils/editions'

/** `@nuxtjs/i18n` suffixes the name of a localised route with its locale: `search___de-AT`. */
const LOCALE_SEPARATOR = '___'

const routeTables = new WeakMap<
  readonly RouteRecordRaw[],
  Map<Edition, RouteRecordRaw[]>
>()

const getRouteLocale = (route: RouteRecordRaw): string | undefined => {
  if (route.name) {
    return String(route.name).split(LOCALE_SEPARATOR)[1]
  }

  // A parent page with a default child has no name of its own.
  return route.children?.map(getRouteLocale).find(Boolean)
}

/**
 * Routes of an edition: its own ones and those without locale. One array per edition, always the same: Nuxt keeps the
 * matcher of the server by the identity of this array.
 */
export const filterRoutesByEdition = (
  routes: readonly RouteRecordRaw[],
  edition: Edition
): RouteRecordRaw[] => {
  const tables = routeTables.get(routes) ?? new Map<Edition, RouteRecordRaw[]>()
  routeTables.set(routes, tables)

  const cached = tables.get(edition)
  if (cached) {
    return cached
  }

  const table = routes.filter(route => {
    const locale = getRouteLocale(route)

    return !locale || locale === edition
  })
  tables.set(edition, table)

  return table
}
