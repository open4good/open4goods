import type { MetriksLiveResponse } from '~~/shared/types/metriks-live'
import type {
  MetriksEventSource,
  MetriksEventsResponse,
} from '~~/shared/types/metriks-events'
import {
  METRIKS_PERIOD_QUERY,
  parseMetriksPeriod,
  type MetriksPeriod,
} from '~/utils/_metriks-overview'
import { useAuth } from '~/composables/useAuth'
import { hasAdminAccess, hasAdminReadAccess } from '~~/shared/utils/_roles'

/**
 * Admin access of the /metriks pages, read-only service session of the beta included (GOU-4879): the server routes
 * check it again (`metriks-auth`).
 */
export const useMetriksAccess = () => {
  const { isLoggedIn, roles } = useAuth()
  const { editRoles } = useRuntimeConfig().public
  return computed(
    () =>
      isLoggedIn.value &&
      (hasAdminAccess(roles.value, { allowedRoles: editRoles }) ||
        hasAdminReadAccess(roles.value))
  )
}

/** Period of the /metriks pages, kept in the URL (`?periode=1j|7j|28j`, 7 days by default). */
export const useMetriksPeriod = () => {
  const route = useRoute()
  const period = computed<MetriksPeriod>(() =>
    parseMetriksPeriod(route.query[METRIKS_PERIOD_QUERY])
  )
  const setPeriod = (value: MetriksPeriod) =>
    navigateTo(
      { query: { ...route.query, [METRIKS_PERIOD_QUERY]: value } },
      { replace: true }
    )
  return { period, setPeriod }
}

/**
 * One `/api/metriks/**` route, fetched by the browser once per page and only once admin access is known (the roles
 * are read from the cookie by the client): the first read of a source can be slow, so it never holds the server
 * render.
 */
const useMetriksFetch = <T>(
  url: string,
  key: string,
  enabled: Ref<boolean>
) => {
  // eslint-disable-next-line no-restricted-globals -- never called on the server (`server: false`)
  const response = useFetch<T>(url, {
    key,
    server: false,
    lazy: true,
    immediate: false,
    watch: false,
  })
  onMounted(() => {
    watch(
      enabled,
      value => {
        if (value && response.status.value === 'idle') void response.execute()
      },
      { immediate: true }
    )
  })
  return response
}

/**
 * Live figures of `/api/metriks/live`: the first computation can wait on slow networks (TimeOne). All three periods
 * come from the same response (56 days): changing the period does not call the server again.
 */
export const useMetriksLive = (enabled: Ref<boolean>) =>
  useMetriksFetch<MetriksLiveResponse>(
    '/api/metriks/live',
    'metriks-live',
    enabled
  )

/** Metriks events of one source of the sub-pages (GOU-4577), cached one hour by the Nuxt server. */
export const useMetriksEvents = (
  source: MetriksEventSource,
  enabled: Ref<boolean>
) =>
  useMetriksFetch<MetriksEventsResponse>(
    `/api/metriks/${source}`,
    `metriks-events-${source}`,
    enabled
  )

/** Latest weekly report (`/api/metriks/weekly/latest`), rendered to sanitised HTML by the server; `null` if none. */
export const useMetriksWeekly = (enabled: Ref<boolean>) =>
  useMetriksFetch<{ name: string; contentHtml: string } | null>(
    '/api/metriks/weekly/latest',
    'metriks-weekly',
    enabled
  )

/** Proper names of the sources; the outbound clicks and « other » are translated. */
const SOURCE_NAMES: Record<string, string> = {
  plausible: 'Plausible',
  awin: 'Awin',
  effiliation: 'Effiliation',
  kwanko: 'Kwanko',
  tradetracker: 'TradeTracker',
  timeone: 'TimeOne',
  materielnet: 'Materiel.net',
  amazon: 'Amazon',
}

/** Names of the sources and networks of `/api/metriks/live`, an unknown id as is. */
export const useMetriksSourceNames = () => {
  const { t } = useI18n()
  const sourceName = (id: string): string =>
    id === 'clicks' || id === 'other'
      ? t(`metriks.sources.${id}`)
      : (SOURCE_NAMES[id] ?? id)
  const sourceNames = (ids: string[]): string => ids.map(sourceName).join(', ')
  return { sourceName, sourceNames }
}
